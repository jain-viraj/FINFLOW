package com.finflow.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class DashboardDtos {
    private DashboardDtos() {}

    public enum Period { DAY, WEEK, MONTH, QUARTER, YEAR }

    public record Bucket(LocalDate start, BigDecimal income, BigDecimal expenses) {}
    public record CategoryExpense(String category, BigDecimal amount) {}
    public record Summary(LocalDate start, LocalDate end, BigDecimal balance, BigDecimal availableBalance, BigDecimal goalSavings, BigDecimal income, BigDecimal expenses,
            BigDecimal savings, BigDecimal monthlySavingsRate, BigDecimal periodSavingsRate, BigDecimal portfolioValue, int unpricedHoldings,
            boolean marketEnabled,
            List<Bucket> cashFlow,
            List<Bucket> monthlySpending, List<CategoryExpense> expenseCategories, List<TransactionDtos.Entry> recent,
            BigDecimal totalWealth, BigDecimal loanLiabilities, BigDecimal upcomingPayments, BigDecimal monthlyEmi,
            BigDecimal emiToIncomeRatio, BigDecimal loanPrincipalPaid, BigDecimal loanInterestPaid,
            List<PaymentDtos.Occurrence> upcomingOccurrences) {}
}
