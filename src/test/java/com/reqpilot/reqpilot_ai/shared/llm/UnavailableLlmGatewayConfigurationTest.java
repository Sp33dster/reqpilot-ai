package com.reqpilot.reqpilot_ai.shared.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class UnavailableLlmGatewayConfigurationTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withUserConfiguration(UnavailableLlmGatewayConfiguration.class);

	@ParameterizedTest
	@ValueSource(strings = { "none", "anthropic" })
	void registersFailingGatewayWhenChatModelIsNotOpenAi(String chatModel) {
		runner.withPropertyValues("spring.ai.model.chat=" + chatModel).run(context -> {
			LlmGateway gateway = context.getBean(LlmGateway.class);
			assertThatThrownBy(() -> gateway.generateText(LlmPrompt.of("ping")))
				.isInstanceOf(LlmGatewayException.class);
		});
	}

	@ParameterizedTest
	@ValueSource(strings = { "openai", "OPENAI", "OpenAi", "" })
	void staysOutOfTheWayOfTheDialGateway(String chatModel) {
		var configured = chatModel.isEmpty() ? runner : runner.withPropertyValues("spring.ai.model.chat=" + chatModel);
		configured.run(context -> assertThat(context).doesNotHaveBean(LlmGateway.class));
	}

}
