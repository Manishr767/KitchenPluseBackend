package com.manish.kitchenpulse;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AssistantApiTest extends AbstractIntegrationTest {
    private String endpoint="/api/assistant/ask";
    @Test void assistantUsesAuthorizedActualCountsAndIsReadOnly() throws Exception {
        String admin=adminToken();long a=createBranch(),b=createBranch();
        var units=getJson("/api/units",admin).andReturn().getResponse().getContentAsString();
        long unit=((List<Integer>) JsonPath.read(units,"$[?(@.symbol=='kg')].id")).get(0).longValue();
        long rice=idOf(postJson("/api/ingredients",admin,Map.of("name",unique("Rice"),"stockUnitId",unit)).andExpect(status().isCreated()));
        String staff=createBranchStaff(a).token();String other=createBranchStaff(b).token();
        postJson("/api/stock-counts",staff,Map.of("branchId",a,"items",List.of(Map.of("ingredientId",rice,"quantity",10)))).andExpect(status().isCreated());
        postJson("/api/stock-counts",staff,Map.of("branchId",a,"items",List.of(Map.of("ingredientId",rice,"quantity",3)))).andExpect(status().isCreated());
        postJson("/api/stock-counts",other,Map.of("branchId",b,"items",List.of(Map.of("ingredientId",rice,"quantity",99)))).andExpect(status().isCreated());
        postJson(endpoint,null,Map.of("question","Show stock")).andExpect(status().isUnauthorized());
        postJson(endpoint,staff,Map.of("question","Show latest stock","ingredientId",rice)).andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(1)).andExpect(jsonPath("$.rows[0].quantity").value(3));
        postJson(endpoint,staff,Map.of("question","Show stock","branchId",b)).andExpect(status().isForbidden());
        postJson(endpoint,admin,Map.of("question","Show latest stock","ingredientId",rice)).andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(2));
        postJson(endpoint,staff,Map.of("question","Show stock history","ingredientId",rice)).andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(2));
        postJson(endpoint,staff,Map.of("question","Compare latest stock counts","ingredientId",rice)).andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].difference").value(-7));
        postJson(endpoint,staff,Map.of("question","stock below 5 kg","ingredientId",rice)).andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(1));
        postJson(endpoint,staff,Map.of("question","Delete stock records")).andExpect(status().isOk()).andExpect(jsonPath("$.intent").value("HELP"));
        postJson(endpoint,staff,Map.of("question","Show latest stock","ingredientId",rice)).andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].quantity").value(3));
        postJson(endpoint,staff,Map.of("question","Show dispatch history")).andExpect(status().isForbidden());
        var driver=createStaff("DELIVERY_PERSON").token();
        postJson(endpoint,driver,Map.of("question","Show stock")).andExpect(status().isForbidden());
        postJson(endpoint,driver,Map.of("question","Show ingredient catalog","ingredientId",rice)).andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(1));
    }
}
