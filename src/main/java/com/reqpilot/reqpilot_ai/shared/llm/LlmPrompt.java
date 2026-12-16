package com.reqpilot.reqpilot_ai.shared.llm;

import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Provider-independent prompt: an optional system instruction, a mandatory user message and an
 * optional model id. Text is passed to the model verbatim; it is never treated as a template.
 *
 * @param model id of the chat model to use (for DIAL: the deployment name); {@code null} = the
 * gateway's default chat model
 */
public record LlmPrompt(@Nullable String systemInstruction, String userMessage, @Nullable String model) {

	/** Letters, digits and {@code . _ : @ -}: a model id ends up in a URL path, so no slash or whitespace. */
	public static final Pattern MODEL_ID = Pattern.compile("[A-Za-z0-9._:@-]+");

	public LlmPrompt {
		if (userMessage == null || userMessage.isBlank()) {
			throw new IllegalArgumentException("userMessage must not be blank");
		}
		if (systemInstruction != null && systemInstruction.isBlank()) {
			systemInstruction = null;
		}
		if (model != null && model.isBlank()) {
			model = null;
		}
		if (model != null && !MODEL_ID.matcher(model).matches()) {
			throw new IllegalArgumentException("model must match " + MODEL_ID.pattern());
		}
	}

	public LlmPrompt(@Nullable String systemInstruction, String userMessage) {
		this(systemInstruction, userMessage, null);
	}

	public static LlmPrompt of(String userMessage) {
		return new LlmPrompt(null, userMessage);
	}

	public static LlmPrompt of(String systemInstruction, String userMessage) {
		return new LlmPrompt(systemInstruction, userMessage);
	}

	/** The same prompt for another model; {@code null} or blank = the gateway's default model. */
	public LlmPrompt withModel(@Nullable String model) {
		return new LlmPrompt(systemInstruction, userMessage, model);
	}

	/** Lengths only: prompts may contain confidential business content and must not be logged. */
	@Override
	public String toString() {
		return "LlmPrompt[systemInstructionLength=" + (systemInstruction == null ? 0 : systemInstruction.length())
				+ ", userMessageLength=" + userMessage.length() + ", model=" + (model == null ? "<default>" : model) + "]";
	}

}
