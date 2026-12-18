package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class QQAgentConfigTest {
    @Test
    void reasoningEffortIsTrimmedLowercasedAndWhitelisted() {
        assertEquals("low", QQAgentConfig.normalizeReasoningEffort(" LOW "));
        assertEquals("medium", QQAgentConfig.normalizeReasoningEffort("medium"));
        assertEquals("", QQAgentConfig.normalizeReasoningEffort("ultra-plus"));
        assertEquals("", QQAgentConfig.normalizeReasoningEffort(null));
        assertEquals("", QQAgentConfig.normalizeReasoningEffort(""));
    }

    @Test
    void newLlmFieldsHaveExpectedDefaults() {
        QQAgentConfig.Llm llm = new QQAgentConfig.Llm();

        assertEquals(2048, llm.maxOutputTokens);
        assertEquals(false, llm.disableThinking);
        assertEquals("", llm.reasoningEffort);
    }
}
