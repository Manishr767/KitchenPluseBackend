package com.manish.kitchenpulse.assistant;

import com.manish.kitchenpulse.branch.BranchResponse;
import com.manish.kitchenpulse.branch.BranchService;
import com.manish.kitchenpulse.common.BusinessRuleException;
import com.manish.kitchenpulse.common.security.AuthenticatedUser;
import com.manish.kitchenpulse.common.security.Role;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.regex.Pattern;
import static com.manish.kitchenpulse.assistant.AssistantIntent.*;

@Service
class AssistantService {
    private final BranchService branchService;
    private final AssistantReadRepository reads;
    AssistantService(BranchService branchService, AssistantReadRepository reads){this.branchService=branchService;this.reads=reads;}
    private static final Set<Role> COST_ROLES=Set.of(Role.ADMIN,Role.CENTRAL_OFFICE_STAFF);
    private static final Set<AssistantIntent> COST_INTENTS=Set.of(STOCK_VALUE,INGREDIENT_PRICES,PURCHASE_COST,PURCHASE_HISTORY);
    private static final Set<Role> STOCK_ROLES=Set.of(Role.ADMIN,Role.CENTRAL_OFFICE_STAFF,Role.WAREHOUSE_MANAGER,Role.BRANCH_STAFF);
    private static final Set<Role> DISPATCH_ROLES=Set.of(Role.ADMIN,Role.WAREHOUSE_MANAGER);
    private static final Pattern NUMBER=Pattern.compile("(?i)(?:below|less than|under|at most)\\s+(\\d{1,10}(?:\\.\\d{1,3})?)\\s*([\\p{L}]+)?");
    private static final Pattern DAYS=Pattern.compile("(?i)(?:last|past)\\s+(\\d{1,2})\\s+days?");
    @Transactional(readOnly=true,timeout=8)
    public AssistantAnswer answer(AssistantQuestion q,AssistantIntentRouter.Route routing,AuthenticatedUser user){
        if(user==null)throw new AccessDeniedException("Authentication required");
        AssistantIntent intent=routing.intent();String mode=routing.mode();
        if(intent==HELP)return plain(intent,mode,"I can answer questions about stock, ingredients, changes, approvals and dispatch records. Authorized finance roles can also ask about current stock value, ingredient unit prices, and recorded purchase costs or history. Try “list of ingredients”, “total cost”, or “purchase cost this month”. I cannot edit records or confirm that dispatched goods were delivered.","Read-only","Assistant help");
        if(COST_INTENTS.contains(intent)&&!COST_ROLES.contains(user.role()))throw new AccessDeniedException("Only admin and central office can access finance records");
        boolean catalogIntent=intent==INGREDIENTS||intent==INGREDIENT_PRICES;
        if(intent==DISPATCH_HISTORY){if(!DISPATCH_ROLES.contains(user.role()))throw new AccessDeniedException("Your role cannot access warehouse dispatch history");}
        else if(!catalogIntent&&!STOCK_ROLES.contains(user.role()))throw new AccessDeniedException("Your role cannot access branch inventory or requests");
        // Enforce branch authorization BEFORE reading any branch records. Do not trust AI or frontend selectors.
        if(user.role()==Role.BRANCH_STAFF&&(user.branchId()==null||(q.branchId()!=null&&!q.branchId().equals(user.branchId()))))throw new AccessDeniedException("Branch staff can only access their own branch");
        if(user.role()==Role.DELIVERY_PERSON&&q.branchId()!=null)throw new AccessDeniedException("Your role cannot access branch records");
        List<BranchResponse> visible=catalogIntent?List.of():user.role()==Role.BRANCH_STAFF?List.of(branchService.get(user.branchId())):branchService.list();
        String text=q.question().strip();
        if(q.branchId()!=null&&!catalogIntent){
            visible=visible.stream().filter(b->b.id().equals(q.branchId())).toList();
            if(visible.isEmpty())throw new AccessDeniedException("Requested branch is not available to your account");
        } else if(!catalogIntent&&user.role()!=Role.BRANCH_STAFF){
            var matches=visible.stream().filter(b->mentions(text,b.name())||mentions(text,b.code())).toList();
            if(!matches.isEmpty())visible=matches;
        }
        var ingredients=reads.ingredientRefs();Long ingredientId=q.ingredientId();
        if(ingredientId==null){
            var matches=ingredients.stream().filter(i->mentions(text,i.name())).sorted(Comparator.comparingInt((AssistantReadRepository.IngredientRef r)->r.name().length()).reversed()).toList();
            if(matches.size()>1){
                // Exact multiple ingredients need explicit selection, rather than silently returning the wrong ingredient.
                if(!matches.get(0).name().toLowerCase(Locale.ROOT).contains(matches.get(1).name().toLowerCase(Locale.ROOT)))
                    return plain(intent,mode,"I found more than one ingredient name. Choose one ingredient in the filters, or ask for all ingredients.","Read-only","Assistant clarification");
            }
            if(!matches.isEmpty())ingredientId=matches.get(0).id();
            else if(q.previousQuestion()!=null&&text.toLowerCase(Locale.ROOT).matches("(?s)^(?:and|what about|how about|same for|also for|for)\\b.*")){
                var previousMatches=ingredients.stream().filter(i->mentions(q.previousQuestion(),i.name())).toList();
                if(previousMatches.size()==1)ingredientId=previousMatches.get(0).id();
            }
        }
        final Long selectedIngredient=ingredientId;
        var ingredient=ingredients.stream().filter(i->Objects.equals(i.id(),selectedIngredient)).findFirst().orElse(null);
        if(ingredientId!=null&&ingredient==null)throw new BusinessRuleException("Ingredient filter was not found; choose a current ingredient from the catalog");
        String scope=catalogIntent?"Shared ingredient catalog":visible.isEmpty()?"No permitted branches":visible.size()==1?visible.get(0).name():visible.size()+" permitted branches";
        if(ingredient!=null)scope+=" · "+ingredient.name();
        if(!catalogIntent&&visible.isEmpty())return plain(intent,mode,"No branches are available in your account's scope.",scope,"Branch catalog");
        BigDecimal threshold=q.threshold();String unit=q.unit()==null||q.unit().isBlank()?null:q.unit().trim();
        if(intent==OUT_OF_STOCK)threshold=BigDecimal.ZERO;
        if(intent==LOW_STOCK){
            var n=NUMBER.matcher(text);if(threshold==null&&n.find()){threshold=new BigDecimal(n.group(1));if(unit==null&&n.group(2)!=null)unit=n.group(2);}
            if(unit==null&&ingredient!=null)unit=ingredient.unit();
            if(threshold==null||unit==null)return plain(intent,mode,"There are no configured reorder levels in KitchenPulse. Set a quantity and unit, for example “stock below 5 kg”, or select an ingredient with its stock unit. For completely empty recorded stock, ask “out of stock”.",scope,"Stock counts");
        }else if(intent!=OUT_OF_STOCK){threshold=null;unit=null;}
        else if(unit==null&&ingredient!=null)unit=ingredient.unit();
        if(intent==LOW_STOCK&&ingredient!=null&&!ingredient.unit().equalsIgnoreCase(unit))throw new BusinessRuleException("Threshold unit must match the ingredient stock unit ("+ingredient.unit()+")");
        int days=q.days()==null?30:q.days();if(q.days()==null){var m=DAYS.matcher(text);if(m.find())days=Integer.parseInt(m.group(1));if(days<1||days>90)throw new BusinessRuleException("History range must be between 1 and 90 days");}
        LocalDate toDate=LocalDate.now(ZoneId.of("Asia/Seoul")),fromDate=toDate.minusDays(days-1);
        if(intent==PURCHASE_COST||intent==PURCHASE_HISTORY){
            String lower=text.toLowerCase(Locale.ROOT);
            if(lower.contains("this month"))fromDate=toDate.withDayOfMonth(1);
            else if(lower.contains("last month")){toDate=toDate.withDayOfMonth(1).minusDays(1);fromDate=toDate.withDayOfMonth(1);}
            else if(lower.contains("today"))fromDate=toDate;
            else if(lower.contains("yesterday")){toDate=toDate.minusDays(1);fromDate=toDate;}
            var dm=Pattern.compile("\\b(\\d{4}-\\d{2}-\\d{2})\\b").matcher(text);
            if(dm.find()){try{fromDate=LocalDate.parse(dm.group(1));toDate=dm.find()?LocalDate.parse(dm.group(1)):fromDate;}
                catch(java.time.DateTimeException e){throw new BusinessRuleException("Use valid dates in YYYY-MM-DD format");}}
            if(fromDate.isAfter(toDate)||toDate.isAfter(LocalDate.now(ZoneId.of("Asia/Seoul")))||fromDate.plusDays(366).isBefore(toDate))
                throw new BusinessRuleException("Purchase date range must be valid, at most 366 days, and not in the future");
        }
        String status=intent==PENDING_APPROVALS?"SUBMITTED":null;
        if(intent==REQUEST_STATUS){String lower=text.toLowerCase(Locale.ROOT);if(lower.contains("partially approved"))status="PARTIALLY_APPROVED";else if(lower.contains("rejected"))status="REJECTED";else if(lower.contains("approved"))status="APPROVED";else if(lower.contains("draft"))status="DRAFT";else if(lower.contains("submitted"))status="SUBMITTED";}
        var p=new MapSqlParameterSource().addValue("branches",visible.stream().map(BranchResponse::id).toList())
            .addValue("ingredientId",ingredientId,Types.BIGINT).addValue("threshold",threshold,Types.NUMERIC)
            .addValue("unit",unit,Types.VARCHAR).addValue("days",days,Types.INTEGER).addValue("status",status,Types.VARCHAR)
            .addValue("fromDate",fromDate,Types.DATE).addValue("toDate",toDate,Types.DATE);
        var data=reads.read(intent,p);boolean truncated=data.size()>50;var rows=List.copyOf(data.subList(0,Math.min(50,data.size())));
        String label=switch(intent){
            case CURRENT_STOCK->"Latest submitted count per ingredient and branch. This is the last recorded quantity, not a live consumption balance.";
            case OUT_OF_STOCK->"Latest recorded quantities equal to zero. An ingredient with no recorded count is unknown, not zero.";
            case LOW_STOCK->"Latest recorded quantities at or below "+threshold.stripTrailingZeros().toPlainString()+" "+unit+". This is your selected threshold, not a configured reorder policy.";
            case STOCK_HISTORY->"Submitted stock-count history for the last "+days+" days. Times are UTC.";
            case STOCK_CHANGE->"Comparison of the two latest submitted counts for each branch and ingredient. Difference is not proven consumption.";
            case INGREDIENTS->"Ingredient catalog details and stock units.";
            case PENDING_APPROVALS->"Submitted requests awaiting review.";
            case REQUEST_STATUS->"Ingredient request statuses. Draft, submitted, approved, partially approved and rejected are distinct.";
            case DISPATCH_HISTORY->"Recorded warehouse dispatches. Dispatched does not mean delivered; driver delivery tracking is not yet implemented.";
            case STOCK_VALUE->"Estimated value of the recorded active-ingredient counts at the latest entered unit prices (KRW). Unrecorded stock is unknown; missing prices are never treated as zero. The known subtotal excludes missing prices; the complete recorded-stock value is blank if any are missing.";
            case INGREDIENT_PRICES->"Latest manually entered prices in KRW per ingredient stock unit. Blank means no price is recorded.";
            case PURCHASE_COST->"Recorded purchase cost from "+fromDate+" through "+toDate+" (Korea dates, KRW). Excludes voided entries; not an invoice or all business expenses.";
            case PURCHASE_HISTORY->"Recorded non-voided purchases from "+fromDate+" through "+toDate+" (Korea dates, KRW).";
            default->"Read-only results.";
        };
        if(!rows.isEmpty()&&intent==STOCK_VALUE){
            var total=rows.getFirst();
            if(total.get("totalValue")!=null)label="Total recorded-stock value: ₩"+money(total.get("totalValue"))+". "+label;
            else if(((Number)total.get("recordedItems")).longValue()==0)label="No recorded stock found. "+label;
            else label="Known subtotal: ₩"+money(total.get("knownValue"))+"; "+total.get("missingPrices")+" recorded item(s) lack prices. "+label;
        }
        if(!rows.isEmpty()&&intent==PURCHASE_COST){
            var total=rows.getFirst();
            label="Total recorded purchase cost: ₩"+money(total.get("totalCost"))+" from "+total.get("purchaseRecords")+" purchase records. "+label;
        }
        if(rows.size()==1&&!truncated){
            var r=rows.getFirst();
            if(intent==CURRENT_STOCK||intent==OUT_OF_STOCK||intent==LOW_STOCK){
                label=r.get("branch")+" last recorded "+r.get("quantity")+" "+r.get("unit")+" of "+r.get("ingredient")+". "+label;
            }else if(intent==STOCK_CHANGE){
                label=r.get("ingredient")+" in "+r.get("branch")+" changed from "+r.get("previous")+" to "+r.get("latest")+" "+r.get("unit")+". "+label;
            }else if(intent==PENDING_APPROVALS||intent==REQUEST_STATUS){
                label="Request #"+r.get("requestId")+" in "+r.get("branch")+" is "+r.get("status")+". "+label;
            }
        }
        String count=rows.isEmpty()?" No matching records were found in your permitted scope.":truncated?" Showing the first 50 matching records; narrow the filters for more.":" Found "+rows.size()+" matching record"+(rows.size()==1?".":"s.");
        List<AssistantAnswer.Column> cols=switch(intent){
            case CURRENT_STOCK,LOW_STOCK,OUT_OF_STOCK,STOCK_HISTORY->cols("branch:Branch","ingredient:Ingredient","quantity:Quantity","unit:Unit","countedAt:Counted at (UTC)","stockCountId:Count ID");
            case STOCK_CHANGE->cols("branch:Branch","ingredient:Ingredient","unit:Unit","latest:Latest","previous:Previous","difference:Change","latestAt:Latest (UTC)","previousAt:Previous (UTC)","stockCountId:Count ID","previousStockCountId:Previous ID");
            case INGREDIENTS->cols("ingredient:Ingredient","stockUnit:Stock unit","unit:Symbol","active:Active","ingredientId:Ingredient ID");
            case PENDING_APPROVALS,REQUEST_STATUS->cols("branch:Branch","requestId:Request ID","status:Status","createdAt:Created (UTC)","submittedAt:Submitted (UTC)","reviewedAt:Reviewed (UTC)");
            case DISPATCH_HISTORY->cols("branch:Branch","dispatchId:Dispatch ID","requestId:Request ID","ingredient:Ingredient","quantity:Dispatched","unit:Unit","dispatchedAt:Dispatched at (UTC)");
            case STOCK_VALUE->cols("branch:Branch","ingredient:Ingredient","recordedItems:Recorded items","missingPrices:Missing prices","knownValue:Known subtotal (KRW)","totalValue:Total value (KRW)");
            case INGREDIENT_PRICES->cols("ingredient:Ingredient","unit:Stock unit","unitPrice:Unit price (KRW)","recordedAt:Recorded at (UTC)");
            case PURCHASE_COST->cols("branch:Branch","ingredient:Ingredient","purchaseRecords:Records","totalCost:Purchase cost (KRW)");
            case PURCHASE_HISTORY->cols("branch:Branch","ingredient:Ingredient","purchaseId:Purchase ID","quantity:Quantity","unit:Unit","unitPrice:Unit price (KRW)","lineCost:Line cost (KRW)","purchasedOn:Purchase date","reference:Reference");
            default->List.of();
        };
        String source=switch(intent){case INGREDIENTS->"Ingredient catalog";case PENDING_APPROVALS,REQUEST_STATUS->"Ingredient requests";case DISPATCH_HISTORY->"Warehouse dispatch records";case STOCK_VALUE->"Submitted stock counts + recorded ingredient prices";case INGREDIENT_PRICES->"Recorded ingredient prices";case PURCHASE_COST,PURCHASE_HISTORY->"Recorded purchase ledger";default->"Submitted stock counts";};
        return new AssistantAnswer(intent.name(),mode,label+count,scope,source,Instant.now(),truncated,cols,rows);
    }
    private static String money(Object value){return new java.text.DecimalFormat("#,##0").format(value);}
    private static boolean mentions(String q,String word){return word!=null&&!word.isBlank()&&Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])"+Pattern.quote(word)+"(?![\\p{L}\\p{N}])").matcher(q).find();}
    private static List<AssistantAnswer.Column> cols(String... specs){return Arrays.stream(specs).map(s->s.split(":",2)).map(a->new AssistantAnswer.Column(a[0],a[1])).toList();}
    private static AssistantAnswer plain(AssistantIntent intent,String mode,String answer,String scope,String source){return new AssistantAnswer(intent.name(),mode,answer,scope,source,Instant.now(),false,List.of(),List.of());}
}
