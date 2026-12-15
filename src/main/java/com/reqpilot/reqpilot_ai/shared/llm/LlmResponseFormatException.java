package com.reqpilot.reqpilot_ai.shared.llm;

/**
 * The model answered, but the answer does not match the requested structure.
 * Callers may retry with corrective instructions.
 */
public class LlmResponseFormatException extends LlmGatewayException {

	private final Class<?> responseType;

	public LlmResponseFormatException(Class<?> responseType, String message) {
		super(Reason.INVALID_RESPONSE, message);
		this.responseType = responseType;
	}

	public Class<?> getResponseType() {
		return responseType;
	}

}
