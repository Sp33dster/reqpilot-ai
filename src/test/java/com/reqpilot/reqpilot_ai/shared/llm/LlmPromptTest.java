package com.reqpilot.reqpilot_ai.shared.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LlmPromptTest {

	@Test
	void usesTheDefaultModelUnlessAModelIsGiven() {
		LlmPrompt prompt = LlmPrompt.of("system", "user");

		assertThat(prompt.model()).isNull();
		assertThat(prompt.withModel("gemini-3.8-flash")).isEqualTo(new LlmPrompt("system", "user", "gemini-3.8-flash"));
		assertThat(prompt.withModel(" ").model()).isNull();
		assertThat(prompt.withModel(null).model()).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = { "a/b", "../x", "has space", "model?x=1" })
	void rejectsModelIdsThatCouldChangeTheRequestPath(String model) {
		assertThatIllegalArgumentException().isThrownBy(() -> LlmPrompt.of("user").withModel(model))
			.withMessageNotContaining(model);
	}

	@Test
	void showsTheModelButNoContentInToString() {
		assertThat(LlmPrompt.of("secret system", "secret user").withModel("m-1")).hasToString(
				"LlmPrompt[systemInstructionLength=13, userMessageLength=11, model=m-1]");
	}

}
