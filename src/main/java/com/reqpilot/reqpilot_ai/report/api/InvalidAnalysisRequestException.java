package com.reqpilot.reqpilot_ai.report.api;

/**
 * The request passed Bean Validation but the domain rejects it; answered with 400.
 */
class InvalidAnalysisRequestException extends RuntimeException {

	InvalidAnalysisRequestException(String message) {
		super(message);
	}

}
