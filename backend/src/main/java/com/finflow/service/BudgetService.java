package com.finflow.service;

import com.finflow.dto.BudgetDtos.*;
import com.finflow.dto.TransactionDtos.CategoryOption;
import com.finflow.exception.AuthException;
import com.finflow.repository.AuthStore;
import com.finflow.repository.BudgetStore;
import com.finflow.repository.CategoryRepository;
import com.finflow.repository.NotificationStore;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class BudgetService {
    private final BudgetStore budgets;
    private final NotificationStore notifications;
    private final CategoryRepository categories;
    private final AuthStore accounts;
    private final com.finflow.repository.PaymentStore payments;
    private final ZoneId zone;

    public BudgetService(BudgetStore budgets, NotificationStore notifications,
            CategoryRepository categories, AuthStore accounts,com.finflow.repository.PaymentStore payments, @Value("${finflow.finance-zone}") String zone) {
        this.budgets = budgets;
        this.notifications = notifications;
        this.categories = categories;
        this.accounts = accounts;
        this.payments=payments;
        this.zone = ZoneId.of(zone);
    }

    public List<Entry> list(long owner, YearMonth month) {
        YearMonth selected = month == null ? YearMonth.now(zone) : month;
        validateMonth(selected);
        return budgets.list(owner, selected.atDay(1)).stream().map(row->from(owner,row)).toList();
    }

    @Transactional
    public Entry save(long owner, Input input) {
        validateMonth(input.month());
        accounts.lockAccount(owner);
        if (!categories.existsById(input.category())) {
            throw new AuthException(HttpStatus.BAD_REQUEST, "Choose a valid budget category.");
        }
        LocalDate month = input.month().atDay(1);
        budgets.save(owner, month, input.category(), input.amount());
        var row = budgets.category(owner, month, input.category()).orElseThrow();
        alert(owner, row);
        return from(owner,row);
    }

    @Transactional
    public void delete(long owner, long id) {
        accounts.lockAccount(owner);
        if (!budgets.delete(owner, id)) {
            throw new AuthException(HttpStatus.NOT_FOUND, "Budget not found.");
        }
    }

    @Transactional
    public void checkSpending(long owner, LocalDate date, String category) {
        budgets.category(owner, date.withDayOfMonth(1), category).ifPresent(row -> alert(owner, row));
    }

    private void alert(long owner, BudgetStore.Row row) {
        if (row.spent().compareTo(row.amount().multiply(new BigDecimal("0.80"))) >= 0) {
            publish(owner, row, 80);
        }
        if (row.spent().compareTo(row.amount()) >= 0) {
            publish(owner, row, 100);
        }
    }

    private void publish(long owner, BudgetStore.Row row, int threshold) {
        String key = row.month() + ":" + row.category() + ":" + threshold;
        notifications.publish(owner, "BUDGET_THRESHOLD", key, row.categoryName() + " budget",
                "Spending reached " + threshold + "% of your " + YearMonth.from(row.month()) + " budget.");
    }

    private Entry from(long owner,BudgetStore.Row row) {
        BigDecimal utilization = row.spent().movePointRight(2).divide(row.amount(), 2, RoundingMode.HALF_UP);
        return new Entry(row.id(), YearMonth.from(row.month()), new CategoryOption(row.category(), row.categoryName()),
                row.amount(), row.spent(), row.amount().subtract(row.spent()), utilization, row.previousSpent(),
                BigDecimal.valueOf(payments.committed(owner,row.category(),row.month(),YearMonth.from(row.month()).atEndOfMonth()),2));
    }

    private static void validateMonth(YearMonth month) {
        if (month.getYear() < 1000 || month.getYear() > 9998) {
            throw new AuthException(HttpStatus.BAD_REQUEST, "Choose a valid budget month.");
        }
    }
}
