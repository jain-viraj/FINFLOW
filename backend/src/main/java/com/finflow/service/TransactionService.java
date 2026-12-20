package com.finflow.service;

import com.finflow.dto.TransactionDtos.*;
import com.finflow.entity.Category;
import com.finflow.entity.FinancialTransaction;
import com.finflow.enums.TransactionType;
import com.finflow.exception.AuthException;
import com.finflow.repository.AuthStore;
import com.finflow.repository.CategoryRepository;
import com.finflow.repository.CategoryRuleStore;
import com.finflow.repository.TransactionRepository;
import com.finflow.repository.UserRepository;
import com.finflow.repository.PaymentStore;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class TransactionService {
    private final TransactionRepository transactions;
    private final CategoryRepository categories;
    private final UserRepository users;
    private final AuthStore accounts;
    private final BudgetService budgets;
    private final CategoryRuleStore rules;
    private final PaymentStore payments;

    public TransactionService(TransactionRepository transactions, CategoryRepository categories, UserRepository users,
            AuthStore accounts, BudgetService budgets, CategoryRuleStore rules, PaymentStore payments) {
        this.transactions = transactions;
        this.categories = categories;
        this.users = users;
        this.accounts = accounts;
        this.budgets = budgets;
        this.rules = rules;
        this.payments = payments;
    }

    public List<CategoryOption> categories() {
        return categories.findAllByOrderByNameAsc().stream().map(CategoryOption::from).toList();
    }

    public Results search(long owner, Search filter) {
        if (filter.from() != null && filter.to() != null && filter.from().isAfter(filter.to())) {
            throw new AuthException(HttpStatus.BAD_REQUEST, "The start date must come before the end date.");
        }
        String sort = switch (filter.sort() == null ? "date" : filter.sort()) {
            case "amount" -> "amount";
            case "description" -> "description";
            default -> "transactionDate";
        };
        Sort.Direction direction = "asc".equals(filter.direction()) ? Sort.Direction.ASC : Sort.Direction.DESC;
        var page = PageRequest.of(filter.page() == null ? 0 : filter.page(),
                filter.size() == null ? 20 : filter.size(), Sort.by(direction, sort, "id"));

        return Results.from(transactions.findAll((root, query, sql) -> {
            var predicates = new ArrayList<Predicate>();
            predicates.add(sql.equal(root.get("owner").get("id"), owner));
            if (filter.from() != null) predicates.add(sql.greaterThanOrEqualTo(root.get("transactionDate"), filter.from()));
            if (filter.to() != null) predicates.add(sql.lessThanOrEqualTo(root.get("transactionDate"), filter.to()));
            if (filter.category() != null) predicates.add(sql.equal(root.get("category").get("code"), filter.category()));
            if (filter.type() != null) {
                predicates.add(sql.equal(root.get("type"), filter.type()));
                if (filter.classification() == null) predicates.add(sql.equal(root.get("classification"), "NORMAL"));
            }
            if (filter.classification() != null) predicates.add(sql.equal(root.get("classification"), filter.classification()));
            if (filter.query() != null && !filter.query().isBlank()) {
                String term = "%" + filter.query().strip().toLowerCase(Locale.ROOT)
                        .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
                predicates.add(sql.or(sql.like(sql.lower(root.get("description")), term, '!'),
                        sql.like(sql.lower(root.get("notes")), term, '!')));
            }
            return sql.and(predicates.toArray(Predicate[]::new));
        }, page).map(Entry::from));
    }

    public Entry get(long owner, long id) {
        return Entry.from(owned(owner, id));
    }

    @Transactional
    public Entry create(long owner, Input input) {
        accounts.lockAccount(owner);
        var row = new FinancialTransaction(users.getReferenceById(owner), category(input.category()), input);
        manualCategory(row, category(input.category()));
        transactions.saveAndFlush(row);
        checkBudget(owner, row);
        return Entry.from(row);
    }

    @Transactional
    public Entry createImported(long owner, Input input, CategorizationService.Decision decision) {
        accounts.lockAccount(owner);
        Category category = category(decision.category());
        var row = new FinancialTransaction(users.getReferenceById(owner), category, input);
        row.categorize(category, decision.classification(), decision.source(), decision.confidence(),
                decision.matchedRule(), decision.cleanedMerchant(), decision.needsReview());
        transactions.saveAndFlush(row);
        checkBudget(owner, row);
        return Entry.from(row);
    }

    @Transactional
    public Entry update(long owner, long id, Input input) {
        accounts.lockAccount(owner);
        if(payments.linked(owner,id)) throw new AuthException(HttpStatus.CONFLICT,"Manage this transaction through Bills & EMIs.");
        var row = owned(owner, id);
        boolean categoryChanged = !row.getCategory().getCode().equals(input.category());
        boolean typeChanged = row.getType() != input.type();
        boolean descriptionChanged = !row.getDescription().equals(input.description().strip());
        Category selected = category(input.category());
        row.update(selected, input);
        if (categoryChanged || typeChanged || descriptionChanged
                || (row.isNeedsReview() && !"OTHER".equals(selected.getCode()))) {
            String previousMerchant = descriptionChanged ? null : row.getNormalizedMerchant();
            manualCategory(row, selected, previousMerchant);
        }
        transactions.flush();
        checkBudget(owner, row);
        return Entry.from(row);
    }

    @Transactional
    public Entry reconcilePayment(long owner,long id,Input input) {
        accounts.lockAccount(owner);
        var row=owned(owner,id);
        row.reconcile(category(input.category()),input);
        manualCategory(row,category(input.category()));
        transactions.flush(); checkBudget(owner,row);
        return Entry.from(row);
    }

    @Transactional
    public int learnCategory(long owner, long id, boolean applyToExisting) {
        accounts.lockAccount(owner);
        var row = owned(owner, id);
        var merchant = MerchantNormalizer.normalize(row.getDescription(), row.getType() == TransactionType.INCOME);
        String normalized = CategorizationService.decide(merchant, row.getType(), rules.rules(owner)).cleanedMerchant();
        if (merchant.maskedPerson() || normalized.isBlank() || "OTHER".equals(row.getCategory().getCode())
                || "TRANSFER".equals(row.getClassification()))
            throw new AuthException(HttpStatus.BAD_REQUEST, "Choose a specific category and an identifiable merchant first.");
        String direction = row.getType() == TransactionType.EXPENSE ? "DEBIT" : "CREDIT";
        long rule = rules.upsert(owner, normalized, row.getCategory().getCode(), direction, "USER", java.math.BigDecimal.ONE);
        row.categorize(row.getCategory(), row.getClassification(), "USER_RULE", java.math.BigDecimal.ONE, rule, normalized, false);
        int updated = 0;
        var affected = new ArrayList<FinancialTransaction>();
        if (applyToExisting) {
            var available = rules.rules(owner);
            for (var candidate : transactions.miscellaneous(owner, row.getType())) {
                var other = MerchantNormalizer.normalize(candidate.getDescription(), candidate.getType() == TransactionType.INCOME);
                String otherMerchant = CategorizationService.decide(other, candidate.getType(), available).cleanedMerchant();
                if (candidate.getId().equals(row.getId()) || other.maskedPerson()
                        || !normalized.equals(otherMerchant) || "TRANSFER".equals(candidate.getClassification())) continue;
                candidate.categorize(row.getCategory(), candidate.getClassification(), "USER_RULE", java.math.BigDecimal.ONE, rule, normalized, false);
                updated++;
                affected.add(candidate);
            }
        }
        transactions.flush();
        affected.forEach(candidate -> checkBudget(owner, candidate));
        return updated;
    }

    @Transactional
    public int recategorizeMiscellaneous(long owner) {
        accounts.lockAccount(owner);
        var available = rules.rules(owner);
        var updated = new ArrayList<FinancialTransaction>();
        for (TransactionType type : TransactionType.values()) {
            for (var row : transactions.miscellaneous(owner, type)) {
                if ("TRANSFER".equals(row.getClassification()) || payments.linked(owner,row.getId())) continue;
                var decision = CategorizationService.decide(MerchantNormalizer.normalize(row.getDescription(),
                        type == TransactionType.INCOME), type, available);
                if ("OTHER".equals(decision.category()) || decision.needsReview()) continue;
                row.categorize(category(decision.category()), decision.classification(), decision.source(),
                        decision.confidence(), decision.matchedRule(), decision.cleanedMerchant(), false);
                updated.add(row);
            }
        }
        transactions.flush();
        updated.forEach(row -> checkBudget(owner, row));
        return updated.size();
    }

    private void manualCategory(FinancialTransaction row, Category category) {
        manualCategory(row, category, null);
    }

    private void manualCategory(FinancialTransaction row, Category category, String previousMerchant) {
        String classification = "TRANSFER".equals(category.getCode()) ? "TRANSFER"
                : "REFUND".equals(category.getCode()) && row.getType() == TransactionType.INCOME ? "REFUND"
                : "TRANSFER".equals(row.getClassification()) ? "NORMAL" : row.getClassification();
        row.categorize(category, classification, "MANUAL", java.math.BigDecimal.ONE, null,
                previousMerchant == null ? MerchantNormalizer.normalize(row.getDescription(), row.getType() == TransactionType.INCOME).cleanedMerchant() : previousMerchant, false);
    }

    @Transactional
    public void delete(long owner, long id) {
        accounts.lockAccount(owner);
        if(payments.linked(owner,id)) throw new AuthException(HttpStatus.CONFLICT,"This transaction is linked to a tracked payment or loan.");
        transactions.delete(owned(owner, id));
    }

    private void checkBudget(long owner, FinancialTransaction row) {
        if (row.getType() == TransactionType.EXPENSE && !"TRANSFER".equals(row.getClassification())) {
            budgets.checkSpending(owner, row.getTransactionDate(), row.getCategory().getCode());
        }
    }

    private FinancialTransaction owned(long owner, long id) {
        return transactions.findByIdAndOwnerId(id, owner)
                .orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "Transaction not found."));
    }

    private Category category(String code) {
        return categories.findById(code)
                .orElseThrow(() -> new AuthException(HttpStatus.BAD_REQUEST, "Choose a valid transaction category."));
    }
}
