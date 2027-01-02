package com.manish.kitchenpulse;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CostApiTest extends AbstractIntegrationTest {
    @Test void financeIsRoleProtectedAndTotalsComeFromRecordedPricesAndPurchases() throws Exception {
        String admin=adminToken();
        long branch=createBranch();
        String staff=createBranchStaff(branch).token();
        String units=getJson("/api/units",admin).andReturn().getResponse().getContentAsString();
        long kg=((List<Integer>)JsonPath.read(units,"$[?(@.symbol=='kg')].id")).getFirst().longValue();
        long ingredient=idOf(postJson("/api/ingredients",admin,Map.of("name",unique("Cost Rice"),"stockUnitId",kg)).andExpect(status().isCreated()));
        postJson("/api/stock-counts",staff,Map.of("branchId",branch,"items",List.of(Map.of("ingredientId",ingredient,"quantity",3)))).andExpect(status().isCreated());
        var valuation=Map.of("question","total cost","branchId",branch,"ingredientId",ingredient);
        postJson("/api/assistant/ask",admin,valuation).andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].missingPrices").value(1)).andExpect(jsonPath("$.rows[0].totalValue").doesNotExist());
        postJson("/api/assistant/ask",staff,valuation).andExpect(status().isForbidden());
        getJson("/api/costs/prices",staff).andExpect(status().isForbidden());
        postJson("/api/costs/prices",staff,Map.of("ingredientId",ingredient,"unitPrice",5000)).andExpect(status().isForbidden());
        postJson("/api/costs/prices",admin,Map.of("ingredientId",ingredient,"unitPrice",5000)).andExpect(status().isCreated());
        postJson("/api/assistant/ask",admin,valuation).andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].totalValue").value(15000));
        postJson("/api/assistant/ask",admin,Map.of("question","list of ingridient","ingredientId",ingredient)).andExpect(status().isOk()).andExpect(jsonPath("$.intent").value("INGREDIENTS"));
        String day=LocalDate.now(ZoneId.of("Asia/Seoul")).toString();
        var purchase=Map.of("requestKey",UUID.randomUUID().toString(),"branchId",branch,"ingredientId",ingredient,"quantity",10,"unitPrice",4000,"purchasedOn",day,"reference","Test purchase");
        long id=idOf(postJson("/api/costs/purchases",admin,purchase).andExpect(status().isCreated()));
        postJson("/api/costs/purchases",admin,purchase).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
        var costs=Map.of("question","purchase cost from "+day+" to "+day,"branchId",branch,"ingredientId",ingredient);
        postJson("/api/assistant/ask",admin,costs).andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].totalCost").value(40000)).andExpect(jsonPath("$.rows[0].purchaseRecords").value(1));
        postJson("/api/costs/purchases/"+id+"/void",staff,Map.of("reason","Mistake")).andExpect(status().isForbidden());
        postJson("/api/costs/purchases/"+id+"/void",admin,Map.of("reason","Mistake")).andExpect(status().isOk());
        postJson("/api/assistant/ask",admin,costs).andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].totalCost").value(0));
    }
}
