package com.finflow.service;

import com.finflow.dto.DashboardDtos.*;
import com.finflow.dto.TransactionDtos;
import com.finflow.enums.TransactionType;
import com.finflow.repository.TransactionRepository;
import com.finflow.repository.GoalStore;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class DashboardService {
    private final TransactionRepository transactions;
    private final InvestmentService investments;
    private final ZoneId zone;
    private final GoalStore goals;
    private final PaymentService payments;

    public DashboardService(TransactionRepository transactions, InvestmentService investments, GoalStore goals, PaymentService payments,
            @Value("${finflow.finance-zone}") String zone) {
        this.transactions = transactions;
        this.investments = investments;
        this.goals = goals;
        this.payments=payments;
        this.zone = ZoneId.of(zone);
    }

    public Summary summary(long owner, Period period) {
        LocalDate today = LocalDate.now(zone);
        LocalDate month = today.withDayOfMonth(1);
        LocalDate start = switch (period) {
            case DAY -> today;
            case WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MONTH -> month;
            case QUARTER -> month.minusMonths((today.getMonthValue() - 1) % 3);
            case YEAR -> today.withDayOfYear(1);
        };
        LocalDate trendStart = month.minusMonths(5);
        LocalDate queryStart = start.isBefore(trendStart) ? start : trendStart;
        var daily = transactions.dailyTotals(owner, queryStart, today);
        var periodTotals = sum(daily.stream().filter(row -> !row.getDay().isBefore(start)).toList());
        var monthTotals = sum(daily.stream().filter(row -> !row.getDay().isBefore(month)).toList());
        var balance = sum(transactions.balanceTotals(owner, today));
        var categories = expenseCategories(owner, start, today);
        var recent = transactions.findByOwnerIdAndTransactionDateBetweenOrderByTransactionDateDescIdDesc(
                owner, start, today, PageRequest.of(0, 6)).stream().map(TransactionDtos.Entry::from).toList();
        var portfolio = investments.portfolio(owner);
        var reserved = goals.reserved(owner);
        var impact=payments.impact(owner,start,today);
        BigDecimal liability=BigDecimal.valueOf(impact.outstandingPaise(),2);
        BigDecimal emi=BigDecimal.valueOf(impact.monthlyEmiPaise(),2);
        BigDecimal portfolioValue=portfolio.totals().marketValue();
        BigDecimal worth=balance.net().add(portfolioValue==null?BigDecimal.ZERO:portfolioValue).subtract(liability);
        BigDecimal ratio=monthTotals.income.signum()>0?emi.movePointRight(2).divide(monthTotals.income,2,RoundingMode.HALF_UP):null;
        return new Summary(start, today, balance.net(), balance.net().subtract(reserved), reserved, periodTotals.income, periodTotals.expenses,
                periodTotals.net(), monthTotals.savingsRate(), periodTotals.savingsRate(), portfolio.totals().marketValue(),
                portfolio.totals().unpricedHoldings(), portfolio.marketEnabled(),
                buckets(daily, start, today, period), buckets(daily, trendStart, today, Period.YEAR), categories, recent,
                worth,liability,BigDecimal.valueOf(impact.upcomingPaise(),2),emi,ratio,BigDecimal.valueOf(impact.principalPaidPaise(),2),
                BigDecimal.valueOf(impact.interestPaidPaise(),2),impact.upcoming());
    }

    private List<CategoryExpense> expenseCategories(long owner, LocalDate start, LocalDate end) {
        return transactions.categoryTotals(owner, start, end, TransactionType.EXPENSE).stream()
                .filter(row -> row.getAmount().signum() > 0)
                .map(row -> new CategoryExpense(row.getCategory(), row.getAmount())).toList();
    }

    private static List<Bucket> buckets(List<TransactionRepository.DailyTotal> daily,
            LocalDate start, LocalDate end, Period period) {
        UnaryOperator<LocalDate> group = switch (period) {
            case DAY, WEEK -> date -> date;
            case MONTH -> date -> start.plusDays(ChronoUnit.DAYS.between(start, date) / 7 * 7);
            case QUARTER, YEAR -> date -> date.withDayOfMonth(1);
        };
        UnaryOperator<LocalDate> next = switch (period) {
            case DAY, WEEK -> date -> date.plusDays(1);
            case MONTH -> date -> date.plusWeeks(1);
            case QUARTER, YEAR -> date -> date.plusMonths(1);
        };
        Map<LocalDate, Totals> totals = new LinkedHashMap<>();
        for (LocalDate date = start; !date.isAfter(end); date = next.apply(date)) {
            totals.put(date, new Totals());
        }
        for (var row : daily) {
            if (!row.getDay().isBefore(start) && !row.getDay().isAfter(end)) {
                totals.get(group.apply(row.getDay())).add(row);
            }
        }
        return totals.entrySet().stream().map(row ->
                new Bucket(row.getKey(), row.getValue().income, row.getValue().expenses)).toList();
    }

    private static Totals sum(List<? extends TransactionRepository.Total> rows) {
        var total = new Totals();
        rows.forEach(total::add);
        return total;
    }

    private static final class Totals {
        private BigDecimal income = BigDecimal.ZERO;
        private BigDecimal expenses = BigDecimal.ZERO;

        private void add(TransactionRepository.Total row) {
            if (row instanceof TransactionRepository.DailyTotal daily && "REFUND".equals(daily.getClassification())) {
                expenses = expenses.subtract(row.getAmount());
            } else if (row.getType() == TransactionType.INCOME) {
                income = income.add(row.getAmount());
            } else {
                expenses = expenses.add(row.getAmount());
            }
        }

        private BigDecimal net() {
            return income.subtract(expenses);
        }

        private BigDecimal savingsRate() {
            return income.signum() == 0 ? BigDecimal.ZERO
                    : net().movePointRight(2).divide(income, 2, RoundingMode.HALF_UP);
        }
    }
}
