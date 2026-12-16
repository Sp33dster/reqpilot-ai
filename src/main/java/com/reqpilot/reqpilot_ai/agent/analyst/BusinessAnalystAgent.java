package com.reqpilot.reqpilot_ai.agent.analyst;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.reqpilot.reqpilot_ai.agent.Agent;
import com.reqpilot.reqpilot_ai.agent.AgentModels;
import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.agent.PromptData;
import com.reqpilot.reqpilot_ai.agent.PromptTemplate;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGateway;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * Agent 2 of the workflow: turns a {@link RequirementContext} into a reviewable
 * {@link RequirementSpecification} (business requirements, user stories, acceptance criteria,
 * scope boundaries).
 *
 * <ol>
 * <li>The whole context is given to the LLM as untrusted data: brief, project, confirmed facts,
 * existing requirements, gaps, assumptions and questions. No database access.</li>
 * <li>The LLM answers {@link BusinessAnalystResponse}.</li>
 * <li>Java validates ids and relationships and corrects the basis of unsupported items
 * ({@link BusinessAnalystOutputMapper}); {@link RequirementSpecification} re-checks the
 * invariants.</li>
 * </ol>
 */
@Component
public class BusinessAnalystAgent implements Agent<RequirementContext, RequirementSpecification> {

	public static final String NAME = "business-analyst";

	static final String PROMPT_VERSION = "business-analyst/v2";

	private static final Logger log = LoggerFactory.getLogger(BusinessAnalystAgent.class);

	private final LlmGateway llmGateway;

	/** Chat model of this agent ({@code reqpilot.agents.models.*}); {@code null} = the default model. */
	private final @Nullable String model;

	private final PromptTemplate template = PromptTemplate.load(PROMPT_VERSION);

	public BusinessAnalystAgent(LlmGateway llmGateway, AgentModels models) {
		this.llmGateway = llmGateway;
		this.model = models.businessAnalyst();
	}

	@Override
	public String name() {
		return NAME;
	}

	@Override
	public RequirementSpecification execute(RequirementContext context) {
		LlmPrompt prompt = render(context);
		long started = System.nanoTime();
		BusinessAnalystResponse response = llmGateway.generateStructured(prompt.withModel(model), BusinessAnalystResponse.class);
		long durationMs = (System.nanoTime() - started) / 1_000_000;

		BusinessAnalystOutputMapper.Result result = switch (BusinessAnalystOutputMapper.map(response, context)) {
			case BusinessAnalystOutputMapper.Valid valid -> valid.result();
			case BusinessAnalystOutputMapper.Invalid invalid -> {
				log.warn("{} output rejected for project {} / {}: {} violations, prompt {}", NAME,
						context.request().projectKey(), context.request().featureAreaCode(),
						invalid.violations().size(), PROMPT_VERSION);
				throw new AgentOutputValidationException(NAME, invalid.violations());
			}
		};

		log.info(
				"{} done for project {} / {} in {} ms: {} business requirements, {} user stories, "
						+ "{} acceptance criteria, {} scope boundaries, {} items downgraded to proposed, "
						+ "{} unaddressed facts, prompt {}",
				NAME, context.request().projectKey(), context.request().featureAreaCode(), durationMs,
				result.businessRequirements().size(), result.userStories().size(), result.acceptanceCriteria().size(),
				result.scopeBoundaries().size(), result.downgradedItems(), result.unaddressedFactIds().size(),
				PROMPT_VERSION);

		try {
			return new RequirementSpecification(context, result.businessRequirements(), result.userStories(),
					result.acceptanceCriteria(), result.scopeBoundaries(), result.assumptions(),
					result.clarificationQuestions(), result.unaddressedFactIds(), PROMPT_VERSION);
		}
		catch (IllegalArgumentException ex) {
			// Defensive: the mapper already enforces these rules; messages contain ids only.
			throw new AgentOutputValidationException(NAME, List.of(ex.getMessage()));
		}
	}

	LlmPrompt render(RequirementContext context) {
		Map<String, Object> values = new LinkedHashMap<>();
		values.put("featureBrief", context.request().featureDescription());
		values.put("project", PromptData.project(context.project()));
		values.put("confirmedFacts", context.confirmedFacts().stream().map(PromptData::fact).toList());
		values.put("existingRequirements", PromptData.requirementSources(context.sources()));
		values.put("documentSources", PromptData.documentSources(context.sources()));
		values.put("knowledgeGaps", context.knowledgeGaps().stream().map(PromptData::gap).toList());
		values.put("assumptions", context.assumptions().stream().map(PromptData::assumption).toList());
		values.put("clarificationQuestions",
				context.clarificationQuestions().stream().map(PromptData::question).toList());
		return template.render(values);
	}

}
