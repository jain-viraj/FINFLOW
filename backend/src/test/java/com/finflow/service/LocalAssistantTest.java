package com.finflow.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "FINFLOW_TEST_LOCAL_AI", matches = "true")
class LocalAssistantTest {
    @Test
    void retrievesAndGeneratesFromTheLocalGuide() {
        var guide = new FinanceGuide("http://127.0.0.1:11434", "http://127.0.0.1:6333", "qwen2.5:1.5b");
        var advice = guide.explain("Explain SIPs in simple terms", "Educational question");
        assertThat(advice.source()).isEqualTo("Local AI · Systematic investment plans");
        assertThat(advice.text()).isNotBlank();
    }
}
