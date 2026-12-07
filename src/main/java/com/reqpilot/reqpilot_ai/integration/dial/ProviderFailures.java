package com.reqpilot.reqpilot_ai.integration.dial;

import com.openai.errors.OpenAIServiceException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.TokenStreamLocation;

/**
 * Builds safe descriptions of provider and parsing failures.
 *
 * <p>Raw exceptions are deliberately not chained as causes: OpenAI SDK exceptions carry the HTTP
 * response body and Jackson exceptions may quote the model's answer, and any later
 * {@code log.error(..., ex)} would print them. Only the exception type, the HTTP status and the
 * parse position are kept.
 */
final class ProviderFailures {

	private ProviderFailures() {
	}

	/** E.g. {@code "UnauthorizedException, HTTP 401"} or {@code "OpenAIIoException"}. */
	static String describe(Throwable failure) {
		StringBuilder description = new StringBuilder(failure.getClass().getSimpleName());
		for (Throwable current = failure; current != null; current = current.getCause()) {
			if (current instanceof OpenAIServiceException serviceException) {
				if (current != failure) {
					description.append(" caused by ").append(current.getClass().getSimpleName());
				}
				description.append(", HTTP ").append(serviceException.statusCode());
				break;
			}
		}
		return description.toString();
	}

	/** E.g. {@code "StreamReadException at line 1, column 5"}. */
	static String describeParseFailure(RuntimeException failure) {
		String type = failure.getClass().getSimpleName();
		if (failure instanceof JacksonException jacksonException) {
			TokenStreamLocation location = jacksonException.getLocation();
			if (location != null && location.getLineNr() > 0) {
				return type + " at line " + location.getLineNr() + ", column " + location.getColumnNr();
			}
		}
		return type;
	}

}
