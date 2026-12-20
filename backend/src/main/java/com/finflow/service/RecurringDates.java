package com.finflow.service;

import com.finflow.dto.PaymentDtos.Frequency;
import java.time.LocalDate;
import java.time.YearMonth;

public final class RecurringDates {
    private RecurringDates() {}

    public static LocalDate monthDay(YearMonth month, int day) {
        return month.atDay(Math.min(day, month.lengthOfMonth()));
    }

    public static LocalDate first(LocalDate start, Frequency frequency, int day) {
        if (frequency == Frequency.DAILY || frequency == Frequency.WEEKLY) return start;
        LocalDate candidate = monthDay(YearMonth.from(start), day);
        return candidate.isBefore(start) ? next(candidate, frequency, day) : candidate;
    }

    public static LocalDate next(LocalDate date, Frequency frequency, int day) {
        return switch (frequency) {
            case DAILY -> date.plusDays(1);
            case WEEKLY -> date.plusWeeks(1);
            case MONTHLY -> monthDay(YearMonth.from(date).plusMonths(1), day);
            case QUARTERLY -> monthDay(YearMonth.from(date).plusMonths(3), day);
            case YEARLY -> monthDay(YearMonth.from(date).plusYears(1), day);
        };
    }

    public static LocalDate onOrAfter(LocalDate start, Frequency frequency, int day, LocalDate floor) {
        LocalDate date = first(start, frequency, day);
        while (date.isBefore(floor)) date = next(date, frequency, day);
        return date;
    }
}
