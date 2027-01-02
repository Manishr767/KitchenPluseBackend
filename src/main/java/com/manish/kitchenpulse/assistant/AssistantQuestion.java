package com.manish.kitchenpulse.assistant;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

/** Selectors are optional. The server always determines the permitted branch scope. */
public record AssistantQuestion(
        @NotBlank @Size(max=500) String question,
        @Positive Long branchId,
        @Positive Long ingredientId,
        @DecimalMin("0") @Digits(integer=10,fraction=3) BigDecimal threshold,
        @Size(max=20) String unit,
        @Min(1) @Max(90) Integer days,
        @Size(max=500) String previousQuestion) { }
