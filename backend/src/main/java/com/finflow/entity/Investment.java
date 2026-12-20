package com.finflow.entity;

import com.finflow.enums.InvestmentType;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "investments")
public class Investment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", updatable = false)
    private User owner;

    @Column(nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 24)
    private InvestmentType type;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal investedAmount;

    @Column(precision = 19, scale = 2)
    private BigDecimal marketValue;

    @Column(nullable = false)
    private LocalDate purchaseDate;

    @Column(nullable = false, precision = 19, scale = 6)
    private BigDecimal quantity;

    @Column(nullable = false, length = 1000)
    private String notes;

    @Column
    private Instant valuationAt;

    @Column(length = 24)
    private String instrumentKey;

    @Column(nullable = false, length = 24)
    private String valuationSource;

    @Column(length = 80)
    private String sector;

    @Column(length = 50)
    private String symbol;

    @Column
    private Instant deletedAt;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    protected Investment() {}

    public Investment(User owner) {
        this.owner = owner;
    }

    public void updateDetails(String name, InvestmentType type, BigDecimal investedAmount,
            LocalDate purchaseDate, BigDecimal quantity, String notes) {
        this.name = name;
        this.type = type;
        this.investedAmount = investedAmount;
        this.purchaseDate = purchaseDate;
        this.quantity = quantity;
        this.notes = notes;
    }

    public void recordValuation(BigDecimal totalValue, Instant observedAt, String source) {
        marketValue = totalValue;
        valuationAt = observedAt;
        valuationSource = source;
    }

    public void linkInstrument(String key, String source) {
        instrumentKey = key;
        if (key != null) recordValuation(null, null, source);
    }

    public void updateClassification(String sector, String symbol) {
        this.sector = sector == null || sector.isBlank() ? null : sector.strip();
        this.symbol = symbol == null || symbol.isBlank() ? null : symbol.strip();
    }

    public void softDelete(Instant when) { deletedAt = when; }
    public void restore() { deletedAt = null; }

    public Long getId() { return id; }
    public String getName() { return name; }
    public InvestmentType getType() { return type; }
    public BigDecimal getInvestedAmount() { return investedAmount; }
    public BigDecimal getMarketValue() { return marketValue; }
    public LocalDate getPurchaseDate() { return purchaseDate; }
    public BigDecimal getQuantity() { return quantity; }
    public String getNotes() { return notes; }
    public Instant getValuationAt() { return valuationAt; }
    public String getValuationSource() { return valuationSource; }
    public String getInstrumentKey() { return instrumentKey; }
    public String getSector() { return sector; }
    public String getSymbol() { return symbol; }
    public Instant getDeletedAt() { return deletedAt; }
}
