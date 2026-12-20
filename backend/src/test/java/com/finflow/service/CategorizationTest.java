package com.finflow.service;

import com.finflow.enums.TransactionType;
import com.finflow.repository.CategoryRuleStore.Rule;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.assertj.core.api.Assertions.assertThat;

class CategorizationTest {
    @Test
    void categorizationRejectsInvalidCategoriesAndLowConfidence() {
        var builder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com");
        var server = MockRestServiceServer.bindTo(builder).build();
        var gemini = new GeminiFinance(builder.build(), "test-key", java.nio.file.Path.of("unused.dpapi"), "test-model");
        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"))
                .andRespond(withSuccess("""
                        {"choices":[{"message":{"content":"{\\\"unknown\\\":{\\\"category\\\":\\\"INVALID\\\",\\\"confidence\\\":0.99},\\\"uncertain\\\":{\\\"category\\\":\\\"FOOD\\\",\\\"confidence\\\":0.50},\\\"valid\\\":{\\\"category\\\":\\\"FOOD\\\",\\\"confidence\\\":0.95}}"}}]}
                        """, MediaType.APPLICATION_JSON));
        assertThat(gemini.categorizeMerchants(java.util.List.of("unknown","uncertain","valid"), java.util.Set.of("FOOD")))
                .containsOnlyKeys("valid");
        server.verify();
    }
    private List<Rule> seed() throws Exception {
        var rules = new ArrayList<Rule>();
        for (String migration : List.of("V16__seed_category_rules.sql", "V17__merchant_aliases.sql")) {
            try (var stream = getClass().getResourceAsStream("/db/migration/" + migration)) {
                String sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                var matcher = Pattern.compile("\\('TOKEN','([^']+)','([^']+)','([^']+)',(\\d+),'SYSTEM'\\)").matcher(sql);
                while (matcher.find()) rules.add(new Rule(rules.size() + 1L, "TOKEN", matcher.group(1), matcher.group(2),
                        matcher.group(3), Integer.parseInt(matcher.group(4)), "SYSTEM", BigDecimal.ONE));
            }
        }
        return rules;
    }

    @Test
    void categorizesAnonymizedFixtureAndReportsCoverage() throws Exception {
        List<Rule> rules = seed();
        int total = 0, matched = 0;
        try (var stream = getClass().getResourceAsStream("/categorization-fixtures.csv")) {
            for (String line : new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines().skip(1).toList()) {
                String[] fields = line.split(",", -1);
                var type = fields[0].equals("DEBIT") ? TransactionType.EXPENSE : TransactionType.INCOME;
                var merchant = MerchantNormalizer.normalize(fields[1], type == TransactionType.INCOME);
                var result = CategorizationService.decide(merchant, type, rules);
                assertThat(result.category()).as(fields[1]).isEqualTo(fields[2]);
                assertThat(result.classification()).as(fields[1]).isEqualTo(fields[3]);
                assertThat(CategorizationService.decide(merchant, type, rules)).isEqualTo(result);
                total++;
                if (!result.category().equals("OTHER")) matched++;
            }
        }
        System.out.printf("Anonymized categorization coverage: %.2f%% categorized; %.2f%% miscellaneous%n",
                matched * 100.0 / total, (total - matched) * 100.0 / total);
    }

    @Test
    void learnedRuleOverridesSystemAndKeepsDirection() throws Exception {
        var rules = new ArrayList<>(seed());
        rules.add(new Rule(999, "EXACT_MERCHANT", "zomato", "ENTERTAINMENT", "DEBIT", 1, "USER", BigDecimal.ONE));
        var merchant = MerchantNormalizer.normalize("UPI/Zomato.RZP@bank");
        var result = CategorizationService.decide(merchant, TransactionType.EXPENSE, rules);
        assertThat(result.category()).isEqualTo("ENTERTAINMENT");
        assertThat(result.source()).isEqualTo("USER_RULE");
        assertThat(CategorizationService.decide(merchant, TransactionType.INCOME, rules).classification()).isEqualTo("REFUND");
    }
}
