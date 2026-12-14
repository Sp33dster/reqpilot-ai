package com.reqpilot.reqpilot_ai.integration.dial;

import java.net.URI;

import com.reqpilot.reqpilot_ai.shared.llm.EmbeddingGateway;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGateway;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.model.openai.autoconfigure.OpenAiConnectionDetails;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires EPAM AI DIAL behind the provider-independent ports.
 *
 * <p>DIAL exposes Azure-OpenAI-style routes ({@code /openai/deployments/{deployment}/chat/completions},
 * {@code .../embeddings}, mandatory {@code api-version}, {@code Api-Key} header). Spring AI's OpenAI
 * auto-configuration produces exactly these requests when {@code spring.ai.openai.microsoft-foundry=true};
 * the model id is used as the deployment name. This class only supplies the validated connection
 * details and the adapters; the HTTP client itself is Spring AI's.
 *
 * <p>The conditions mirror Spring AI's own ({@code openai} or unset, i.e. {@code matchIfMissing}),
 * so whenever Spring AI creates an OpenAI model, the DIAL connection details are in place.
 * The {@code test} profile sets {@code none}, so the default test suite needs no DIAL credentials.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnExpression("'${spring.ai.model.chat:openai}'.equalsIgnoreCase('openai') or '${spring.ai.model.embedding:openai}'.equalsIgnoreCase('openai')")
@EnableConfigurationProperties(DialProperties.class)
class DialConfiguration {

	/** Replaces Spring AI's property-based connection details with validated DIAL settings. */
	@Bean
	OpenAiConnectionDetails dialConnectionDetails(DialProperties properties) {
		return new OpenAiConnectionDetails() {

			@Override
			public String getBaseUrl() {
				return properties.baseUrl().strip();
			}

			@Override
			public String getApiKey() {
				return properties.apiKey();
			}

		};
	}

	@Bean
	@ConditionalOnProperty(name = "spring.ai.model.chat", havingValue = "openai", matchIfMissing = true)
	LlmGateway dialLlmGateway(ChatModel chatModel, DialProperties properties,
			@Value("${spring.ai.openai.chat.model:}") String deployment) {
		return new DialLlmGateway(chatModel, deployment, hostOf(properties.baseUrl()));
	}

	/** Scheme, host and port only: never a path, query or user info. */
	static String hostOf(String baseUrl) {
		try {
			URI uri = URI.create(baseUrl.strip());
			return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
		}
		catch (IllegalArgumentException ex) {
			return "<invalid DIAL_BASE_URL>";
		}
	}

	@Bean
	@ConditionalOnProperty(name = "spring.ai.model.embedding", havingValue = "openai", matchIfMissing = true)
	EmbeddingGateway dialEmbeddingGateway(EmbeddingModel embeddingModel, DialProperties properties,
			@Value("${spring.ai.openai.embedding.model:}") String deployment) {
		return new DialEmbeddingGateway(embeddingModel, properties.embeddingBatchSize(), deployment);
	}

}
