package me.stellarletter.mcagent;

import java.io.IOException;

/** The LLM provider rejected the request because of its credentials or account. */
final class LlmAuthException extends IOException {
    LlmAuthException(String message) {
        super(message);
    }
}
