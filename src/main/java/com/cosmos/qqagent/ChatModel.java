package com.cosmos.qqagent;

/**
 * Small abstraction around the chat-completion call so the agent loop can be
 * tested without a real model or network access.
 */
public interface ChatModel {
    LlmDecision analyze(String nickname, String content) throws Exception;
}
