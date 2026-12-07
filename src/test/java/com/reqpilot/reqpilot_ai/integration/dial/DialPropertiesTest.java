package com.reqpilot.reqpilot_ai.integration.dial;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DialPropertiesTest {

	private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

	@ParameterizedTest
	@ValueSource(strings = { "https://dial.example.com", "https://dial.example.com/", "http://localhost:8080" })
	void acceptsHostRootUrl(String baseUrl) {
		assertThat(validator.validate(new DialProperties(baseUrl, "key", 64))).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://dial.example.com/openai", "https://dial.example.com/openai/",
			"https://dial.example.com/openai/v1", "dial.example.com", "" })
	void rejectsInvalidBaseUrl(String baseUrl) {
		assertThat(validator.validate(new DialProperties(baseUrl, "key", 64))).isNotEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "", " ", "key\n", "key ", " key" })
	void rejectsMissingOrWhitespaceApiKey(String apiKey) {
		assertThat(validator.validate(new DialProperties("https://dial.example.com", apiKey, 64))).isNotEmpty();
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 2049 })
	void rejectsEmbeddingBatchSizeOutsideProviderLimits(int batchSize) {
		assertThat(validator.validate(new DialProperties("https://dial.example.com", "key", batchSize))).isNotEmpty();
	}

	@Test
	void doesNotExposeApiKeyInToString() {
		assertThat(new DialProperties("https://dial.example.com", "secret-key", 64)).hasToString(
				"DialProperties[baseUrl=https://dial.example.com, apiKey=<redacted>, embeddingBatchSize=64]");
	}

}
