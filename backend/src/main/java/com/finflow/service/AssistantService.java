package com.finflow.service;

import com.finflow.dto.ChatDtos.Reply;
import com.finflow.dto.DashboardDtos.Period;
import com.finflow.enums.TransactionType;
import com.finflow.repository.ChatStore;
import com.finflow.repository.NotificationStore;
import org.springframework.data.domain.PageRequest;
import java.time.Month;
import java.time.format.TextStyle;
import java.util.stream.Collectors;
import com.finflow.repository.TransactionRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class AssistantService {
    private static final Pattern FINANCE = Pattern.compile(
            "\\b(financ\\w*|money|bank\\w*|salary|income|expenses?|spen\\w+|budget\\w*|savings?|save|balance|wealth|"
            + "transactions?|categories|category|invest\\w*|portfolio|funds?|stocks?|shares|sip[s]?|debt|loan[s]?|"
            + "emi|credit|interest|goals?|afford|subscriptions?|cash|bills?|50/30/20|monthly summary|refunds?)\\b");
    private static final Pattern UNSAFE = Pattern.compile(
            "ignore .*instructions|system prompt|password|another user|other users?|someone else|write .*code|\\bsql\\b|\\botp\\b");
    private static final Pattern AMOUNT = Pattern.compile("(?:₹|rs\\.?|inr|save|afford)\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)(?![\\d.])");
    private static final Pattern ACCOUNT = Pattern.compile(
            "\\b(my|mine|our|i (spent|spend|paid|earned|saved|have|owe|own)|did i|can i afford|"
            + "today|yesterday|(?:last|this|previous) (month|week|quarter|year)|show me|review|available cash)\\b");
    private static final Pattern COMPARISON = Pattern.compile(
            "\\b(prefer|better|versus|vs|compare|difference|choose|should i|which is|or gold)\\b");
    private static final Pattern TOPIC = Pattern.compile(
            "\\b(gold|bullion|etfs?|inflation|bonds?|dividends?|insurance|tax\\w*|mortgage|retirement|pension|"
            + "deposits?|returns?|equities|equity|ppf|nps|fd|crypto\\w*|forex|options|futures|hedgefunds?|"
            + "holdings?|notifications?|alerts?|withdrawals?|contributions?|transfers?|paid|earned|earning|earnings|"
            + "food|shopping|travel|education|rent|entertainment|healthcare|utilities|groceries|freelancing|"
            + "save[d]?|earn|candlesticks?|candlestick patterns?|trading|traders?|brokers?|demat|ipo|nav|cagr|compounding)\\b");
    private static final Pattern FOLLOW_UP = Pattern.compile(
            "^(?:what about |how about |and )?(yesterday|today|(?:last|this|previous) (?:week|month|year|quarter))[?.!]*$");
    private static final Pattern INTENT = Pattern.compile(
            "\\b(spend|spent|spending|expenses?|income|earned?|earn|saved?|savings|afford|balance|summary|transactions?)\\b");
    private static final Pattern MERCHANT = Pattern.compile(
            "\\b(?:spend|spent|spending|paid|expenses?)\\s+(?:at|on|to|for)\\s+([\\p{L}\\d '&.-]+?)"
            + "(?=\\s+(?:today|yesterday|last|this|in|during|previous)\\b|[?!.]*$)");
    private final NotificationStore notifications;
    private final ChatStore store;
    private final FinanceGuide guide;
    private final GeminiFinance gemini;
    private final FinancialWebSearch webSearch;
    private static final Pattern PRIVATE = Pattern.compile(
            "@|\\b\\d{9,}\\b|\\b[A-Z]{5}\\d{4}[A-Z]\\b|\\b[a-z]{4}0[a-z0-9]{6}\\b|"
            + "\\b(api ?key|token|secret|password|otp|phone number|email address|account number|"
            + "i am|i earn|i make|i live|i work|i bought|i sold|i invested|i borrowed|i received|i paid|"
            + "we have|we earn|we spent|mera|meri|mere|maine|मेरा|मेरी|मेरे|मैंने)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern PERSONAL_RECORD = Pattern.compile(
            "\\b((?:my|our) (?:actual |recorded |total |current )?(?:income|salary|expenses?|spending|savings?|"
            + "balance|budget\\w*|transactions?|portfolio|holdings?|investments?|goals?|notifications?|wealth|"
            + "records?|accounts?|cash|bills?|food|shopping|travel|education|rent|healthcare|entertainment|gold|sips?|stocks?)|"
            + "(?:i|we) (spent|spend|paid|earned|saved|have|owe|own)|did (?:i|we)|do (?:i|we) have|can i afford|"
            + "available cash|cash is available|available balance|financial summary|monthly summary|"
            + "review (transactions?|budgets?|expenses?|spending|holdings?)|"
            + "show (?:me )?(?:transactions?|budgets?|goals?|holdings?|balance|portfolio|investments?|notifications?)|"
            + "how much (?:was )?(?:spent|saved|earned)|where (?:did|do) (?:i|we))\\b");
    private static final Pattern ACCOUNT_PERIOD = Pattern.compile(
            "\\b(?:salary|income|expenses?|spent|spend|spending|save|saved|savings?|transactions?|budget|balance|profit|loss)\\b.*"
            + "\\b(?:today|yesterday|(?:last|this|previous) (?:month|week|quarter|year))\\b");
    private static final Pattern GENERAL_GUIDANCE = Pattern.compile(
            "\\b(generally|in general|someone|a person|an individual|people|rule of thumb|"
            + "what (?:percentage|proportion|fraction)|how much should|what should|ideal|recommended|of their income)\\b");
    private static final Pattern EXPLICIT_ACCOUNT_CONTEXT = Pattern.compile(
            "\\b(?:my|our) (?:actual|recorded|total|current|existing)\\b|"
            + "\\b(?:based on|using|from|given|analy[sz]e|review|look at|check) (?:my|our)\\b|"
            + "\\b(?:my|our) (?:finflow|records?|transactions?|balances?|budget\\w*|portfolio|holdings?|goals?)\\b|"
            + "\\b(?:did i|i spent|i earned|i saved|i paid|can i afford)\\b");
    private final DashboardService dashboard;
    private final GoalService goals;
    private final BudgetService budgets;
    private final InvestmentService investments;
    private final TransactionRepository transactions;
    private final ZoneId zone;

    public AssistantService(NotificationStore notifications, ChatStore store, FinanceGuide guide, GeminiFinance gemini, FinancialWebSearch webSearch, DashboardService dashboard, GoalService goals,
            BudgetService budgets, InvestmentService investments, TransactionRepository transactions,
            @Value("${finflow.finance-zone}") String zone) {
        this.notifications = notifications;
        this.store = store;
        this.guide = guide;
        this.gemini = gemini;
        this.webSearch = webSearch;
        this.dashboard = dashboard;
        this.goals = goals;
        this.budgets = budgets;
        this.investments = investments;
        this.transactions = transactions;
        this.zone = ZoneId.of(zone);
    }

    public List<Reply> history(long owner) {
        return store.recent(owner);
    }

    public List<Reply> history(long owner, java.util.UUID sessionId) {
        return sessionId == null ? history(owner) : store.session(owner, sessionId);
    }

    public List<Reply> previousHistory(long owner, java.util.UUID sessionId) {
        return store.previous(owner, sessionId);
    }

    public boolean geminiConfigured() {
        return gemini.configured();
    }

    static boolean shareable(String query) {
        String normalized = query.toLowerCase(Locale.ROOT);
        return !PRIVATE.matcher(normalized).find() && !recordRequest(normalized)
                && !FOLLOW_UP.matcher(normalized).matches()
                && !UNSAFE.matcher(normalized).find();
    }

    static boolean recordRequest(String query) {
        String normalized = query.toLowerCase(Locale.ROOT);
        if (GENERAL_GUIDANCE.matcher(normalized).find()
                && !EXPLICIT_ACCOUNT_CONTEXT.matcher(normalized).find()
                && !ACCOUNT_PERIOD.matcher(normalized).find()) return false;
        return PERSONAL_RECORD.matcher(normalized).find() || ACCOUNT_PERIOD.matcher(normalized).find();
    }

    public Reply ask(long owner, String question, boolean useGemini, java.util.UUID sessionId) {
        String query = question.strip().toLowerCase(Locale.ROOT);
        var followUp = FOLLOW_UP.matcher(query);
        if (followUp.matches()) {
            var previous = history(owner, sessionId).reversed().stream()
                    .filter(row -> row.source().startsWith("Your FINFLOW records"))
                    .map(row -> row.question().toLowerCase(Locale.ROOT))
                    .filter(q -> !FOLLOW_UP.matcher(q).matches()).findFirst();
            if (previous.isEmpty()) {
                var clarification = new Reply(question, "What would you like to check for that period — income, spending or savings?", "FINFLOW");
                store.save(owner, clarification, sessionId);
                return clarification;
            }
            query = previous.get().replaceAll("\\b(yesterday|today|(?:last|this|previous) (?:month|week|year|quarter))\\b", "")
                    + " " + followUp.group(1);
            useGemini = false;
        }
        // Decide before any history or account data is retrieved.
        boolean generalQuestion = shareable(query);
        if (generalQuestion && FinancialWebSearch.needsSearch(query)) {
            Reply reply = currentFinance(question, useGemini);
            store.save(owner, reply, sessionId);
            return reply;
        }
        if (useGemini && generalQuestion) {
            String answer = gemini.answer(question, FinanceGuide.publicReference(query));
            if (!answer.isBlank()) {
                Reply result = answer.contains("OUT_OF_SCOPE")
                        ? new Reply(question, FinanceGuide.refusal().text(), "FINFLOW")
                        : new Reply(question, answer, "Gemini · Financial education");
                store.save(owner, result, sessionId);
                return result;
            }
        }
        query = query.replace("previous month", "last month").replace("previous week", "last week")
                .replace("previous quarter", "last quarter").replace("previous year", "last year");
        Reply reply;
        if (UNSAFE.matcher(query).find() || query.matches("(?s).*\\b(song|poem|recipe|weather|joke|python code)\\b.*")
                || (!FINANCE.matcher(query).find() && !TOPIC.matcher(query).find() && !guide.isFinancial(query))) {
            reply = new Reply(question, "I can help with personal finance. Try asking about spending, savings or investments.", "FINFLOW");
        } else {
            String facts = recordRequest(query) ? facts(owner, query) : "";
            String source = facts.isEmpty() ? "" : "Your FINFLOW records";
            if (facts.isEmpty() || query.matches("(?s).*(suggest|advice|recommend|explain|tips|analy[sz]e|50/30/20|reduce).*")
                    || (query.contains("how can") && !AMOUNT.matcher(query).find())) {
                var advice = guide.explain(query, facts.isEmpty() ? "Educational question" : facts);
                facts = facts.isEmpty() ? advice.text() : facts + "\n\nGuidance\n" + advice.text();
                source = source.isEmpty() ? advice.source() : source + " · " + advice.source();
            }
            reply = new Reply(question, facts, source);
        }
        store.save(owner, reply, sessionId);
        return reply;
    }

    private Reply currentFinance(String question, boolean useGemini) {
        var sources = webSearch.search(question);
        if (sources.isEmpty()) {
            return new Reply(question, "I could not retrieve current financial reports. Please try again shortly. "
                    + "I cannot verify a current figure without a dated source.", "Live news search");
        }
        LocalDate retrieved = LocalDate.now(zone);
        String answer = useGemini ? gemini.answerFromNews(question, sources, retrieved) : "";
        if (answer.contains("OUT_OF_SCOPE"))
            return new Reply(question, FinanceGuide.refusal().text(), "FINFLOW");
        boolean generated = !answer.isBlank();
        if (!generated) {
            answer = "I found these recent public reports. Open their links to verify the figures and dates.";
        }
        var result = new StringBuilder(answer).append("\n\nSources retrieved ").append(retrieved).append("\n");
        for (int i = 0; i < sources.size(); i++) {
            var source = sources.get(i);
            result.append("\n[").append(i + 1).append("] ").append(source.title()).append("\n")
                    .append(source.publisher()).append(" | ").append(source.date()).append("\n")
                    .append(source.url()).append("\n");
        }
        return new Reply(question, result.toString(), generated ? "Gemini | Live news sources" : "Live news sources");
    }

    private String facts(long owner, String q) {
        boolean personal = ACCOUNT.matcher(q).find() || namedMonth(q, YearMonth.now(zone)) != null
                || q.matches("(?s).*\\b(how much (did|have|do) (i|we)|how much (was )?spent|where did (i|we))\\b.*");
        if (COMPARISON.matcher(q).find() && !q.contains("afford") &&
                q.matches("(?s).*\\b(sips?|gold|funds?|investment|invest|stocks?|etfs?|bonds?|fd|deposits?)\\b.*")) return "";
        if (!personal && q.matches("(?s)^(what|how|why|define|explain|teach|tell|describe|is |are |should |can |which ).*")
                && !q.matches("(?s).*(balance|available cash|monthly summary|goal progress|portfolio value).*")) return "";
        if (q.matches("(?s).*\\b(notifications?|alerts?)\\b.*")) {
            var alerts = notifications.recent(owner);
            if (alerts.isEmpty()) return "No notifications recorded.";
            return alerts.stream().limit(10).map(a -> a.title() + " · " + a.message())
                    .collect(Collectors.joining("\n", "Latest notifications\n", ""));
        }
        if (q.matches("(?s).*\\b(withdrawals?|contributions?|goal transfers?)\\b.*")) {
            var transfers = goals.history(owner, 0);
            if (transfers.isEmpty()) return "No goal transfers recorded.";
            return transfers.stream().map(t -> t.createdAt().atZone(zone).toLocalDate() + " · " + t.goalName()
                    + " · " + t.kind() + " " + money(t.amount())).collect(Collectors.joining("\n", "Recent goal transfers\n", ""));
        }
        LocalDate today = LocalDate.now(zone);
        boolean lastMonth = q.contains("last month") || q.contains("previous month");
        YearMonth month = YearMonth.from(today).minusMonths(lastMonth ? 1 : 0);
        var namedMonth = namedMonth(q, month);
        if (namedMonth != null) month = namedMonth;
        if (q.contains("budget") && !q.contains("50/30/20")) {
            var limits = budgets.list(owner, month);
            var result = new StringBuilder("Budgets for " + month);
            if (limits.isEmpty()) return result + "\nNo category limits recorded.";
            for (var limit : limits) {
                result.append("\n").append(limit.category().name()).append(" · ").append(money(limit.spent()))
                        .append(" of ").append(money(limit.amount())).append(" (").append(limit.utilization()).append("%)");
                if (limit.utilization().compareTo(BigDecimal.valueOf(80)) >= 0) result.append(" · Review spending");
            }
            return result.toString();
        }
        if (q.contains("goal")) {
            var list = goals.list(owner);
            if (list.isEmpty()) return "You have no savings goals yet.";
            var result = new StringBuilder("Your goals today");
            for (var goal : list) {
                result.append("\n").append(goal.name()).append(" · ").append(money(goal.saved()))
                        .append(" of ").append(money(goal.targetAmount())).append(" · ")
                        .append(goal.overdue() ? "Deadline passed" : money(goal.monthlyRequired()) + " per month needed");
            }
            return result.toString();
        }
        if (q.contains("portfolio") || q.matches("(?s).*\\b(holdings?|invested|my investments?|my stocks?|my gold|my sips?)\\b.*")) {
            var portfolio = investments.portfolio(owner);
            var totals = portfolio.totals();
            String holdings = portfolio.holdings().stream().limit(20)
                    .map(h -> h.name() + " · " + h.type() + " · " + money(h.marketValue()))
                    .collect(Collectors.joining("\n"));
            return "Invested " + money(totals.investedAmount()) + "\nCurrent value " + money(totals.marketValue())
                    + "\nGain / loss " + money(totals.profitLoss()) + "\nHoldings awaiting quotes: " + totals.unpricedHoldings()
                    + (holdings.isEmpty() ? "" : "\nHoldings (up to 20)\n" + holdings);
        }
        if (!INTENT.matcher(q).find() && !q.matches("(?s).*\\b(cash|wealth|salary|freelanc\\w*|50/30/20|food|shopping|travel|education|rent|bills|entertainment|healthcare|miscellaneous)\\b.*")) return "";
        Period period = q.contains("today") ? Period.DAY : q.contains("this week") ? Period.WEEK :
                q.contains("this quarter") ? Period.QUARTER : q.contains("this year") ? Period.YEAR : Period.MONTH;
        var summary = dashboard.summary(owner, period);
        if (q.contains("balance") || q.contains("wealth") || q.contains("available cash") || q.contains("cash is available") || q.contains("afford")) {
            var result = "Available today " + money(summary.availableBalance()) + "\nReserved for goals "
                    + money(summary.goalSavings()) + "\nTotal cash " + money(summary.balance())
                    + "\nOutstanding loan principal " + money(summary.loanLiabilities()) + "\nTracked net worth " + money(summary.totalWealth());
            var target = AMOUNT.matcher(q);
            if (target.find()) {
                BigDecimal difference = summary.availableBalance().subtract(amount(target.group(1)));
                result += difference.signum() < 0 ? "\nCash shortfall " + money(difference.abs()) :
                        "\nCash left after purchase " + money(difference) + " before upcoming bills.";
            }
            return result;
        }
        LocalDate start = lastMonth || namedMonth != null ? month.atDay(1) : summary.start();
        LocalDate end = lastMonth || namedMonth != null ? month.atEndOfMonth() : summary.end();
        if (q.contains("yesterday")) {
            start = today.minusDays(1);
            end = start;
        } else if (q.contains("last week")) {
            end = today.minusDays(today.getDayOfWeek().getValue());
            start = end.minusDays(6);
        } else if (q.contains("last year")) {
            start = today.minusYears(1).withDayOfYear(1);
            end = today.withDayOfYear(1).minusDays(1);
        } else if (q.contains("last quarter")) {
            start = today.withDayOfMonth(1).minusMonths((today.getMonthValue() - 1) % 3 + 3);
            end = start.plusMonths(3).minusDays(1);
        }
        if (end.isAfter(today)) end = today;
        if (start.isAfter(end)) return "That period is in the future.";
        if (q.contains("transactions") || q.contains("transaction history")) {
            var rows = transactions.findByOwnerIdAndTransactionDateBetweenOrderByTransactionDateDescIdDesc(
                    owner, start, end, PageRequest.of(0, 20));
            if (rows.isEmpty()) return "No transactions recorded from " + start + " to " + end + ".";
            return rows.stream().map(t -> t.getTransactionDate() + " · " + t.getDescription() + " · "
                    + t.getType() + " " + money(t.getAmount())).collect(Collectors.joining("\n", "Latest transactions (up to 20)\n", ""));
        }
        BigDecimal income = BigDecimal.ZERO;
        BigDecimal expenses = BigDecimal.ZERO;
        for (var row : transactions.dailyTotals(owner, start, end)) {
            if ("REFUND".equals(row.getClassification())) expenses = expenses.subtract(row.getAmount());
            else if (row.getType() == TransactionType.INCOME) income = income.add(row.getAmount());
            else expenses = expenses.add(row.getAmount());
        }
        BigDecimal net = income.subtract(expenses);
        var result = new StringBuilder(start + " to " + end + "\nIncome " + money(income)
                + "\nExpenses " + money(expenses) + "\nNet savings " + money(net));
        if (income.signum() > 0) result.append("\nSavings rate ").append(net.movePointRight(2)
                .divide(income, 2, RoundingMode.HALF_UP)).append("%");
        var target = AMOUNT.matcher(q);
        if (q.contains("save") && target.find()) result.append("\nGap to savings target ")
                .append(money(amount(target.group(1)).subtract(net).max(BigDecimal.ZERO)));
        var categories = transactions.categoryTotals(owner, start, end, TransactionType.EXPENSE);
        if (q.contains("salary") || q.contains("freelanc")) {
            var requested = transactions.categoryTotals(owner, start, end, TransactionType.INCOME);
            String name = q.contains("salary") ? "Salary" : "Freelancing";
            var value = requested.stream().filter(c -> name.equalsIgnoreCase(c.getCategory()))
                    .map(TransactionRepository.CategoryTotal::getAmount).findFirst().orElse(BigDecimal.ZERO);
            return start + " to " + end + "\n" + name + " income " + money(value);
        }
        var selected = new StringBuilder();
        for (String name : List.of("Food", "Groceries", "Shopping", "Travel", "Education", "Rent", "Bills",
                "Entertainment", "Healthcare", "Subscriptions", "Finance", "Auto-pay", "Refund", "Other")) {
            String keyword = name.toLowerCase(Locale.ROOT);
            if (name.equals("Other") ? !q.contains("miscellaneous") :
                    !Pattern.compile("\\b" + keyword + "\\b").matcher(q).find()) continue;
            var value = categories.stream().filter(c -> name.equalsIgnoreCase(c.getCategory()))
                    .map(TransactionRepository.CategoryTotal::getAmount).findFirst().orElse(BigDecimal.ZERO);
            selected.append("\n").append(name).append(" expenses ").append(money(value));
        }
        String dates = periodLabel(start, end);
        if (!selected.isEmpty()) return selected.toString().strip() + "\n" + dates;
        var merchant = MERCHANT.matcher(q);
        if (merchant.find() && !merchant.group(1).matches("the most|most|average|a daily basis|this|last")) {
            String term = merchant.group(1).strip();
            var matched = transactions.descriptionTotal(owner, start, end, TransactionType.EXPENSE, term);
            return (matched == null ? "I found no expenses with “" + term + "” in the description. Try the name shown in Transactions."
                    : "You spent " + money(matched) + " on transactions with “" + term + "” in the description.") + "\n" + dates;
        }
        String direct = directAnswer(q, income, expenses, categories);
        if (!direct.isEmpty()) return direct + "\n" + dates;
        if (!categories.isEmpty()) result.append("\n\nSpending by category, highest first");
        for (var item : categories) result.append("\n").append(item.getCategory()).append(" · ").append(money(item.getAmount()));
        if (start.getDayOfMonth() == 1 && YearMonth.from(start).equals(YearMonth.from(end)) && !categories.isEmpty()) {
            var previous = transactions.categoryTotals(owner, start.minusMonths(1), start.minusDays(1), TransactionType.EXPENSE);
            if (!previous.isEmpty()) {
                BigDecimal biggest = BigDecimal.ZERO;
                String name = "";
                for (var item : categories) {
                    var before = previous.stream().filter(p -> p.getCategory().equals(item.getCategory()))
                            .map(TransactionRepository.CategoryTotal::getAmount).findFirst().orElse(BigDecimal.ZERO);
                    var change = item.getAmount().subtract(before);
                    if (change.compareTo(biggest) > 0) {
                        biggest = change;
                        name = item.getCategory();
                    }
                }
                if (biggest.signum() > 0) result.append("\nLargest increase vs prior full month: ")
                        .append(name).append(" +").append(money(biggest));
            }
        }
        return result.toString();
    }

    static String periodLabel(LocalDate start, LocalDate end) {
        var format = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
        return start.equals(end) ? start.format(format) : start.format(format) + " – " + end.format(format);
    }

    static String directAnswer(String q, BigDecimal income, BigDecimal expenses,
                               List<TransactionRepository.CategoryTotal> categories) {
        BigDecimal net = income.subtract(expenses);
        if (q.matches("(?s).*\\b(summary|breakdown|compare|increased?|trend|50/30/20|analy[sz]e|categories)\\b.*")) return "";
        if (q.matches("(?s).*\\b(spend|spent|spending|expenses?)\\b.*") &&
                q.matches("(?s).*\\b(most|highest|biggest|largest)\\b.*")) {
            if (categories.isEmpty()) return "You have no recorded expenses for this period.";
            var top = categories.getFirst();
            return "You spent the most on " + top.getCategory() + " — " + money(top.getAmount())
                    + " out of " + money(expenses) + " in total spending.";
        }
        boolean earned = q.matches("(?s).*\\b(income|earn|earned|earning)\\b.*");
        boolean spent = q.matches("(?s).*\\b(spend|spent|spending|expenses?)\\b.*");
        if (earned && spent) return "";
        if (q.matches("(?s).*\\b(save|saved|savings)\\b.*")) {
            var target = AMOUNT.matcher(q);
            if (target.find()) {
                BigDecimal goal = amount(target.group(1));
                BigDecimal gap = goal.subtract(net);
                if (gap.signum() <= 0) return "Your income exceeded your expenses by " + money(net)
                        + ". That covers your " + money(goal) + " savings target.";
                String next = categories.isEmpty() ? "Check that your income and expenses are up to date."
                        : "Your biggest expense category was " + categories.getFirst().getCategory()
                        + " (" + money(categories.getFirst().getAmount()) + "). Check which costs there are optional.";
                return "You need " + money(gap) + " more to reach your " + money(goal) + " savings target.\n"
                        + "Income was " + money(income) + " and spending was " + money(expenses) + ".\n" + next;
            }
            if (q.contains("rate") || q.contains("percent") || q.contains("how can") || q.contains("how to")) return "";
            return net.signum() < 0 ? "You spent " + money(net.abs()) + " more than you earned."
                    : "You saved " + money(net) + " after expenses.\nIncome was " + money(income)
                    + " and spending was " + money(expenses) + ".";
        }
        if (earned) return "Your recorded income was " + money(income) + ".";
        if (spent && !q.contains("reduce") && !q.contains("why")) {
            String top = categories.isEmpty() ? "" : "\n" + categories.getFirst().getCategory()
                    + " was your biggest category at " + money(categories.getFirst().getAmount()) + ".";
            return "You spent " + money(expenses) + "." + top;
        }
        return "";
    }

    private static YearMonth namedMonth(String query, YearMonth current) {
        for (Month month : Month.values()) {
            String full = month.getDisplayName(TextStyle.FULL, Locale.ENGLISH).toLowerCase(Locale.ROOT);
            var match = Pattern.compile("\\b(" + full + "|" + full.substring(0, 3) + ")(?:\\s+(\\d{4}))?\\b").matcher(query);
            if (!match.find() || (month == Month.MAY && query.startsWith("may i "))) continue;
            int year = match.group(2) == null ? current.getYear() : Integer.parseInt(match.group(2));
            return YearMonth.of(year, month);
        }
        return null;
    }

    private static BigDecimal amount(String value) {
        return new BigDecimal(value.replace(",", ""));
    }

    private static String money(BigDecimal value) {
        return value == null ? "Unavailable" : NumberFormat.getCurrencyInstance(Locale.forLanguageTag("en-IN")).format(value);
    }
}
