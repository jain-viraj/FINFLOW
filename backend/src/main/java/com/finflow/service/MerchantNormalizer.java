package com.finflow.service;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class MerchantNormalizer {
    private MerchantNormalizer() {}

    private static final Pattern VPA = Pattern.compile("([a-z0-9._-]+)@[a-z0-9._-]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern GATEWAY_SUFFIX = Pattern.compile("(?:[._-](?:rzp|payu|paytm|hypg|razorpay|cashfree|phonepe|gpay|billdesk|ebz|esbz))+$");
    private static final Pattern COUNTERPARTY = Pattern.compile("\\b(from|to)\\s*:\\s*([a-z0-9._-]+@[a-z0-9._-]+)");
    private static final Set<String> GATEWAYS = Set.of("razorpay", "rzp", "payu", "cashfree", "paytm", "phonepe",
            "gpay", "bharatpe", "pinelabs", "billdesk", "hypg", "cf", "ebz", "esbz", "bdpg");
    private static final Set<String> NOISE = Set.of("upi","imps","neft","rtgs","dr","cr","debit","credit","txn","transaction",
            "payment","paid","to","from","by","ref","transfer","pos","card","purchase","online","inr","rs","ltd","pvt","private","limited","india");
    public record Merchant(String cleanedMerchant, List<String> tokens, boolean maskedPerson, boolean hasVpa, boolean businessMarker) {}

    public static Merchant normalize(String raw) {
        return normalize(raw, false);
    }

    public static Merchant normalize(String raw, boolean credit) {
        String text = Normalizer.normalize(raw == null ? "" : raw, Normalizer.Form.NFKD)
                .toLowerCase(Locale.ROOT).replaceAll("\\p{M}", "");
        var parties = COUNTERPARTY.matcher(text);
        String counterparty = "";
        String sender = "", recipient = "";
        while (parties.find()) {
            if (parties.group(1).equals("from")) sender = parties.group(2);
            else recipient = parties.group(2);
            if (parties.group(1).equals(credit ? "from" : "to")) counterparty = parties.group(2);
        }
        if (!sender.isBlank() && sender.equals(recipient))
            return new Merchant("", List.of("own", "account", "transfer"), false, true, false);
        var handles = VPA.matcher(counterparty.isBlank() ? text : counterparty);
        String vpaMerchant = "";
        var handleTokens = new java.util.ArrayList<String>();
        boolean hasVpa = false, masked = false;
        while (handles.find()) {
            hasVpa = true;
            String handle = handles.group(1);
            if (handle.matches("(?i)(?:[a-z]?x{3,}|[a-z]?\\*{3,})\\d*") ||
                    handle.matches("(?i)[a-z]{0,2}x{3,}\\d*")) masked = true;
            String candidate = GATEWAY_SUFFIX.matcher(handle).replaceAll("").replaceFirst("\\d+$", "");
            candidate = candidate.replaceAll("[._-]", " ").strip();
            var parts = Arrays.stream(candidate.split("\\s+")).filter(s -> !GATEWAYS.contains(s) && !NOISE.contains(s))
                    .filter(s -> !s.isBlank() && !s.matches("\\d+")).toList();
            handleTokens.addAll(parts);
            candidate = String.join(" ", parts);
            if (!candidate.isBlank() && vpaMerchant.isBlank()) vpaMerchant = candidate;
        }
        String withoutVpa = VPA.matcher(text).replaceAll(" ");
        List<String> tokens = Arrays.stream(withoutVpa.replaceAll("[^\\p{L}\\p{N}]+", " ").strip().split("\\s+"))
                .filter(s -> !s.isBlank() && !GATEWAYS.contains(s) && !s.matches("\\d+"))
                .map(s -> s.matches("[a-z]{3,}\\d+") ? s.replaceFirst("\\d+$", "") : s)
                .toList();
        var normalized = new java.util.ArrayList<>(tokens);
        normalized.addAll(handleTokens);
        String merchant = !vpaMerchant.isBlank() ? vpaMerchant : tokens.stream()
                .filter(s -> !NOISE.contains(s) && !s.matches(".*\\d{4,}.*"))
                .findFirst().orElse("");
        if (masked || merchant.length() > 180) merchant = "";
        boolean business = !merchant.isBlank() && Pattern.compile("\\b" + Pattern.quote(merchant)
                + "\\s+(?:pvt|private|limited|ltd|llp|inc|corp|corporation|enterprises|ventures|retail)\\b").matcher(text).find();
        return new Merchant(merchant, List.copyOf(normalized), masked, hasVpa, business);
    }
}
