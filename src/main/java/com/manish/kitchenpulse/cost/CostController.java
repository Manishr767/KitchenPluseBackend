package com.manish.kitchenpulse.cost;

import com.manish.kitchenpulse.common.BusinessRuleException;
import com.manish.kitchenpulse.common.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@RestController
@RequestMapping("/api/costs")
@PreAuthorize("hasAnyRole('ADMIN','CENTRAL_OFFICE_STAFF')")
public class CostController {
    private final NamedParameterJdbcTemplate jdbc;
    private static final ZoneId KOREA=ZoneId.of("Asia/Seoul");
    public CostController(NamedParameterJdbcTemplate jdbc){this.jdbc=jdbc;}

    public record PriceInput(@NotNull @Positive Long ingredientId,
        @NotNull @DecimalMin("0") @Digits(integer=14,fraction=4) BigDecimal unitPrice){}
    public record PurchaseInput(@NotNull UUID requestKey,@NotNull @Positive Long branchId,
        @NotNull @Positive Long ingredientId,@NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=12,fraction=3) BigDecimal quantity,
        @NotNull @DecimalMin("0") @Digits(integer=14,fraction=4) BigDecimal unitPrice,
        @NotNull LocalDate purchasedOn,@Size(max=120) String reference){}
    public record VoidInput(@NotBlank @Size(max=250) String reason){}

    @GetMapping("/prices")
    @Transactional(readOnly=true)
    public List<Map<String,Object>> prices(){
        return jdbc.queryForList("""
            SELECT i.id AS "ingredientId",i.name AS "ingredient",u.symbol AS "unit",p.unit_price AS "unitPrice",
                   p.recorded_at AS "recordedAt",'KRW' AS "currency"
            FROM ingredient i JOIN unit u ON u.id=i.stock_unit_id
            LEFT JOIN LATERAL (SELECT unit_price,recorded_at FROM ingredient_price WHERE ingredient_id=i.id
                ORDER BY recorded_at DESC,id DESC LIMIT 1) p ON true
            WHERE i.is_active=true ORDER BY i.name LIMIT 1000
            """,Map.of());
    }

    @PostMapping("/prices")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String,Object> recordPrice(@Valid @RequestBody PriceInput input,@AuthenticationPrincipal AuthenticatedUser user){
        activeIngredient(input.ingredientId());
        return jdbc.queryForMap("""
            INSERT INTO ingredient_price(ingredient_id,unit_price,recorded_by_user_id)
            VALUES(:ingredient,:price,:user) RETURNING id,ingredient_id AS "ingredientId",unit_price AS "unitPrice"
            """,Map.of("ingredient",input.ingredientId(),"price",input.unitPrice(),"user",user.id()));
    }

    @GetMapping("/purchases")
    @Transactional(readOnly=true)
    public List<Map<String,Object>> purchases(
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate to){
        LocalDate end=to==null?LocalDate.now(KOREA):to;
        LocalDate start=from==null?end.minusDays(29):from;
        if(start.isAfter(end)||start.plusDays(366).isBefore(end))throw new BusinessRuleException("Date range must be at most 366 days");
        return jdbc.queryForList("""
            SELECT p.id,b.name AS "branch",i.name AS "ingredient",u.symbol AS "unit",
                p.quantity,p.unit_price AS "unitPrice",ROUND(p.quantity*p.unit_price,0) AS "lineCost",
                p.purchased_on AS "purchasedOn",p.reference,p.voided_at IS NOT NULL AS "voided",p.void_reason AS "voidReason"
            FROM ingredient_purchase p JOIN branch b ON b.id=p.branch_id JOIN ingredient i ON i.id=p.ingredient_id
            JOIN unit u ON u.id=i.stock_unit_id WHERE p.purchased_on BETWEEN :from AND :to
            ORDER BY p.purchased_on DESC,p.id DESC LIMIT 200
            """,Map.of("from",start,"to",end));
    }

    @PostMapping("/purchases")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String,Object> recordPurchase(@Valid @RequestBody PurchaseInput input,@AuthenticationPrincipal AuthenticatedUser user){
        if(input.purchasedOn().isAfter(LocalDate.now(KOREA)))throw new BusinessRuleException("Purchase date cannot be in the future");
        activeIngredient(input.ingredientId());
        if(jdbc.queryForObject("SELECT count(*) FROM branch WHERE id=:id AND is_active=true",Map.of("id",input.branchId()),Long.class)==0)
            throw new BusinessRuleException("Choose an active branch");
        var args=new MapSqlParameterSource().addValue("key",input.requestKey()).addValue("branch",input.branchId())
            .addValue("ingredient",input.ingredientId()).addValue("quantity",input.quantity()).addValue("price",input.unitPrice())
            .addValue("date",input.purchasedOn()).addValue("reference",input.reference()).addValue("user",user.id());
        var inserted=jdbc.queryForList("""
            INSERT INTO ingredient_purchase(request_key,branch_id,ingredient_id,quantity,unit_price,purchased_on,reference,recorded_by_user_id)
            VALUES(:key,:branch,:ingredient,:quantity,:price,:date,:reference,:user)
            ON CONFLICT(request_key) DO NOTHING RETURNING id
            """,args);
        if(!inserted.isEmpty())return inserted.getFirst();
        var existing=jdbc.queryForList("""
            SELECT id FROM ingredient_purchase WHERE request_key=:key AND branch_id=:branch AND ingredient_id=:ingredient
                AND quantity=:quantity AND unit_price=:price AND purchased_on=:date
                AND reference IS NOT DISTINCT FROM CAST(:reference AS VARCHAR) AND recorded_by_user_id=:user
            """,args);
        if(existing.isEmpty())throw new BusinessRuleException("This purchase key has already been used for different data");
        return existing.getFirst();
    }

    @PostMapping("/purchases/{id}/void")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public Map<String,Object> voidPurchase(@PathVariable long id,@Valid @RequestBody VoidInput input,@AuthenticationPrincipal AuthenticatedUser user){
        int changed=jdbc.update("""
            UPDATE ingredient_purchase SET voided_at=CURRENT_TIMESTAMP AT TIME ZONE 'UTC',voided_by_user_id=:user,void_reason=:reason
            WHERE id=:id AND voided_at IS NULL
            """,Map.of("id",id,"user",user.id(),"reason",input.reason().trim()));
        if(changed!=1)throw new BusinessRuleException("Purchase not found or already voided");
        return Map.of("id",id,"voided",true);
    }

    private void activeIngredient(Long id){
        if(jdbc.queryForObject("SELECT count(*) FROM ingredient WHERE id=:id AND is_active=true",Map.of("id",id),Long.class)==0)
            throw new BusinessRuleException("Choose an active ingredient");
    }
}
