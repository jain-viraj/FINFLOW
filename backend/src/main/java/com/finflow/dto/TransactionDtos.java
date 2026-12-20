package com.finflow.dto;

import com.finflow.entity.Category;
import com.finflow.entity.FinancialTransaction;
import com.finflow.enums.PaymentMethod;
import com.finflow.enums.TransactionType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.Page;

public final class TransactionDtos {
    private TransactionDtos() {}

    public record Input(
            @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal amount,
            @NotNull TransactionType type,
            @NotBlank @Size(max = 30) String category,
            @NotBlank @Size(max = 200) String description,
            @NotNull @PastOrPresent LocalDate transactionDate,
            @NotNull PaymentMethod paymentMethod,
            @Size(max = 1000) String notes) {}

    public record ImportBatch(@NotEmpty @Size(max = 1000) List<@NotNull @Valid Input> rows,
            @Size(max=1000) java.util.Map<@Min(0) Integer,@NotNull @Min(0) Long> paymentMatches) {
        public ImportBatch(List<Input> rows) { this(rows,java.util.Map.of()); }
        public ImportBatch { paymentMatches=paymentMatches==null?java.util.Map.of():java.util.Map.copyOf(paymentMatches); }
    }

    public record ImportResult(int imported, int categorized, int miscellaneous, int duplicates) {}

    public record LearnedRule(boolean applyToExisting) {}

    public record CategoryOption(String code, String name) {
        public static CategoryOption from(Category category) {
            return new CategoryOption(category.getCode(), category.getName());
        }
    }

    public record Entry(Long id, BigDecimal amount, TransactionType type, CategoryOption category,
            String description, LocalDate transactionDate, PaymentMethod paymentMethod, String notes,
            String classification, String categorySource, BigDecimal categoryConfidence, Long matchedRule,
            String normalizedMerchant, boolean needsReview) {
        public static Entry from(FinancialTransaction entry) {
            return new Entry(entry.getId(), entry.getAmount(), entry.getType(), CategoryOption.from(entry.getCategory()),
                    entry.getDescription(), entry.getTransactionDate(), entry.getPaymentMethod(), entry.getNotes(),
                    entry.getClassification(), entry.getCategorySource(), entry.getCategoryConfidence(), entry.getMatchedRule(),
                    entry.getNormalizedMerchant(), entry.isNeedsReview());
        }
    }

    public record Search(@Size(max = 120) String query, LocalDate from, LocalDate to,
            @Size(max = 30) String category, TransactionType type,
            @Pattern(regexp = "NORMAL|REFUND|TRANSFER") String classification,
            @Min(0) Integer page, @Min(1) @Max(100) Integer size,
            @Pattern(regexp = "date|amount|description") String sort,
            @Pattern(regexp = "asc|desc") String direction) {}

    public record Results(List<Entry> items, int page, int size, long totalElements, int totalPages) {
        public static Results from(Page<Entry> page) {
            return new Results(page.getContent(), page.getNumber(), page.getSize(),
                    page.getTotalElements(), page.getTotalPages());
        }
    }
}
