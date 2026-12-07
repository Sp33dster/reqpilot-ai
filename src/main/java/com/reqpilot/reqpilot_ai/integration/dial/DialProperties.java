package com.reqpilot.reqpilot_ai.integration.dial;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Connection settings for EPAM AI DIAL, bound from {@code reqpilot.dial.*}
 * (populated from {@code DIAL_BASE_URL} and {@code DIAL_API_KEY}). Validated at startup.
 * Model identifiers are configured on the Spring AI properties, not here.
 *
 * @param baseUrl DIAL host root, e.g. {@code https://dial.example.com}, without
 * {@code /openai}: the client appends {@code /openai/deployments/{model}/...} itself
 * @param apiKey DIAL API key, sent in the {@code Api-Key} header
 * @param embeddingBatchSize maximum number of texts per embedding HTTP request
 */
@Validated
@ConfigurationProperties("reqpilot.dial")
record DialProperties(
		@NotBlank(message = "must be set via the DIAL_BASE_URL environment variable")
		@Pattern(regexp = "(https?://\\S+)?", message = "must be an http(s) URL") String baseUrl,
		@NotBlank(message = "must be set via the DIAL_API_KEY environment variable")
		@Pattern(regexp = "(\\S+)?", message = "must not contain whitespace (check DIAL_API_KEY for trailing spaces or newlines)") String apiKey,
		@DefaultValue("64") @Min(1) @Max(2048) int embeddingBatchSize) {

	@AssertTrue(message = "reqpilot.dial.base-url must be the DIAL host root without the /openai path")
	boolean isBaseUrlWithoutOpenAiPath() {
		if (baseUrl == null) {
			return true;
		}
		String normalized = baseUrl.strip().replaceAll("/+$", "");
		return !normalized.endsWith("/openai") && !normalized.contains("/openai/");
	}

	@Override
	public String toString() {
		return "DialProperties[baseUrl=" + baseUrl + ", apiKey="
				+ (apiKey == null || apiKey.isEmpty() ? "<unset>" : "<redacted>") + ", embeddingBatchSize="
				+ embeddingBatchSize + "]";
	}

}
