package com.reqpilot.reqpilot_ai.shared.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class LlmUsageMeterTest {

	@Test
	void sumsTokensAndListsModelsOfTheOpenScope() {
		try (LlmUsageMeter.Scope scope = LlmUsageMeter.open()) {
			LlmUsageMeter.recordEmbeddingCall("text-embedding-3-small-1");
			LlmUsageMeter.recordChatCall("claude", 100, 20, 120);
			LlmUsageMeter.recordChatCall("claude", 50, 5, null);

			assertThat(scope.usage())
				.isEqualTo(new LlmUsage(2, List.of("text-embedding-3-small-1", "claude"), 150L, 25L, 175L));
		}
	}

	@Test
	void reportsUnknownTokensInsteadOfATooSmallSum() {
		try (LlmUsageMeter.Scope scope = LlmUsageMeter.open()) {
			LlmUsageMeter.recordChatCall("claude", 100, 20, 120);
			LlmUsageMeter.recordChatCall("claude", null, null, null);

			assertThat(scope.usage()).isEqualTo(new LlmUsage(2, List.of("claude"), null, null, null));
		}
	}

	@Test
	void hasNoTokenCountsWithoutChatCalls() {
		try (LlmUsageMeter.Scope scope = LlmUsageMeter.open()) {
			assertThat(scope.usage()).isEqualTo(LlmUsage.NONE);
		}
	}

	@Test
	void ignoresCallsWithoutScopeAndRestoresTheEnclosingScope() {
		LlmUsageMeter.recordChatCall("ignored", 1, 1, 2);
		try (LlmUsageMeter.Scope outer = LlmUsageMeter.open()) {
			try (LlmUsageMeter.Scope inner = LlmUsageMeter.open()) {
				LlmUsageMeter.recordChatCall("inner", 1, 1, 2);
				assertThat(inner.usage().models()).containsExactly("inner");
			}
			LlmUsageMeter.recordChatCall("outer", 1, 1, 2);
			assertThat(outer.usage().models()).containsExactly("outer");
		}
	}

}
