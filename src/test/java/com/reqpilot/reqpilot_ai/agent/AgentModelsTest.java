package com.reqpilot.reqpilot_ai.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.stream.Stream;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class AgentModelsTest {

	private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

	/** Reads the real application.yaml: the placeholders and their defaults are part of the contract. */
	private final ApplicationContextRunner context = new ApplicationContextRunner()
		.withInitializer(new ConfigDataApplicationContextInitializer())
		.withUserConfiguration(AgentConfiguration.class)
		.withPropertyValues("spring.ai.openai.chat.model=default-model");

	@BeforeEach
	void noAgentModelInTheEnvironment() {
		assumeTrue(Stream.of("DIAL_CONTEXT_DISCOVERY_MODEL", "DIAL_BUSINESS_ANALYST_MODEL", "DIAL_TECHNICAL_QA_MODEL",
				"DIAL_QUALITY_REVIEWER_MODEL").allMatch(name -> System.getenv(name) == null),
				"an agent model is set in the environment");
	}

	@Test
	void givesEveryAgentTheDefaultChatModelUnlessConfigured() {
		context.run(ctx -> assertThat(ctx.getBean(AgentModels.class))
			.isEqualTo(new AgentModels("default-model", "default-model", "default-model", "default-model")));
	}

	@Test
	void bindsTheModelConfiguredForOneAgent() {
		context.withPropertyValues("reqpilot.agents.models.quality-reviewer=gpt-6.2-sol-2026-11-17",
				"reqpilot.agents.models.business-analyst=gemini-3.8-flash")
			.run(ctx -> assertThat(ctx.getBean(AgentModels.class)).isEqualTo(
					new AgentModels("default-model", "gemini-3.8-flash", "default-model", "gpt-6.2-sol-2026-11-17")));
	}

	@Test
	void treatsAnEmptyValueAsTheDefaultModel() {
		context.withPropertyValues("reqpilot.agents.models.technical-qa=")
			.run(ctx -> assertThat(ctx.getBean(AgentModels.class).technicalQa()).isNull());
	}

	@Test
	void failsAtStartupForAnInvalidModelId() {
		context.withPropertyValues("reqpilot.agents.models.context-discovery=../other/path")
			.run(ctx -> assertThat(ctx).hasFailed()
				.getFailure()
				.hasStackTraceContaining("reqpilot.agents.models.context-discovery")
				.hasStackTraceContaining("must be a model id"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "a/b", "has space", "model?x=1", "model#1" })
	void rejectsModelIdsThatCouldChangeTheRequestPath(String model) {
		assertThat(validator.validate(new AgentModels(model, null, null, null))).isNotEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "anthropic.claude-sonnet-5-5", "gpt-6.2-sol-2026-11-17", "gemini-3.8-flash" })
	void acceptsDialDeploymentNames(String model) {
		assertThat(validator.validate(new AgentModels(model, model, model, model))).isEmpty();
	}

}
