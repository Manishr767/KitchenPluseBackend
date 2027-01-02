package com.manish.kitchenpulse.assistant;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record AssistantAnswer(String intent, String mode, String answer, String scope,
                              String source, Instant generatedAt, boolean truncated,
                              List<Column> columns, List<Map<String,Object>> rows) {
    public record Column(String key, String label) {}
}
