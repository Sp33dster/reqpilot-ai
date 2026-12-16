package com.reqpilot.reqpilot_ai.agent.qa;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.reqpilot.reqpilot_ai.agent.Agent;
import com.reqpilot.reqpilot_ai.agent.AgentModels;
import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.agent.GeneratedAcceptanceCriterion;
import com.reqpilot.reqpilot_ai.agent.PromptData;
import com.reqpilot.reqpilot_ai.agent.PromptTemplate;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGateway;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * Agent 3 of the workflow: turns a {@link RequirementSpecification} into a
 * {@link TechnicalSpecification} (test scenarios, blocked criteria, technical risks, edge cases,
 * technical questions). It specifies tests; it does not run them.
 *
 * <ol>
 * <li>The context and the specification are given to the LLM as untrusted data, together with the
 * criteria blocked by open business questions (derived in Java). No database access.</li>
 * <li>The LLM answers {@link TechnicalQaResponse}.</li>
 * <li>Java validates ids, references and coverage ({@link TechnicalQaOutputMapper});
 * {@link TechnicalSpecification} re-checks the invariants.</li>
 * </ol>
 */
@Component
public class TechnicalQaAgent implements Agent<RequirementSpecification, TechnicalSpecification> {

	public static final String NAME = "technical-qa";

	static final String PROMPT_VERSION = "technical-qa/v2";

	private static final Logger log = LoggerFactory.getLogger(TechnicalQaAgent.class);

	private final LlmGateway llmGateway;

	/** Chat model of this agent ({@code reqpilot.agents.models.*}); {@code null} = the default model. */
	private final @Nullable String model;

	private final PromptTemplate template = PromptTemplate.load(PROMPT_VERSION);

	public TechnicalQaAgent(LlmGateway llmGateway, AgentModels models) {
		this.llmGateway = llmGateway;
		this.model = models.technicalQa();
	}

	@Override
	public String name() {
		return NAME;
	}

	@Override
	public TechnicalSpecification execute(RequirementSpecification specification) {
		RequirementContext context = specification.context();
		LlmPrompt prompt = render(specification);
		long started = System.nanoTime();
		TechnicalQaResponse response = llmGateway.generateStructured(prompt.withModel(model), TechnicalQaResponse.class);
		long durationMs = (System.nanoTime() - started) / 1_000_000;

		TechnicalQaOutputMapper.Result result = switch (TechnicalQaOutputMapper.map(response, specification)) {
			case TechnicalQaOutputMapper.Valid valid -> valid.result();
			case TechnicalQaOutputMapper.Invalid invalid -> {
				log.warn("{} output rejected for project {} / {}: {} violations, prompt {}", NAME,
						context.request().projectKey(), context.request().featureAreaCode(),
						invalid.violations().size(), PROMPT_VERSION);
				throw new AgentOutputValidationException(NAME, invalid.violations());
			}
		};

		log.info(
				"{} done for project {} / {} in {} ms: {} test scenarios ({} pending, {} marked pending by Java), "
						+ "{} blocked criteria, {} risks, {} edge cases, {} technical questions, prompt {}",
				NAME, context.request().projectKey(), context.request().featureAreaCode(), durationMs,
				result.testScenarios().size(),
				result.testScenarios().stream().filter(scenario -> scenario.isPending()).count(),
				result.pendingScenariosCorrected(), result.blockedCriteria().size(), result.risks().size(),
				result.edgeCases().size(), result.technicalQuestions().size(), PROMPT_VERSION);

		try {
			return new TechnicalSpecification(specification, result.testScenarios(), result.blockedCriteria(),
					result.risks(), result.edgeCases(), result.technicalQuestions(), PROMPT_VERSION);
		}
		catch (IllegalArgumentException ex) {
			// Defensive: the mapper already enforces these rules; messages contain ids only.
			throw new AgentOutputValidationException(NAME, List.of(ex.getMessage()));
		}
	}

	LlmPrompt render(RequirementSpecification specification) {
		RequirementContext context = specification.context();
		Map<String, Object> values = new LinkedHashMap<>();
		values.put("featureBrief", context.request().featureDescription());
		values.put("project", PromptData.project(context.project()));
		values.put("confirmedFacts", context.confirmedFacts().stream().map(PromptData::fact).toList());
		values.put("existingRequirements", PromptData.requirementSources(context.sources()));
		values.put("documentSources", PromptData.documentSources(context.sources()));
		values.put("businessRequirements",
				specification.businessRequirements().stream().map(PromptData::businessRequirement).toList());
		values.put("userStories", specification.userStories().stream().map(PromptData::userStory).toList());
		values.put("acceptanceCriteria",
				specification.acceptanceCriteria().stream().map(PromptData::acceptanceCriterion).toList());
		values.put("scopeBoundaries", specification.scopeBoundaries().stream().map(PromptData::scopeBoundary).toList());
		values.put("assumptions", specification.assumptions().stream().map(PromptData::assumption).toList());
		values.put("clarificationQuestions",
				specification.clarificationQuestions().stream().map(PromptData::question).toList());
		values.put("blockedCriteria", specification.acceptanceCriteria()
			.stream()
			.map(GeneratedAcceptanceCriterion::id)
			.filter(id -> !specification.openQuestionsOf(id).isEmpty())
			.map(id -> PromptData.ordered("acceptanceCriterionId", id, "questionIds",
					specification.openQuestionsOf(id)))
			.toList());
		return template.render(values);
	}

}
