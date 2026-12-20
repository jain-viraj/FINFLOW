package com.finflow.service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

public final class LoanMath {
    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal MONTHS_PERCENT = new BigDecimal("1200");
    private LoanMath() {}
    public record Part(int number, LocalDate date, long payment, long principal, long interest, long balance) {}

    public static long emi(long principal, BigDecimal rate, int months) {
        BigDecimal p = BigDecimal.valueOf(principal);
        BigDecimal r = rate.divide(MONTHS_PERCENT, MC);
        if (r.signum() == 0) return Math.max(1, round(p.divide(BigDecimal.valueOf(months), MC)));
        BigDecimal growth = BigDecimal.ONE.add(r, MC).pow(months, MC);
        return Math.max(1, round(p.multiply(r, MC).multiply(growth, MC).divide(growth.subtract(BigDecimal.ONE, MC), MC)));
    }

    public static LocalDate firstDue(LocalDate start, int day) {
        LocalDate date = RecurringDates.monthDay(YearMonth.from(start), day);
        return date.isAfter(start) ? date : RecurringDates.monthDay(YearMonth.from(start).plusMonths(1), day);
    }

    public static boolean differs(long calculated, long chosen) {
        return BigDecimal.valueOf(chosen).subtract(BigDecimal.valueOf(calculated)).abs()
                .compareTo(BigDecimal.valueOf(calculated).multiply(new BigDecimal("0.02")).max(BigDecimal.valueOf(100))) > 0;
    }

    public static List<Part> schedule(long principal, BigDecimal rate, int months, long payment,
            LocalDate first, int day, int firstNumber, boolean reduceTenure) {
        if (principal <= 0 || payment <= 0 || months <= 0) throw new IllegalArgumentException("Invalid loan schedule.");
        BigDecimal monthly = rate.divide(MONTHS_PERCENT, MC);
        long balance = principal;
        List<Part> rows = new ArrayList<>();
        for (int index = 0; index < months && balance > 0; index++) {
            long interest = round(BigDecimal.valueOf(balance).multiply(monthly, MC));
            long total = Math.addExact(balance, interest);
            boolean last = index == months - 1;
            long paid = last ? total : Math.min(total, payment);
            long principalPart = paid - interest;
            if (principalPart <= 0) throw new IllegalArgumentException("EMI must cover monthly interest and reduce principal.");
            if (reduceTenure && last && total > payment + 1) throw new IllegalArgumentException("Remaining EMI cannot repay the balance within the existing tenure.");
            balance -= principalPart;
            rows.add(new Part(firstNumber + index, RecurringDates.monthDay(YearMonth.from(first).plusMonths(index), day),
                    paid, principalPart, interest, balance));
        }
        return List.copyOf(rows);
    }

    private static long round(BigDecimal value) { return value.setScale(0, RoundingMode.HALF_UP).longValueExact(); }
}
