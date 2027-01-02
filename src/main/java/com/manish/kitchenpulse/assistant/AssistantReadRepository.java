package com.manish.kitchenpulse.assistant;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Map;

/** A deliberately small allowlist of parameterized SELECTs. No model- or user-supplied SQL. */
@Repository
class AssistantReadRepository {
    private final NamedParameterJdbcTemplate jdbc;
    AssistantReadRepository(NamedParameterJdbcTemplate jdbc){ this.jdbc=jdbc; }
    record IngredientRef(long id,String name,String unit){}
    List<IngredientRef> ingredientRefs(){return jdbc.query("""
        SELECT i.id,i.name,u.symbol FROM ingredient i JOIN unit u ON u.id=i.stock_unit_id
        ORDER BY i.name LIMIT 1000
        """,(r,n)->new IngredientRef(r.getLong("id"),r.getString("name"),r.getString("symbol")));}
    private static final String LATEST="""
        WITH ranked AS (
          SELECT sc.branch_id,sci.ingredient_id,sci.quantity,sc.counted_at,sc.id,
            ROW_NUMBER() OVER(PARTITION BY sc.branch_id,sci.ingredient_id ORDER BY sc.counted_at DESC,sc.id DESC) AS rn
          FROM stock_count sc JOIN stock_count_item sci ON sci.stock_count_id=sc.id
          WHERE sc.status='SUBMITTED' AND sc.branch_id IN (:branches)
            AND (CAST(:ingredientId AS BIGINT) IS NULL OR sci.ingredient_id=:ingredientId)
        )
        """;
    private static final String STOCK=LATEST+"""
        SELECT b.name AS "branch",i.name AS "ingredient",r.quantity AS "quantity",u.symbol AS "unit",
           r.counted_at AS "countedAt",r.id AS "stockCountId"
        FROM ranked r JOIN branch b ON b.id=r.branch_id
          JOIN ingredient i ON i.id=r.ingredient_id JOIN unit u ON u.id=i.stock_unit_id
        WHERE r.rn=1 AND i.is_active=TRUE
          AND (CAST(:threshold AS NUMERIC) IS NULL OR r.quantity<=:threshold)
          AND (CAST(:unit AS VARCHAR) IS NULL OR LOWER(u.symbol)=LOWER(:unit))
        ORDER BY b.name,i.name,r.id LIMIT 51
        """;
    private static final String HISTORY="""
        SELECT b.name AS "branch",i.name AS "ingredient",sci.quantity AS "quantity",u.symbol AS "unit",
           sc.counted_at AS "countedAt",sc.id AS "stockCountId"
        FROM stock_count sc JOIN stock_count_item sci ON sci.stock_count_id=sc.id
          JOIN branch b ON b.id=sc.branch_id JOIN ingredient i ON i.id=sci.ingredient_id
          JOIN unit u ON u.id=i.stock_unit_id
        WHERE sc.status='SUBMITTED' AND sc.branch_id IN (:branches)
          AND (CAST(:ingredientId AS BIGINT) IS NULL OR sci.ingredient_id=:ingredientId)
          AND sc.counted_at >= (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')-(:days * INTERVAL '1 day')
        ORDER BY sc.counted_at DESC,sc.id DESC,i.name LIMIT 51
        """;
    private static final String CHANGE=LATEST+"""
        SELECT b.name AS "branch",i.name AS "ingredient",u.symbol AS "unit",cur.quantity AS "latest",
           prev.quantity AS "previous",(cur.quantity-prev.quantity) AS "difference",
           cur.counted_at AS "latestAt",prev.counted_at AS "previousAt",
           cur.id AS "stockCountId",prev.id AS "previousStockCountId"
        FROM ranked cur JOIN ranked prev ON prev.branch_id=cur.branch_id AND prev.ingredient_id=cur.ingredient_id AND prev.rn=2
          JOIN branch b ON b.id=cur.branch_id JOIN ingredient i ON i.id=cur.ingredient_id
          JOIN unit u ON u.id=i.stock_unit_id
        WHERE cur.rn=1 AND i.is_active=TRUE
        ORDER BY b.name,i.name LIMIT 51
        """;
    private static final String CATALOG="""
        SELECT i.name AS "ingredient",u.name AS "stockUnit",u.symbol AS "unit",i.is_active AS "active",i.id AS "ingredientId"
        FROM ingredient i JOIN unit u ON u.id=i.stock_unit_id
        WHERE CAST(:ingredientId AS BIGINT) IS NULL OR i.id=:ingredientId
        ORDER BY i.name LIMIT 51
        """;
    private static final String REQUESTS="""
        SELECT b.name AS "branch",r.id AS "requestId",r.status AS "status",r.created_at AS "createdAt",
          r.submitted_at AS "submittedAt",r.reviewed_at AS "reviewedAt"
        FROM ingredient_request r JOIN branch b ON b.id=r.branch_id
        WHERE r.branch_id IN (:branches)
          AND (CAST(:status AS VARCHAR) IS NULL OR r.status=:status)
          AND (CAST(:ingredientId AS BIGINT) IS NULL OR EXISTS (
            SELECT 1 FROM ingredient_request_item ri WHERE ri.ingredient_request_id=r.id AND ri.ingredient_id=:ingredientId))
        ORDER BY r.created_at DESC,r.id DESC LIMIT 51
        """;
    private static final String DISPATCH="""
        SELECT b.name AS "branch",wd.id AS "dispatchId",r.id AS "requestId",i.name AS "ingredient",
          wdi.dispatched_quantity AS "quantity",u.symbol AS "unit",wd.dispatched_at AS "dispatchedAt"
        FROM warehouse_dispatch wd JOIN ingredient_request r ON r.id=wd.ingredient_request_id
          JOIN branch b ON b.id=r.branch_id JOIN warehouse_dispatch_item wdi ON wdi.warehouse_dispatch_id=wd.id
          JOIN ingredient i ON i.id=wdi.ingredient_id JOIN unit u ON u.id=i.stock_unit_id
        WHERE r.branch_id IN (:branches)
          AND (CAST(:ingredientId AS BIGINT) IS NULL OR wdi.ingredient_id=:ingredientId)
        ORDER BY wd.dispatched_at DESC,wd.id DESC,i.name LIMIT 51
        """;
    private static final String COST_PRICES="""
        SELECT i.name AS "ingredient",u.symbol AS "unit",p.unit_price AS "unitPrice",p.recorded_at AS "recordedAt",
          'KRW' AS "currency"
        FROM ingredient i JOIN unit u ON u.id=i.stock_unit_id
        LEFT JOIN LATERAL (SELECT unit_price,recorded_at FROM ingredient_price WHERE ingredient_id=i.id
            ORDER BY recorded_at DESC,id DESC LIMIT 1) p ON true
        WHERE i.is_active=true AND (CAST(:ingredientId AS BIGINT) IS NULL OR i.id=:ingredientId)
        ORDER BY i.name LIMIT 51
        """;
    private static final String STOCK_VALUE=LATEST+"""
        SELECT CASE WHEN GROUPING(b.id)=1 THEN 'All selected branches' ELSE b.name||' ('||b.code||')' END AS "branch",
          CASE WHEN GROUPING(i.name)=1 THEN 'Total' ELSE i.name END AS "ingredient",
          COUNT(*) AS "recordedItems",COUNT(*) FILTER(WHERE p.unit_price IS NULL) AS "missingPrices",
          COALESCE(SUM(ROUND(r.quantity*p.unit_price,0)),0) AS "knownValue",
          CASE WHEN COUNT(*)>0 AND COUNT(*) FILTER(WHERE p.unit_price IS NULL)=0
             THEN SUM(ROUND(r.quantity*p.unit_price,0)) ELSE NULL END AS "totalValue",
          'KRW' AS "currency"
        FROM ranked r JOIN branch b ON b.id=r.branch_id JOIN ingredient i ON i.id=r.ingredient_id
        LEFT JOIN LATERAL (SELECT unit_price FROM ingredient_price WHERE ingredient_id=i.id
            ORDER BY recorded_at DESC,id DESC LIMIT 1) p ON true
        WHERE r.rn=1 AND i.is_active=true
        GROUP BY GROUPING SETS ((),(b.id,b.name,b.code),(b.id,b.name,b.code,i.id,i.name))
        ORDER BY GROUPING(b.id) DESC,b.name,b.id,GROUPING(i.name) DESC,i.name LIMIT 51
        """;
    private static final String PURCHASE_COST="""
        SELECT CASE WHEN GROUPING(b.id)=1 THEN 'All selected branches' ELSE b.name||' ('||b.code||')' END AS "branch",
          CASE WHEN GROUPING(i.name)=1 THEN 'Total' ELSE i.name END AS "ingredient",
          COUNT(*) AS "purchaseRecords",COALESCE(SUM(ROUND(p.quantity*p.unit_price,0)),0) AS "totalCost",
          'KRW' AS "currency"
        FROM ingredient_purchase p JOIN branch b ON b.id=p.branch_id JOIN ingredient i ON i.id=p.ingredient_id
        WHERE p.voided_at IS NULL AND p.branch_id IN (:branches) AND p.purchased_on BETWEEN :fromDate AND :toDate
          AND (CAST(:ingredientId AS BIGINT) IS NULL OR p.ingredient_id=:ingredientId)
        GROUP BY GROUPING SETS ((),(b.id,b.name,b.code),(b.id,b.name,b.code,i.id,i.name))
        ORDER BY GROUPING(b.id) DESC,b.name,b.id,GROUPING(i.name) DESC,i.name LIMIT 51
        """;
    private static final String PURCHASE_HISTORY="""
        SELECT b.name AS "branch",i.name AS "ingredient",p.id AS "purchaseId",p.quantity,u.symbol AS "unit",
          p.unit_price AS "unitPrice",ROUND(p.quantity*p.unit_price,0) AS "lineCost",p.purchased_on AS "purchasedOn",
          p.reference AS "reference",'KRW' AS "currency"
        FROM ingredient_purchase p JOIN branch b ON b.id=p.branch_id JOIN ingredient i ON i.id=p.ingredient_id
          JOIN unit u ON u.id=i.stock_unit_id
        WHERE p.voided_at IS NULL AND p.branch_id IN (:branches) AND p.purchased_on BETWEEN :fromDate AND :toDate
          AND (CAST(:ingredientId AS BIGINT) IS NULL OR p.ingredient_id=:ingredientId)
        ORDER BY p.purchased_on DESC,p.id DESC LIMIT 51
        """;
    List<Map<String,Object>> read(AssistantIntent intent,MapSqlParameterSource p){
        String sql=switch(intent){
            case CURRENT_STOCK,LOW_STOCK,OUT_OF_STOCK->STOCK;
            case STOCK_HISTORY->HISTORY;
            case STOCK_CHANGE->CHANGE;
            case INGREDIENTS->CATALOG;
            case PENDING_APPROVALS,REQUEST_STATUS->REQUESTS;
            case DISPATCH_HISTORY->DISPATCH;
            case STOCK_VALUE->STOCK_VALUE;
            case INGREDIENT_PRICES->COST_PRICES;
            case PURCHASE_COST->PURCHASE_COST;
            case PURCHASE_HISTORY->PURCHASE_HISTORY;
            case HELP->throw new IllegalArgumentException("HELP has no database operation");
        };
        return jdbc.queryForList(sql,p).stream().map(row -> {
            row.replaceAll((k,v) -> v instanceof java.sql.Timestamp timestamp ? timestamp.toLocalDateTime().toString()+"Z" : v instanceof java.sql.Date date ? date.toLocalDate().toString() : v);
            return row;
        }).toList();
    }
}
