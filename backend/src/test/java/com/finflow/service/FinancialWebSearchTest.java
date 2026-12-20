package com.finflow.service;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class FinancialWebSearchTest {
    @Test
    void recognizesCurrentFinanceQuestions() {
        assertThat(FinancialWebSearch.needsSearch("What is the current inflation rate in India?")).isTrue();
        assertThat(FinancialWebSearch.needsSearch("Latest RBI repo rate")).isTrue();
        assertThat(FinancialWebSearch.needsSearch("Stock price today")).isTrue();
        assertThat(FinancialWebSearch.needsSearch("What is compound interest?")).isFalse();
        assertThat(AssistantService.shareable("How much did I spend today?")).isFalse();
    }

    @Test
    void extractsSourceAndPublicationDateAndRejectsNonWebLinks() throws Exception {
        String rss = """
                <rss><channel>
                  <item><title>Central bank rate announcement</title><source>Sample publisher</source>
                  <link>https://example.org/report</link><pubDate>18 Dec 2026</pubDate>
                  <description>New policy announcement</description></item>
                  <item><title>Invalid link</title><link>javascript:alert(1)</link></item>
                </channel></rss>
                """;
        var sources = FinancialWebSearch.parse(rss.getBytes(StandardCharsets.UTF_8));
        assertThat(sources).hasSize(1);
        assertThat(sources.getFirst().publisher()).isEqualTo("Sample publisher");
        assertThat(sources.getFirst().date()).isEqualTo("18 Dec 2026");
    }
}
