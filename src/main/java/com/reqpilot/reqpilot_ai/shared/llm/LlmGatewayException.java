package com.reqpilot.reqpilot_ai.shared.llm;

import java.util.Objects;

/**
 * A remote AI call failed: transport error, timeout, HTTP error, unreadable or empty response.
 *
 * <p>Messages never contain prompts, model output, provider response bodies or credentials.
 * For the same reason there is no constructor taking a cause: provider and parser exceptions
 * may embed such content, and logging this exception would print the whole cause chain.
 * Adapters put a safe summary (exception type, HTTP status) into the message instead, and classify
 * the failure with a provider-independent {@link Reason}.
 */
public class LlmGatewayException extends RuntimeException {

	/**
	 * Provider-independent classification of the failure. Adapters have already applied their single
	 * bounded retry policy before throwing: {@link #isTransient()} only says whether repeating the
	 * whole request later may succeed, never that the caller should retry immediately.
	 */
	public enum Reason {

		/** The provider rejected the credentials (HTTP 401). */
		AUTHENTICATION(false),

		/** The credentials are valid but lack the permission (HTTP 403). */
		AUTHORIZATION(false),

		/** Rate limit or quota exceeded (HTTP 429). */
		RATE_LIMITED(true),

		/** The provider is unreachable or failed (HTTP 5xx, connection refused, reset, DNS). */
		UNAVAILABLE(true),

		/** No answer within the configured timeout. */
		TIMEOUT(true),

		/** The answer is empty, malformed or does not match the requested structure. */
		INVALID_RESPONSE(false),

		/** The provider rejected the request (other HTTP 4xx, e.g. unknown deployment). */
		REQUEST_REJECTED(false),

		/** No LLM provider is configured (e.g. the test profile). */
		NOT_CONFIGURED(false),

		/** Anything else. */
		UNKNOWN(false);

		private final boolean transientFailure;

		Reason(boolean transientFailure) {
			this.transientFailure = transientFailure;
		}

		public boolean isTransient() {
			return transientFailure;
		}

	}

	private final Reason reason;

	public LlmGatewayException(String message) {
		this(Reason.UNKNOWN, message);
	}

	public LlmGatewayException(Reason reason, String message) {
		super(message);
		this.reason = Objects.requireNonNull(reason, "reason must not be null");
	}

	public Reason getReason() {
		return reason;
	}

}
