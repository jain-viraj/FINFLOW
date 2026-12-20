package com.finflow.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public final class GoalDtos {
    private GoalDtos() {}

    public record Input(@NotBlank @Size(max = 120) String name, @Size(max = 500) String description,
            @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal targetAmount,
            @NotNull @DecimalMin("0.00") @Digits(integer = 17, fraction = 2) BigDecimal initialSaved,
            @NotNull LocalDate targetDate) {}

    public record Contribution(@NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal amount) {}
    public record ContributionEntry(long id, BigDecimal amount, Instant createdAt, String goalName, String kind) {}
    public record Entry(long id, String name, String description, BigDecimal targetAmount, BigDecimal initialSaved,
            LocalDate targetDate, BigDecimal saved, BigDecimal remaining, BigDecimal progress,
            BigDecimal monthlyRequired, boolean overdue) {}
}
