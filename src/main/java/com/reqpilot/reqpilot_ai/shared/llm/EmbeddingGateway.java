package com.reqpilot.reqpilot_ai.shared.llm;

import java.util.List;

/**
 * Provider-independent embedding generation. Implementations perform remote calls:
 * never invoke them inside a database transaction.
 */
public interface EmbeddingGateway {

	/**
	 * @throws LlmGatewayException if the call fails or returns no vector
	 */
	float[] embed(String text);

	/**
	 * @return one vector per input text, in input order
	 * @throws LlmGatewayException if the call fails or the number of vectors differs
	 */
	List<float[]> embedAll(List<String> texts);

	/**
	 * @return id of the embedding model, e.g. a deployment name; recorded with stored vectors, so
	 * a model change can be detected. Never a secret.
	 */
	String modelId();

}
