package com.reqpilot.reqpilot_ai.shared.llm;

/**
 * A remote AI call failed: transport error, timeout, HTTP error, unreadable or empty response.
 *
 * <p>Messages never contain prompts, model output, provider response bodies or credentials.
 * For the same reason there is no constructor taking a cause: provider and parser exceptions
 * may embed such content, and logging this exception would print the whole cause chain.
 * Adapters put a safe summary (exception type, HTTP status) into the message instead.
 */
public class LlmGatewayException extends RuntimeException {

	public LlmGatewayException(String message) {
		super(message);
	}

}
