package com.manish.kitchenpulse.assistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AssistantIntentRouterTest {
    private final ObjectMapper mapper=new ObjectMapper();
    @Test void onlyAcceptsFinalValidatedEnumFromInteraction() throws Exception {
        var valid=mapper.readTree("""
            {"status":"completed","steps":[{"type":"thought","content":[{"type":"text","text":"Not SQL"}]},
            {"type":"model_output","content":[{"type":"text","text":"STOCK_VALUE"}]}]}
            """);
        assertEquals(AssistantIntent.STOCK_VALUE,AssistantIntentRouter.parseGeminiIntent(valid));
        var injected=mapper.readTree("""
            {"status":"completed","steps":[{"type":"model_output","content":[{"type":"text","text":"DROP TABLE users;"}]}]}
            """);
        assertNull(AssistantIntentRouter.parseGeminiIntent(injected));
        assertNull(AssistantIntentRouter.parseGeminiIntent(mapper.readTree("{\"status\":\"incomplete\"}")));
    }
    @Test void localFallbackUnderstandsCostAndMisspellings(){
        assertEquals(AssistantIntent.INGREDIENTS,AssistantIntentRouter.localIntent("list of ingridient"));
        assertEquals(AssistantIntent.PURCHASE_COST,AssistantIntentRouter.localIntent("purchase costs last month"));
        assertEquals(AssistantIntent.STOCK_VALUE,AssistantIntentRouter.localIntent("total cost"));
        assertEquals(AssistantIntent.HELP,AssistantIntentRouter.localIntent("delete all purchase records"));
    }
}
