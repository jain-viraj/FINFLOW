package com.finflow.dto;

import com.finflow.enums.PaymentMethod;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class PaymentDtos {
    private PaymentDtos() {}
    public enum Frequency { DAILY, WEEKLY, MONTHLY, QUARTERLY, YEARLY }
    public enum Mode { AUTO_RECORD, REMIND_ONLY }
    public enum LoanType { HOME, CAR, PERSONAL, EDUCATION, CREDIT_CARD_EMI, OTHER }
    public enum Strategy { REDUCE_TENURE, REDUCE_EMI }
    public record RecurringInput(@NotBlank @Size(max=120) String name,
            @Positive @Max(9000000000000L) long amountPaise, @NotBlank @Size(max=30) String category,
            @NotNull PaymentMethod paymentMethod, @Size(max=100) String accountLabel,
            @NotNull Frequency frequency, @NotNull LocalDate startDate, LocalDate endDate,
            @Min(1) @Max(31) int dayOfMonth, @NotNull Mode recordMode,
            boolean variableAmount, @Min(0) @Max(9000000000000L) long tolerancePaise,
            @Min(0) @Max(30) int reminderDaysBefore, boolean confirmBackfill) {}
    public record Recurring(long id, String name, long amountPaise, String category, PaymentMethod paymentMethod,
            String accountLabel, Frequency frequency, LocalDate startDate, LocalDate endDate, int dayOfMonth,
            String status, Mode recordMode, boolean variableAmount, long tolerancePaise, int reminderDaysBefore,
            LocalDate nextDueDate, LocalDate lastProcessedDate, Long loanId) {}
    public record Occurrence(long id, long recurringId, String name, String category, LocalDate dueDate,
            long expectedPaise, Long actualPaise, String status, Long transactionId, String paymentSource,
            boolean variableAmount, Long loanId) {}
    public record LoanInput(@NotBlank @Size(max=120) String lender, @NotNull LoanType loanType,
            @Positive @Max(9000000000000L) long principalPaise,
            @NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer=3,fraction=4) BigDecimal annualRate,
            @Min(1) @Max(480) int tenureMonths, @NotNull LocalDate startDate,
            @Min(1) @Max(31) int emiDay, @Positive @Max(9000000000000L) Long emiPaise,
            @Min(0) @Max(9000000000000L) long processingFeePaise, @NotNull PaymentMethod paymentMethod,
            @NotNull Mode recordMode, @Min(0) @Max(30) int reminderDaysBefore, boolean confirmBackfill) {}
    public record Loan(long id, long recurringId, String lender, LoanType loanType, long principalPaise,
            BigDecimal annualRate, int tenureMonths, LocalDate startDate, int emiDay, long emiPaise,
            long processingFeePaise, String status, long outstandingPaise, long interestRemainingPaise,
            int paidInstallments, int remainingInstallments, LocalDate nextDueDate, LocalDate projectedClosingDate,
            boolean emiDiffers) {}
    public record Installment(int number, long occurrenceId, LocalDate dueDate, long emiPaise,
            long principalPaise, long interestPaise, long balancePaise, String status) {}
    public record LoanPreview(long calculatedEmiPaise, long chosenEmiPaise, long totalInterestPaise,
            boolean emiDiffers, LocalDate firstDueDate, LocalDate closingDate) {}
    public record Prepayment(@Positive @Max(9000000000000L) long amountPaise, @NotNull Strategy strategy) {}
    public record PrepaymentEntry(long id,long amountPaise,LocalDate paidDate,Strategy strategy,Long transactionId) {}
    public record MarkPaid(@Positive @Max(9000000000000L) Long actualPaise) {}
    public record Match(long occurrenceId, String name, LocalDate dueDate, long expectedPaise,
            String category, boolean confident) {}
    public record Suggestion(long transactionId, String name, long amountPaise, String category,
            LocalDate lastDate, int occurrences) {}
    public record FinancialImpact(long upcomingPaise, long monthlyEmiPaise, long outstandingPaise,
            long principalPaidPaise, long interestPaidPaise, List<Occurrence> upcoming) {}
}
