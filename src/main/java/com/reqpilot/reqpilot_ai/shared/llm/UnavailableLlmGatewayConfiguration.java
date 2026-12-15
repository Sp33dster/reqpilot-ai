package com.reqpilot.reqpilot_ai.shared.llm;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers an {@link LlmGateway} that always fails when no supported chat model is configured,
 * i.e. {@code spring.ai.model.chat} is anything but {@code openai} (the DIAL adapter), for example
 * {@code none} in the "test" profile. Components that depend on the port can then start; any
 * attempt to call the LLM fails with a clear message.
 *
 * <p>The condition is the exact complement of the DIAL gateway's
 * {@code @ConditionalOnProperty(havingValue = "openai")}, which also ignores case: a property check instead of
 * {@code @ConditionalOnMissingBean}, which is unreliable in regular configuration classes.
 * A new chat adapter must narrow this condition.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnExpression("!'${spring.ai.model.chat:openai}'.equalsIgnoreCase('openai')")
class UnavailableLlmGatewayConfiguration {

	@Bean
	LlmGateway unavailableLlmGateway() {
		return new LlmGateway() {

			@Override
			public String generateText(LlmPrompt prompt) {
				throw unavailable();
			}

			@Override
			public <T> T generateStructured(LlmPrompt prompt, Class<T> responseType) {
				throw unavailable();
			}

			private LlmGatewayException unavailable() {
				return new LlmGatewayException(LlmGatewayException.Reason.NOT_CONFIGURED,
						"No LLM gateway for the configured chat model (spring.ai.model.chat is not 'openai')");
			}
		};
	}

}
