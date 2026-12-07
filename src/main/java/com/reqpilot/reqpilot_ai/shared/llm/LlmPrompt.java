package com.reqpilot.reqpilot_ai.shared.llm;

import org.jspecify.annotations.Nullable;

/**
 * Provider-independent prompt: an optional system instruction and a mandatory user message.
 * Text is passed to the model verbatim; it is never treated as a template.
 */
public record LlmPrompt(@Nullable String systemInstruction, String userMessage) {

	public LlmPrompt {
		if (userMessage == null || userMessage.isBlank()) {
			throw new IllegalArgumentException("userMessage must not be blank");
		}
		if (systemInstruction != null && systemInstruction.isBlank()) {
			systemInstruction = null;
		}
	}

	public static LlmPrompt of(String userMessage) {
		return new LlmPrompt(null, userMessage);
	}

	public static LlmPrompt of(String systemInstruction, String userMessage) {
		return new LlmPrompt(systemInstruction, userMessage);
	}

	/** Lengths only: prompts may contain confidential business content and must not be logged. */
	@Override
	public String toString() {
		return "LlmPrompt[systemInstructionLength=" + (systemInstruction == null ? 0 : systemInstruction.length())
				+ ", userMessageLength=" + userMessage.length() + "]";
	}

}
