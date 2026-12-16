package com.reqpilot.reqpilot_ai.agent;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

/** Registers {@link AgentModels} and logs the chat model of each agent once at startup. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AgentModels.class)
class AgentConfiguration {

	private static final Logger log = LoggerFactory.getLogger(AgentConfiguration.class);

	private final AgentModels models;

	private final String defaultModel;

	AgentConfiguration(AgentModels models, @Value("${spring.ai.openai.chat.model:}") String defaultModel) {
		this.models = models;
		this.defaultModel = defaultModel;
	}

	@EventListener(ApplicationReadyEvent.class)
	void logModels() {
		log.info("Agent chat models: context-discovery={}, business-analyst={}, technical-qa={}, quality-reviewer={}",
				effective(models.contextDiscovery()), effective(models.businessAnalyst()),
				effective(models.technicalQa()), effective(models.qualityReviewer()));
	}

	private String effective(@Nullable String model) {
		return model != null ? model : defaultModel + " (default)";
	}

}
