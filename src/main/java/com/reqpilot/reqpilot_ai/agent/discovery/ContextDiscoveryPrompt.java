package com.reqpilot.reqpilot_ai.agent.discovery;

import java.util.List;
import java.util.Map;

import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.agent.ProjectContext;
import com.reqpilot.reqpilot_ai.agent.PromptData;
import com.reqpilot.reqpilot_ai.agent.PromptTemplate;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;

/**
 * Renders the prompt {@code prompts/context-discovery/v1}; escaping rules are those of
 * {@link PromptTemplate}.
 */
final class ContextDiscoveryPrompt {

	static final String VERSION = "context-discovery/v1";

	private final PromptTemplate template = PromptTemplate.load(VERSION);

	LlmPrompt render(AnalysisRequest request, ProjectContext project, List<ContextSource> sources) {
		return template.render(Map.of("project", PromptData.project(project), "featureBrief",
				request.featureDescription(), "sources", PromptData.sources(sources)));
	}

}
