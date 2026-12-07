package com.reqpilot.reqpilot_ai.integration.dial;

import static org.assertj.core.api.Assertions.assertThat;

import com.reqpilot.reqpilot_ai.shared.llm.EmbeddingGateway;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGateway;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

/**
 * Calls the real DIAL endpoint. Disabled unless {@code DIAL_LIVE_TESTS=true}; additionally needs
 * {@code DIAL_BASE_URL} and {@code DIAL_API_KEY}. Never part of the default build.
 * Logs only sizes and the measured embedding dimension.
 */
@DialAdapterTest
@EnabledIfEnvironmentVariable(named = "DIAL_LIVE_TESTS", matches = "true")
class DialLiveSmokeTest {

	private static final Logger log = LoggerFactory.getLogger(DialLiveSmokeTest.class);

	record Capital(String country, String city) {
	}

	@Autowired
	private LlmGateway llmGateway;

	@Autowired
	private EmbeddingGateway embeddingGateway;

	@Value("${spring.ai.vectorstore.pgvector.dimensions}")
	private int configuredDimensions;

	@Test
	void chatCompletion() {
		String answer = llmGateway.generateText(
				LlmPrompt.of("You are a test probe.", "Reply with the single word PONG and nothing else."));

		log.info("Live chat completion answered with {} characters", answer.length());
		assertThat(answer).containsIgnoringCase("pong");
	}

	@Test
	void structuredJsonResponse() {
		Capital capital = llmGateway.generateStructured(LlmPrompt.of("What is the capital city of France?"),
				Capital.class);

		log.info("Live structured response mapped to {}", Capital.class.getSimpleName());
		assertThat(capital.country()).containsIgnoringCase("France");
		assertThat(capital.city()).containsIgnoringCase("Paris");
	}

	@Test
	void embeddingGenerationAndDimensions() {
		float[] vector = embeddingGateway.embed("ReqPilot AI turns feature descriptions into requirements.");

		log.info("Live embedding dimensions measured: {} (configured: {})", vector.length, configuredDimensions);
		assertThat(vector.length).isEqualTo(configuredDimensions);
	}

}
