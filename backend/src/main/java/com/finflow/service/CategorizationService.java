package com.finflow.service;

import com.finflow.dto.TransactionDtos.Input;
import com.finflow.enums.TransactionType;
import com.finflow.repository.CategoryRuleStore;
import com.finflow.repository.CategoryRuleStore.Rule;
import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class CategorizationService {
    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final Pattern OWN_TRANSFER = Pattern.compile("\\b(?:self transfer|transfer to self|transfer from self|own account|own accounts|own a c|internal transfer)\\b");
    private static final Pattern REFUND = Pattern.compile("\\b(?:refund|reversal|cr adj|cashback)\\b");
    private static final Set<String> REFUND_MERCHANTS = Set.of("FOOD","GROCERIES","SHOPPING","TRAVEL","BILLS","SUBSCRIPTIONS","EDUCATION","HEALTHCARE","ENTERTAINMENT");
    private static final Set<String> LLM_CATEGORIES = Set.of("FOOD","GROCERIES","SHOPPING","TRAVEL","BILLS","SUBSCRIPTIONS","EDUCATION","HEALTHCARE","ENTERTAINMENT","FINANCE","RENT","AUTOPAY");
    private static final Comparator<Rule> ORDER = Comparator
            .comparingInt((Rule r) -> "USER".equals(r.source()) ? 2 : "SYSTEM".equals(r.source()) ? 1 : 0).reversed()
            .thenComparing(Comparator.comparingInt(Rule::priority).reversed())
            .thenComparing(Comparator.comparingInt((Rule r) -> specificity(r.matchType())).reversed())
            .thenComparing(Comparator.comparingInt((Rule r) -> r.pattern().length()).reversed())
            .thenComparingLong(Rule::id);
    private final CategoryRuleStore rules;
    private final GeminiFinance gemini;
    private final boolean llmEnabled;

    public CategorizationService(CategoryRuleStore rules, GeminiFinance gemini,
            @Value("${app.categorization.llm.enabled:true}") boolean llmEnabled) {
        this.rules = rules;
        this.gemini = gemini;
        this.llmEnabled = llmEnabled;
    }

    public record Decision(String category, String source, BigDecimal confidence, Long matchedRule,
                           String cleanedMerchant, String classification, boolean needsReview,
                           List<com.finflow.dto.PaymentDtos.Match> paymentMatches, boolean suggestRecurring) {
        public Decision(String category,String source,BigDecimal confidence,Long matchedRule,String cleanedMerchant,String classification,boolean needsReview) {
            this(category,source,confidence,matchedRule,cleanedMerchant,classification,needsReview,List.of(),false);
        }
    }

    public List<Decision> categorize(long owner, List<Input> rows) {
        var available = rules.rules(owner).stream().filter(rule -> llmEnabled || !"LLM".equals(rule.source())).sorted(ORDER).toList();
        List<Decision> decisions = new ArrayList<>();
        Map<String, List<Integer>> unresolved = new LinkedHashMap<>();
        for (Input row : rows) {
            var merchant = MerchantNormalizer.normalize(row.description(), row.type() == TransactionType.INCOME);
            Decision result = decide(merchant, row.type(), available);
            int index = decisions.size();
            decisions.add(result);
            // Only business-marked, non-UPI descriptions with an isolated merchant token
            // are eligible for external classification. Individuals stay local.
            if (llmEnabled && result.source().equals("DEFAULT") && row.type() == TransactionType.EXPENSE
                    && !merchant.hasVpa() && merchant.businessMarker() && !merchant.maskedPerson()
                    && merchant.cleanedMerchant().matches("[a-z]{4,60}")) {
                unresolved.computeIfAbsent(merchant.cleanedMerchant(), ignored -> new ArrayList<>()).add(index);
            }
        }
        if (!unresolved.isEmpty()) {
            var candidates = unresolved.keySet().stream().limit(30).toList();
            var suggested = gemini.categorizeMerchants(candidates, LLM_CATEGORIES);
            for (String merchant : candidates) {
                var suggestion = suggested.get(merchant);
                if (suggestion == null || !LLM_CATEGORIES.contains(suggestion.category())
                        || suggestion.confidence().compareTo(new BigDecimal("0.80")) < 0) continue;
                try {
                    long id = rules.upsert(owner, merchant, suggestion.category(), "DEBIT", "LLM", suggestion.confidence());
                    for (int index : unresolved.get(merchant))
                        decisions.set(index, new Decision(suggestion.category(), "LLM", suggestion.confidence(), id, merchant, "NORMAL", true));
                } catch (RuntimeException unavailable) {
                    // Failure to cache an optional suggestion does not fail the import.
                }
            }
        }
        return decisions;
    }

    static Decision decide(MerchantNormalizer.Merchant merchant, TransactionType type, List<Rule> rules) {
        merchant = canonicalMerchant(merchant, rules);
        String text = String.join(" ", merchant.tokens());
        String direction = type == TransactionType.EXPENSE ? "DEBIT" : "CREDIT";
        if (OWN_TRANSFER.matcher(text).find())
            return new Decision("TRANSFER", "SYSTEM_RULE", ONE, null, merchant.cleanedMerchant(), "TRANSFER", false);
        if (merchant.maskedPerson()) return fallback(merchant);
        var ordered = rules.stream().sorted(ORDER).toList();
        var normalizedMerchant = merchant;
        Rule direct = match(merchant, direction, ordered, false);
        Rule refundMerchant = type == TransactionType.INCOME ? ordered.stream()
                .filter(rule -> "SYSTEM".equals(rule.source()) && rule.priority() >= 100
                        && REFUND_MERCHANTS.contains(rule.category()) && "DEBIT".equals(rule.direction()))
                .filter(rule -> matches(normalizedMerchant, rule)).findFirst().orElse(null) : null;
        boolean explicitIncome = direct != null && Set.of("SALARY","FREELANCING","INTEREST","OTHER_INCOME").contains(direct.category());
        boolean refund = type == TransactionType.INCOME && (REFUND.matcher(text).find()
                || (refundMerchant != null && !explicitIncome) || (direct != null && direct.category().equals("REFUND")));
        if (refund) {
            Rule selected = direct != null && "USER".equals(direct.source()) ? direct
                    : refundMerchant != null ? refundMerchant : direct;
            if (selected == null) return new Decision("REFUND", "SYSTEM_RULE", ONE, null, merchant.cleanedMerchant(), "REFUND", false);
            return fromRule(merchant, selected, "REFUND");
        }
        if (direct != null) return fromRule(merchant, direct, "NORMAL");
        Rule cached = match(merchant, direction, ordered, true);
        if (cached != null) return fromRule(merchant, cached, "NORMAL");
        if (type == TransactionType.EXPENSE) {
            Rule approximate = approximateMerchant(merchant, ordered);
            if (approximate != null) return new Decision(approximate.category(), "SYSTEM_RULE",
                    new BigDecimal("0.85"), approximate.id(), approximate.pattern(), "NORMAL", true);
        }
        return fallback(merchant);
    }

    // A single typo in a sufficiently long, distinctive merchant name is a reviewable suggestion.
    private static Rule approximateMerchant(MerchantNormalizer.Merchant merchant, List<Rule> ordered) {
        var candidates = ordered.stream().filter(rule -> "SYSTEM".equals(rule.source())
                        && "DEBIT".equals(rule.direction()) && "TOKEN".equals(rule.matchType())
                        && rule.priority() >= 110 && rule.pattern().matches("[a-z]{7,}"))
                .filter(rule -> merchant.tokens().stream().anyMatch(token -> token.matches("[a-z]{7,}")
                        && oneEdit(token, rule.pattern()))).toList();
        return candidates.stream().map(Rule::category).distinct().count() == 1 ? candidates.getFirst() : null;
    }

    private static boolean oneEdit(String left, String right) {
        if (Math.abs(left.length() - right.length()) > 1 || left.equals(right)) return false;
        if (left.length() > right.length()) return oneEdit(right, left);
        int i = 0, j = 0, differences = 0;
        while (i < left.length() && j < right.length()) {
            if (left.charAt(i) == right.charAt(j)) { i++; j++; continue; }
            if (++differences > 1) return false;
            if (left.length() == right.length()) i++;
            j++;
        }
        return differences + right.length() - j == 1;
    }

    private static MerchantNormalizer.Merchant canonicalMerchant(MerchantNormalizer.Merchant merchant, List<Rule> rules) {
        if (merchant.maskedPerson()) return merchant;
        Rule known = rules.stream().filter(rule -> "SYSTEM".equals(rule.source()) && "TOKEN".equals(rule.matchType())
                && "DEBIT".equals(rule.direction()) && rule.priority() >= 110)
                .filter(rule -> matches(merchant, rule)).sorted(ORDER).findFirst().orElse(null);
        if (known == null) return merchant;
        String canonical = switch (known.pattern()) {
            case "bb now", "bbnow", "big basket", "bigbasket now", "innovativeretailbb" -> "bigbasket";
            case "zeptomarketplace", "zeptomarketplac", "zeptomarketplaceprivat", "zeptonow", "zeptogrocery" -> "zepto";
            case "flipkartinternetpr" -> "flipkart";
            case "jubilantfoodworksltdiospaytm" -> "jubilantfoodworks";
            case "ekart logistics", "ekartlogistics" -> "ekart";
            case "zomatoonline", "zomato online", "zomatoltd", "payzomato" -> "zomato";
            case "upiswiggy" -> "swiggy";
            case "swiggy instamart", "swiggyinstamart" -> "instamart";
            default -> known.pattern();
        };
        return new MerchantNormalizer.Merchant(canonical, merchant.tokens(), false,
                merchant.hasVpa(), merchant.businessMarker());
    }

    private static Decision fallback(MerchantNormalizer.Merchant merchant) {
        return new Decision("OTHER", "DEFAULT", ZERO, null, merchant.cleanedMerchant(), "NORMAL", true);
    }

    private static Decision fromRule(MerchantNormalizer.Merchant merchant, Rule rule, String classification) {
        String source = switch (rule.source()) {
            case "USER" -> "USER_RULE";
            case "LLM" -> "LLM";
            default -> "SYSTEM_RULE";
        };
        return new Decision(rule.category(), source, rule.confidence(), rule.id(),
                merchant.cleanedMerchant(), classification, "LLM".equals(source));
    }

    private static Rule match(MerchantNormalizer.Merchant merchant, String direction, List<Rule> ordered, boolean llm) {
        return ordered.stream().filter(rule -> "LLM".equals(rule.source()) == llm)
                .filter(rule -> rule.direction().equals(direction) || rule.direction().equals("ANY"))
                .filter(rule -> matches(merchant, rule)).findFirst().orElse(null);
    }

    private static boolean matches(MerchantNormalizer.Merchant merchant, Rule rule) {
        String text = String.join(" ", merchant.tokens());
        return switch (rule.matchType()) {
            case "EXACT_MERCHANT" -> !merchant.cleanedMerchant().isBlank() && merchant.cleanedMerchant().equals(rule.pattern());
            case "TOKEN" -> tokenMatch(merchant, rule);
            case "REGEX" -> "SYSTEM".equals(rule.source()) && Pattern.compile(rule.pattern(), Pattern.CASE_INSENSITIVE).matcher(text).find();
            default -> false;
        };
    }

    private static boolean tokenMatch(MerchantNormalizer.Merchant merchant, Rule rule) {
        String pattern = rule.pattern().toLowerCase(Locale.ROOT);
        if ((" " + String.join(" ", merchant.tokens()) + " ").contains(" " + pattern + " ")) return true;
        if (!"SYSTEM".equals(rule.source()) || rule.priority() < 110) return false;
        String compact = pattern.replace(" ", "");
        if (compact.length() < 5) return false;
        return merchant.tokens().stream().anyMatch(token -> token.equals(compact)
                || token.matches("(?:upi|pay)" + Pattern.quote(compact))
                || token.matches(Pattern.quote(compact) + "(?:online|logistics|retail|payments|payment|foods|food|store|stores|india|limited|ltd|pvtltd|rzp|payu|merchant|order|orders)"));
    }

    private static int specificity(String matchType) {
        return switch (matchType) {
            case "EXACT_MERCHANT" -> 3;
            case "TOKEN" -> 2;
            default -> 1;
        };
    }
}
