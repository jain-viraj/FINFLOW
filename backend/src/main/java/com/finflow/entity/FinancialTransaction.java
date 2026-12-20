package com.finflow.entity;

import com.finflow.dto.TransactionDtos.Input;
import com.finflow.enums.PaymentMethod;
import com.finflow.enums.TransactionType;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "financial_transactions")
public class FinancialTransaction {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", updatable = false)
    private User owner;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_code")
    private Category category;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 10)
    private TransactionType type;
    @Column(nullable = false, length = 200)
    private String description;
    @Column(nullable = false)
    private LocalDate transactionDate;
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private PaymentMethod paymentMethod;
    @Column(nullable = false, length = 1000)
    private String notes;
    @Column(name = "raw_description", length = 200)
    private String rawDescription;
    @Column(name = "normalized_merchant", length = 180)
    private String normalizedMerchant;
    @Column(nullable = false, length = 16)
    private String classification = "NORMAL";
    @Column(name = "category_source", nullable = false, length = 16)
    private String categorySource = "MANUAL";
    @Column(name = "category_confidence", nullable = false, precision = 3, scale = 2)
    private BigDecimal categoryConfidence = BigDecimal.ONE;
    @Column(name = "matched_rule")
    private Long matchedRule;
    @Column(name = "needs_review", nullable = false)
    private boolean needsReview;
    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected FinancialTransaction() {}

    public FinancialTransaction(User owner, Category category, Input input) {
        this.owner = owner;
        update(category, input);
        rawDescription = input.description();
    }

    public void update(Category category, Input input) {
        if (type != null && type != input.type()) classification = "NORMAL";
        this.category = category;
        amount = input.amount();
        type = input.type();
        description = input.description().strip();
        transactionDate = input.transactionDate();
        paymentMethod = input.paymentMethod();
        notes = input.notes() == null ? "" : input.notes().strip();
    }

    public void categorize(Category category, String classification, String source, BigDecimal confidence,
            Long rule, String merchant, boolean needsReview) {
        this.category = category;
        this.classification = classification;
        this.categorySource = source;
        this.categoryConfidence = confidence;
        this.matchedRule = rule;
        this.normalizedMerchant = merchant;
        this.needsReview = needsReview;
    }

    public void reconcile(Category category, Input input) {
        update(category,input);
        this.rawDescription=input.description().strip();
    }

    public Long getId() { return id; }
    public Category getCategory() { return category; }
    public BigDecimal getAmount() { return amount; }
    public TransactionType getType() { return type; }
    public String getDescription() { return description; }
    public LocalDate getTransactionDate() { return transactionDate; }
    public PaymentMethod getPaymentMethod() { return paymentMethod; }
    public String getNotes() { return notes; }
    public String getRawDescription() { return rawDescription; }
    public String getNormalizedMerchant() { return normalizedMerchant; }
    public String getClassification() { return classification; }
    public String getCategorySource() { return categorySource; }
    public BigDecimal getCategoryConfidence() { return categoryConfidence; }
    public Long getMatchedRule() { return matchedRule; }
    public boolean isNeedsReview() { return needsReview; }
}
