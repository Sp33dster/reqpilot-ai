package com.reqpilot.reqpilot_ai.integration.dial;

import java.util.ArrayList;
import java.util.List;

import com.reqpilot.reqpilot_ai.shared.llm.EmbeddingGateway;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException.Reason;
import com.reqpilot.reqpilot_ai.shared.llm.LlmUsageMeter;

import org.springframework.ai.embedding.EmbeddingModel;

/**
 * {@link EmbeddingGateway} backed by Spring AI's {@link EmbeddingModel} configured for DIAL.
 *
 * <p>Inputs are sent in batches of at most {@code batchSize} texts per HTTP request, because
 * OpenAI-compatible embedding endpoints limit the number of inputs and tokens per request.
 * Callers are expected to pass chunk-sized texts.
 */
class DialEmbeddingGateway implements EmbeddingGateway {

	private final EmbeddingModel embeddingModel;

	private final int batchSize;

	private final String deployment;

	DialEmbeddingGateway(EmbeddingModel embeddingModel, int batchSize, String deployment) {
		if (batchSize < 1) {
			throw new IllegalArgumentException("batchSize must be positive");
		}
		this.embeddingModel = embeddingModel;
		this.batchSize = batchSize;
		this.deployment = deployment;
	}

	/** The DIAL deployment name ({@code spring.ai.openai.embedding.model}). */
	@Override
	public String modelId() {
		return deployment;
	}

	@Override
	public float[] embed(String text) {
		requireText(text);
		return embedAll(List.of(text)).getFirst();
	}

	@Override
	public List<float[]> embedAll(List<String> texts) {
		texts.forEach(DialEmbeddingGateway::requireText);
		List<float[]> vectors = new ArrayList<>(texts.size());
		for (int start = 0; start < texts.size(); start += batchSize) {
			vectors.addAll(embedBatch(texts.subList(start, Math.min(start + batchSize, texts.size()))));
		}
		return vectors;
	}

	private List<float[]> embedBatch(List<String> batch) {
		List<float[]> vectors;
		try {
			vectors = embeddingModel.embed(batch);
		}
		catch (RuntimeException ex) {
			throw new LlmGatewayException(ProviderFailures.reasonOf(ex), "Embedding request failed (" + ProviderFailures.describe(ex) + ")");
		}
		if (vectors == null || vectors.size() != batch.size()) {
			throw new LlmGatewayException(Reason.INVALID_RESPONSE, "Embedding response contains " + (vectors == null ? 0 : vectors.size())
					+ " vectors for " + batch.size() + " inputs");
		}
		if (vectors.stream().anyMatch(vector -> vector == null || vector.length == 0)) {
			throw new LlmGatewayException(Reason.INVALID_RESPONSE, "Embedding response contains an empty vector");
		}
		LlmUsageMeter.recordEmbeddingCall(deployment);
		return vectors;
	}

	private static void requireText(String text) {
		if (text == null || text.isBlank()) {
			throw new IllegalArgumentException("texts to embed must not be null or blank");
		}
	}

}
