package com.reqpilot.reqpilot_ai.shared.llm;

/**
 * Provider-independent access to a chat LLM. Business code depends on this port only;
 * provider details (endpoints, authentication, SDKs) stay in the adapter.
 * Implementations perform remote calls: never invoke them inside a database transaction.
 */
public interface LlmGateway {

	/**
	 * @return the model's plain-text answer, never blank
	 * @throws LlmGatewayException if the call fails or the answer is empty
	 */
	String generateText(LlmPrompt prompt);

	/**
	 * Asks the model for JSON matching the schema of {@code responseType} and maps it.
	 * Only the shape is checked here; business validation is the caller's responsibility.
	 * @param responseType a Java record (or other Jackson-mappable type)
	 * @throws LlmResponseFormatException if the answer cannot be mapped to {@code responseType}
	 * @throws LlmGatewayException if the call itself fails
	 */
	<T> T generateStructured(LlmPrompt prompt, Class<T> responseType);

}
