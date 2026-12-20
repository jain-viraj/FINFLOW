package com.finflow.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.YearMonth;

public final class BudgetDtos {
    private BudgetDtos() {}

    public record Input(@NotNull YearMonth month, @NotBlank @Size(max = 30) String category,
            @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal amount) {}

    public record Entry(long id, YearMonth month, TransactionDtos.CategoryOption category,
            BigDecimal amount, BigDecimal spent, BigDecimal remaining, BigDecimal utilization,
            BigDecimal previousMonthSpent,BigDecimal committed) {}
}
