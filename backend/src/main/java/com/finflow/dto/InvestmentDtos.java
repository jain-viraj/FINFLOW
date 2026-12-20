package com.finflow.dto;

import com.finflow.enums.InvestmentType;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class InvestmentDtos {
    private InvestmentDtos() {}

    public record Input(
            @NotBlank @Size(max = 120) String name,
            @NotNull InvestmentType type,
            @NotNull @DecimalMin("0.00") @Digits(integer = 17, fraction = 2) BigDecimal investedAmount,
            @DecimalMin("0.00") @Digits(integer = 17, fraction = 2) BigDecimal marketValue,
            @NotNull LocalDate purchaseDate,
            @NotNull @DecimalMin("0.000001") @Digits(integer = 13, fraction = 6) BigDecimal quantity,
            @Size(max = 1000) String notes,
            @Size(max = 24) String instrumentKey,
            @Size(max = 80) String sector,
            @Size(max = 50) String symbol) {
        public Input(String name,InvestmentType type,BigDecimal investedAmount,BigDecimal marketValue,LocalDate purchaseDate,
                BigDecimal quantity,String notes,String instrumentKey) {
            this(name,type,investedAmount,marketValue,purchaseDate,quantity,notes,instrumentKey,null,null);
        }
    }

    public record Holding(long id, String name, InvestmentType type, BigDecimal investedAmount,
            BigDecimal marketValue, LocalDate purchaseDate, BigDecimal quantity, String notes,
            Instant valuationAt, String valuationSource, BigDecimal profitLoss, BigDecimal returnPercentage,
            String instrumentKey, BigDecimal unitPrice, String quoteStatus,
            String sector, String symbol, BigDecimal averageBuyPrice, BigDecimal dayChange,
            BigDecimal dayChangePercentage, BigDecimal previousCloseValue, BigDecimal portfolioShare,
            boolean stalePrice) {
        public Holding withShare(BigDecimal share) {
            return new Holding(id,name,type,investedAmount,marketValue,purchaseDate,quantity,notes,valuationAt,valuationSource,
                    profitLoss,returnPercentage,instrumentKey,unitPrice,quoteStatus,sector,symbol,averageBuyPrice,dayChange,
                    dayChangePercentage,previousCloseValue,share,stalePrice);
        }
        @com.fasterxml.jackson.annotation.JsonProperty("investedExact") public String investedExact(){return exact(investedAmount);}
        @com.fasterxml.jackson.annotation.JsonProperty("valueExact") public String valueExact(){return exact(marketValue);}
        @com.fasterxml.jackson.annotation.JsonProperty("profitExact") public String profitExact(){return exact(profitLoss);}
        @com.fasterxml.jackson.annotation.JsonProperty("dayChangeExact") public String dayChangeExact(){return exact(dayChange);}
        @com.fasterxml.jackson.annotation.JsonProperty("previousCloseExact") public String previousCloseExact(){return exact(previousCloseValue);}
    }

    public record Allocation(InvestmentType type, BigDecimal value, BigDecimal percentage) {}

    public record Totals(BigDecimal investedAmount, BigDecimal marketValue, BigDecimal profitLoss,
            BigDecimal returnPercentage, int unpricedHoldings, BigDecimal dayChange, BigDecimal dayChangePercentage,
            int dayChangeHoldings, int staleHoldings, Instant pricesAsOf) {}

    public record Portfolio(Totals totals, List<Allocation> allocation, List<Holding> holdings, boolean marketEnabled,
                            int stalePriceHours, BigDecimal concentrationThreshold) {}

    public record DeletedHolding(long id,String name,InvestmentType type,String symbol,Instant deletedAt,Instant restoreUntil) {}

    private static String exact(BigDecimal value){return value==null?null:value.toPlainString();}

    public record PeriodHolding(Holding holding, LocalDate openingDate, LocalDate closingDate,
            BigDecimal openingValue, BigDecimal closingValue, BigDecimal change, BigDecimal returnPercentage,
            String basis) {}

    public record PeriodReport(LocalDate start, LocalDate end, Portfolio portfolio,
            BigDecimal investedDuringPeriod, BigDecimal comparableOpeningValue, BigDecimal comparableClosingValue,
            BigDecimal periodChange, BigDecimal periodReturn, int comparableHoldings, List<PeriodHolding> holdings) {}
}
