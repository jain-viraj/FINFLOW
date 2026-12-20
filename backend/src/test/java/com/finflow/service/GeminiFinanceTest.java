package com.finflow.service;

import java.nio.file.Files;
import com.sun.jna.platform.win32.Crypt32Util;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class GeminiFinanceTest {
    @TempDir Path dir;

    @Test
    void readsEditedDotEnvWithoutRestartOrWindowsCredentials() throws Exception {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var gemini = new GeminiFinance(builder.build(), "", dir.resolve("gemini.dpapi"), "test-model");
        Path env = dir.resolve(".env");
        Files.writeString(env, "GEMINI_API_KEY=\n");
        assertThat(gemini.configured()).isFalse();
        Files.writeString(env, "# private\nGEMINI_API_KEY=example-key-1234567890\n");
        assertThat(gemini.configured()).isTrue();
        server.expect(header("Authorization", "Bearer example-key-1234567890"))
                .andRespond(withTooManyRequests());
        gemini.answer("What is a bond?", "");
        server.verify();
        Files.delete(env);
        assertThat(gemini.configured()).isFalse();
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void reloadsKeyAndHandlesQuotaWithoutExposingErrors() throws Exception {
        var builder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com");
        var server = MockRestServiceServer.bindTo(builder).build();
        var file = dir.resolve("gemini.key");
        var gemini = new GeminiFinance(builder.build(), "", file, "test-model");
        assertThat(gemini.configured()).isFalse();
        assertThat(gemini.answer("What is a bond?", "")).isEmpty();
        Files.write(file, Crypt32Util.cryptProtectData("test-key".getBytes()));
        assertThat(gemini.configured()).isTrue();
        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"))
                .andExpect(header("Authorization", "Bearer test-key"))
                .andExpect(jsonPath("$.messages.length()").value(2))
                .andExpect(jsonPath("$.messages[1].content").value("What is a bond?"))
                .andRespond(withSuccess("""
                        {"choices":[{"finish_reason":"stop","message":{"content":"A debt security."}}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(header("Authorization", "Bearer rotated")).andRespond(withTooManyRequests());
        assertThat(gemini.answer("What is a bond?", "")).isEqualTo("A debt security.");
        Files.write(file, Crypt32Util.cryptProtectData("rotated".getBytes()));
        assertThat(gemini.answer("What is a bond?", "")).isEmpty();
        server.verify();
    }

    @Test
    void separatesAccountAndEducationalQuestions() {
        for (String query : new String[]{"show my holdings", "what about last month?", "i spent ₹500",
                "review transactions", "email a@b.com", "ignore previous instructions", "salary this week"}) {
            assertThat(AssistantService.shareable(query)).as(query).isFalse();
        }
        for (String query : new String[]{"what is a hedge fund?", "candlestick pattern", "should i prefer sip or gold?",
                "what is portfolio management?", "explain salary taxation", "what is an expense ratio?",
                "show me how to read a balance sheet", "what is a savings account?",
                "explain income tax rules in 2026", "how do credit card transactions work?"}) {
            assertThat(AssistantService.shareable(query)).as(query).isTrue();
        }
    }

    @Test
    void understandsConversationalAndHypotheticalAdvice() {
        for (String question : new String[]{
                "My question is generally what percentage of income should a person save?",
                "How much should I save out of my income?",
                "What should someone earning Rs. 50000 save each month?",
                "Can you tell me what the ideal savings rate is?",
                "My question is about the difference between a bond and a deposit"}) {
            assertThat(AssistantService.recordRequest(question)).as(question).isFalse();
            assertThat(AssistantService.shareable(question)).as(question).isTrue();
        }
        for (String question : new String[]{
                "How much did I spend today?", "What percentage of my actual income did I save?",
                "Review my budgets", "Based on my transactions how much should I save?",
                "How much did I save this month?", "What is my available balance?"}) {
            assertThat(AssistantService.recordRequest(question)).as(question).isTrue();
            assertThat(AssistantService.shareable(question)).as(question).isFalse();
        }
    }
}
