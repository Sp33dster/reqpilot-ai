package com.reqpilot.reqpilot_ai.integration.dial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import org.junit.jupiter.api.Test;

import org.springframework.ai.embedding.EmbeddingModel;

class DialEmbeddingGatewayTest {

	private final EmbeddingModel embeddingModel = mock(EmbeddingModel.class);

	private final DialEmbeddingGateway gateway = new DialEmbeddingGateway(embeddingModel, 2, "text-embedding-3-small-1");

	@Test
	void returnsOneVectorPerInputInOrder() {
		when(embeddingModel.embed(List.of("a", "b"))).thenReturn(List.of(new float[] { 1f }, new float[] { 2f }));

		List<float[]> vectors = gateway.embedAll(List.of("a", "b"));

		assertThat(vectors).containsExactly(new float[] { 1f }, new float[] { 2f });
	}

	@Test
	void reportsTheDeploymentAsModelId() {
		assertThat(gateway.modelId()).isEqualTo("text-embedding-3-small-1");
		verifyNoInteractions(embeddingModel);
	}

	@Test
	void embedsSingleText() {
		when(embeddingModel.embed(List.of("a"))).thenReturn(List.<float[]>of(new float[] { 0.5f, 0.25f }));

		assertThat(gateway.embed("a")).containsExactly(0.5f, 0.25f);
	}

	@Test
	void returnsEmptyListWithoutRemoteCallForNoInput() {
		assertThat(gateway.embedAll(List.of())).isEmpty();
		verifyNoInteractions(embeddingModel);
	}

	@Test
	void splitsInputIntoBatchesAndKeepsOrder() {
		when(embeddingModel.embed(List.of("a", "b"))).thenReturn(List.of(new float[] { 1f }, new float[] { 2f }));
		when(embeddingModel.embed(List.of("c"))).thenReturn(List.<float[]>of(new float[] { 3f }));

		List<float[]> vectors = gateway.embedAll(List.of("a", "b", "c"));

		assertThat(vectors).containsExactly(new float[] { 1f }, new float[] { 2f }, new float[] { 3f });
		verify(embeddingModel).embed(List.of("a", "b"));
		verify(embeddingModel).embed(List.of("c"));
	}

	@Test
	void rejectsBlankInput() {
		assertThatThrownBy(() -> gateway.embed(" ")).isInstanceOf(IllegalArgumentException.class);
		verifyNoInteractions(embeddingModel);
	}

	@Test
	void rejectsNullInputWithIllegalArgumentException() {
		assertThatThrownBy(() -> gateway.embed(null)).isInstanceOf(IllegalArgumentException.class);
		verifyNoInteractions(embeddingModel);
	}

	@Test
	void rejectsNonPositiveBatchSize() {
		assertThatThrownBy(() -> new DialEmbeddingGateway(embeddingModel, 0, "text-embedding-3-small-1"))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsVectorCountMismatch() {
		when(embeddingModel.embed(anyList())).thenReturn(List.<float[]>of(new float[] { 1f }));

		assertThatThrownBy(() -> gateway.embedAll(List.of("a", "b"))).isInstanceOf(LlmGatewayException.class)
			.hasMessageContaining("1 vectors for 2 inputs");
	}

	@Test
	void rejectsEmptyVector() {
		when(embeddingModel.embed(anyList())).thenReturn(List.<float[]>of(new float[0]));

		assertThatThrownBy(() -> gateway.embed("a")).isInstanceOf(LlmGatewayException.class);
	}

	@Test
	void wrapsProviderFailure() {
		when(embeddingModel.embed(anyList())).thenThrow(new IllegalStateException("provider body with secrets"));

		assertThatThrownBy(() -> gateway.embed("a")).isInstanceOf(LlmGatewayException.class)
			.hasMessageContaining("IllegalStateException")
			.hasMessageNotContaining("secrets")
			.hasNoCause();
	}

}
