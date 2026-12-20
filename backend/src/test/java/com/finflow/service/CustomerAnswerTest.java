package com.finflow.service;

import com.finflow.repository.TransactionRepository.CategoryTotal;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class CustomerAnswerTest {
    private final List<CategoryTotal> categories = List.of(new CategoryTotal() {
        public String getCategory() { return "Food"; }
        public BigDecimal getAmount() { return new BigDecimal("700"); }
    });

    private String reply(String question) {
        return AssistantService.directAnswer(question, new BigDecimal("3000"), new BigDecimal("1200"), categories);
    }

    @Test
    void answersOnlyWhatWasAsked() {
        assertThat(reply("how much did i earn?")).contains("3,000").doesNotContain("Food", "1,200");
        assertThat(reply("where did i spend the most?")).contains("Food", "700", "1,200");
        assertThat(reply("how much did i save?")).contains("1,800");
        assertThat(reply("how can i save 2500 this month?")).startsWith("You need").contains("700", "2,500");
        assertThat(reply("give me a summary")).isEmpty();
    }

    @Test
    void explainsShortfallsAndMissingExpenses() {
        assertThat(AssistantService.directAnswer("what are my savings?", BigDecimal.ZERO, BigDecimal.TEN, categories))
                .contains("more than you earned");
        assertThat(AssistantService.directAnswer("where did i spend the most?", BigDecimal.ZERO, BigDecimal.ZERO, List.of()))
                .contains("no recorded expenses");
    }
}
