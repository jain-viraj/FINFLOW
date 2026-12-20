package com.finflow.service;

import com.finflow.dto.GoalDtos.*;
import com.finflow.exception.AuthException;
import com.finflow.repository.AuthStore;
import com.finflow.repository.GoalStore;
import com.finflow.repository.TransactionRepository;
import com.finflow.enums.TransactionType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class GoalService {
    private final GoalStore goals;
    private final AuthStore accounts;
    private final ZoneId zone;
    private final TransactionRepository transactions;

    public GoalService(GoalStore goals, AuthStore accounts, TransactionRepository transactions, @Value("${finflow.finance-zone}") String zone) {
        this.goals = goals;
        this.accounts = accounts;
        this.transactions = transactions;
        this.zone = ZoneId.of(zone);
    }

    public List<Entry> list(long owner) {
        LocalDate today = LocalDate.now(zone);
        return goals.list(owner).stream().map(row -> entry(row, today)).toList();
    }

    @Transactional
    public Entry save(long owner, Long id, Input input) {
        accounts.lockAccount(owner);
        LocalDate today = LocalDate.now(zone);
        var previous = id == null ? null : owned(owner, id);
        boolean unchangedDeadline = previous != null && previous.targetDate().equals(input.targetDate());
        if (input.targetDate().getYear() < 1000 || input.targetDate().getYear() > 9999
                || (input.targetDate().isBefore(today) && !unchangedDeadline)) {
            throw new AuthException(HttpStatus.BAD_REQUEST, "Choose a valid deadline today or later.");
        }
        BigDecimal change = input.initialSaved().subtract(previous == null ? BigDecimal.ZERO : previous.initialSaved());
        if (previous != null && previous.saved().add(change).signum() < 0) {
            throw new AuthException(HttpStatus.BAD_REQUEST, "Starting amount would leave negative goal savings.");
        }
        ensureAvailable(owner, change);
        if (id == null) {
            id = goals.create(owner, input);
        } else {
            goals.update(owner, id, input);
        }
        goals.recordTransfer(owner, id, previous == null ? "OPENING" : "ADJUSTMENT", change);
        return entry(owned(owner, id), today);
    }

    @Transactional
    public Entry contribute(long owner, long id, Contribution contribution) {
        accounts.lockAccount(owner);
        owned(owner, id);
        ensureAvailable(owner, contribution.amount());
        goals.recordTransfer(owner, id, "CONTRIBUTION", contribution.amount());
        return entry(owned(owner, id), LocalDate.now(zone));
    }

    private void ensureAvailable(long owner, BigDecimal amount) {
        if (amount.signum() <= 0) return;
        BigDecimal available = goals.reserved(owner).negate();
        for (var total : transactions.balanceTotals(owner, LocalDate.now(zone))) {
            available = total.getType() == TransactionType.INCOME
                    ? available.add(total.getAmount()) : available.subtract(total.getAmount());
        }
        if (amount.compareTo(available) > 0) {
            throw new AuthException(HttpStatus.CONFLICT, "Insufficient available balance for this transfer.");
        }
    }

    @Transactional
    public Entry withdraw(long owner, long id, Contribution withdrawal) {
        accounts.lockAccount(owner);
        if (withdrawal.amount().compareTo(owned(owner, id).saved()) > 0) {
            throw new AuthException(HttpStatus.CONFLICT, "Withdrawal exceeds the amount saved in this goal.");
        }
        goals.recordTransfer(owner, id, "WITHDRAWAL", withdrawal.amount().negate());
        return entry(owned(owner, id), LocalDate.now(zone));
    }

    public List<ContributionEntry> history(long owner, int page) {
        if (page < 0) throw new AuthException(HttpStatus.BAD_REQUEST, "Invalid page.");
        return goals.contributions(owner, null, page);
    }

    public List<ContributionEntry> contributions(long owner, long id) {
        owned(owner, id);
        return goals.contributions(owner, id, 0);
    }

    @Transactional
    public void delete(long owner, long id) {
        accounts.lockAccount(owner);
        goals.recordTransfer(owner, id, "RELEASE", owned(owner, id).saved().negate());
        if (!goals.delete(owner, id)) throw missing();
    }

    private GoalStore.Row owned(long owner, long id) {
        return goals.find(owner, id).orElseThrow(GoalService::missing);
    }

    private static Entry entry(GoalStore.Row row, LocalDate today) {
        BigDecimal remaining = row.target().subtract(row.saved()).max(BigDecimal.ZERO);
        boolean overdue = row.targetDate().isBefore(today) && remaining.signum() > 0;
        long months = java.time.temporal.ChronoUnit.MONTHS.between(
                java.time.YearMonth.from(today), java.time.YearMonth.from(row.targetDate())) + 1;
        BigDecimal monthly = overdue ? null : remaining.divide(BigDecimal.valueOf(Math.max(1, months)), 2, RoundingMode.UP);
        BigDecimal progress = row.saved().movePointRight(2).divide(row.target(), 2, RoundingMode.HALF_UP);
        return new Entry(row.id(), row.name(), row.description(), row.target(), row.initialSaved(),
                row.targetDate(), row.saved(), remaining, progress, monthly, overdue);
    }

    private static AuthException missing() {
        return new AuthException(HttpStatus.NOT_FOUND, "Savings goal not found.");
    }
}
