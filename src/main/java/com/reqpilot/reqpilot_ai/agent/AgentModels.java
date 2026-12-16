package com.reqpilot.reqpilot_ai.agent;

import jakarta.validation.constraints.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The chat model of each agent, bound from {@code reqpilot.agents.models.*} (see application.yaml).
 * Each value is a model id of the LLM provider (for DIAL: the deployment name). Empty means the
 * default chat model ({@code spring.ai.openai.chat.model}, {@code DIAL_CHAT_MODEL}). Read once at
 * startup; a change needs a restart.
 *
 * @param contextDiscovery model of the Context Discovery Agent
 * @param businessAnalyst model of the Business Analyst Agent
 * @param technicalQa model of the Technical &amp; QA Agent
 * @param qualityReviewer model of the Quality Reviewer Agent
 */
@Validated
@ConfigurationProperties("reqpilot.agents.models")
public record AgentModels(
		@Nullable @Pattern(regexp = MODEL_ID, message = MODEL_ID_MESSAGE) String contextDiscovery,
		@Nullable @Pattern(regexp = MODEL_ID, message = MODEL_ID_MESSAGE) String businessAnalyst,
		@Nullable @Pattern(regexp = MODEL_ID, message = MODEL_ID_MESSAGE) String technicalQa,
		@Nullable @Pattern(regexp = MODEL_ID, message = MODEL_ID_MESSAGE) String qualityReviewer) {

	/** Empty, or a model id as accepted by {@code LlmPrompt} (no whitespace, no slash). */
	static final String MODEL_ID = "([A-Za-z0-9._:@-]+)?";

	static final String MODEL_ID_MESSAGE = "must be a model id (letters, digits and . _ : @ -) or empty for the default chat model";

	/** Every agent on the default chat model: for tests and for code that is not configured by Spring. */
	public static final AgentModels DEFAULT = new AgentModels(null, null, null, null);

	public AgentModels {
		contextDiscovery = blankToNull(contextDiscovery);
		businessAnalyst = blankToNull(businessAnalyst);
		technicalQa = blankToNull(technicalQa);
		qualityReviewer = blankToNull(qualityReviewer);
	}

	private static @Nullable String blankToNull(@Nullable String model) {
		return model == null || model.isBlank() ? null : model.strip();
	}

}
