package com.reqpilot.reqpilot_ai.agent.review;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.reqpilot.reqpilot_ai.agent.Agent;
import com.reqpilot.reqpilot_ai.agent.AgentModels;
import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.agent.EdgeCase;
import com.reqpilot.reqpilot_ai.agent.PromptData;
import com.reqpilot.reqpilot_ai.agent.PromptTemplate;
import com.reqpilot.reqpilot_ai.agent.QualityIssue;
import com.reqpilot.reqpilot_ai.agent.QualityReview;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.agent.TechnicalQuestion;
import com.reqpilot.reqpilot_ai.agent.TechnicalRisk;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.agent.TestScenario;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGateway;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * Agent 4 of the workflow: reviews a {@link TechnicalSpecification} for completeness,
 * consistency, testability, traceability, source groundedness, ambiguity and unsupported business
 * rules, and returns a {@link QualityReview}.
 *
 * <ol>
 * <li>The original request, all source evidence given to the agents (existing requirements from
 * PostgreSQL, knowledge document chunks), the confirmed facts, the requirement specification and
 * the technical specification are given to the LLM as untrusted data. No database access.</li>
 * <li>The LLM answers {@link QualityReviewResponse}: issues and unresolved questions only.</li>
 * <li>Java validates every reference ({@link QualityReviewOutputMapper});
 * {@link QualityReview} keeps the reviewed specification unchanged.</li>
 * </ol>
 *
 * The review is a semantic assessment: it does not correct anything and it does not decide the
 * report status. One LLM call, no correction loop.
 */
@Component
public class QualityReviewerAgent implements Agent<TechnicalSpecification, QualityReview> {

	public static final String NAME = "quality-reviewer";

	static final String PROMPT_VERSION = "quality-reviewer/v1";

	private static final Logger log = LoggerFactory.getLogger(QualityReviewerAgent.class);

	private final LlmGateway llmGateway;

	/** Chat model of this agent ({@code reqpilot.agents.models.*}); {@code null} = the default model. */
	private final @Nullable String model;

	private final PromptTemplate template = PromptTemplate.load(PROMPT_VERSION);

	public QualityReviewerAgent(LlmGateway llmGateway, AgentModels models) {
		this.llmGateway = llmGateway;
		this.model = models.qualityReviewer();
	}

	@Override
	public String name() {
		return NAME;
	}

	@Override
	public QualityReview execute(TechnicalSpecification technical) {
		RequirementContext context = technical.specification().context();
		LlmPrompt prompt = render(technical);
		long started = System.nanoTime();
		QualityReviewResponse response = llmGateway.generateStructured(prompt.withModel(model), QualityReviewResponse.class);
		long durationMs = (System.nanoTime() - started) / 1_000_000;

		QualityReviewOutputMapper.Result result = switch (QualityReviewOutputMapper.map(response, technical)) {
			case QualityReviewOutputMapper.Valid valid -> valid.result();
			case QualityReviewOutputMapper.Invalid invalid -> {
				log.warn("{} output rejected for project {} / {}: {} violations, prompt {}", NAME,
						context.request().projectKey(), context.request().featureAreaCode(),
						invalid.violations().size(), PROMPT_VERSION);
				throw new AgentOutputValidationException(NAME, invalid.violations());
			}
		};

		QualityReview review;
		try {
			review = new QualityReview(technical, result.issues(), result.unresolvedQuestions(), PROMPT_VERSION);
		}
		catch (IllegalArgumentException ex) {
			// Defensive: the mapper already enforces these rules; messages contain ids only.
			throw new AgentOutputValidationException(NAME, List.of(ex.getMessage()));
		}
		log.info("{} done for project {} / {} in {} ms: {} issues ({} critical, {} major, {} minor; "
				+ "{} artifact defects, {} business clarifications), {} unresolved questions, prompt {}", NAME,
				context.request().projectKey(), context.request().featureAreaCode(), durationMs, review.issues().size(),
				review.count(QualityIssue.Severity.CRITICAL), review.count(QualityIssue.Severity.MAJOR),
				review.count(QualityIssue.Severity.MINOR), review.count(QualityIssue.Kind.ARTIFACT_DEFECT),
				review.count(QualityIssue.Kind.BUSINESS_CLARIFICATION), review.unresolvedQuestions().size(),
				PROMPT_VERSION);
		return review;
	}

	LlmPrompt render(TechnicalSpecification technical) {
		RequirementSpecification specification = technical.specification();
		RequirementContext context = specification.context();
		Map<String, Object> values = new LinkedHashMap<>();
		values.put("featureBrief", context.request().featureDescription());
		values.put("project", PromptData.project(context.project()));
		values.put("existingRequirements", PromptData.requirementSources(context.sources()));
		values.put("documentSources", PromptData.documentSources(context.sources()));
		values.put("confirmedFacts", context.confirmedFacts().stream().map(PromptData::fact).toList());
		values.put("knowledgeGaps", context.knowledgeGaps().stream().map(PromptData::gap).toList());
		values.put("assumptions", specification.assumptions().stream().map(PromptData::assumption).toList());
		values.put("clarificationQuestions",
				specification.clarificationQuestions().stream().map(PromptData::question).toList());
		values.put("businessRequirements",
				specification.businessRequirements().stream().map(PromptData::businessRequirement).toList());
		values.put("userStories", specification.userStories().stream().map(PromptData::userStory).toList());
		values.put("acceptanceCriteria",
				specification.acceptanceCriteria().stream().map(PromptData::acceptanceCriterion).toList());
		values.put("scopeBoundaries", specification.scopeBoundaries().stream().map(PromptData::scopeBoundary).toList());
		values.put("unaddressedFactIds", specification.unaddressedFactIds());
		values.put("testScenarios", technical.testScenarios().stream().map(QualityReviewerAgent::scenario).toList());
		values.put("blockedCriteria", technical.blockedCriteria()
			.stream()
			.map(blocked -> PromptData.ordered("acceptanceCriterionId", blocked.acceptanceCriterionId(), "questionIds",
					blocked.questionIds(), "reason", blocked.reason()))
			.toList());
		values.put("technicalRisks", technical.risks().stream().map(QualityReviewerAgent::risk).toList());
		values.put("edgeCases", technical.edgeCases().stream().map(QualityReviewerAgent::edgeCase).toList());
		values.put("technicalQuestions",
				technical.technicalQuestions().stream().map(QualityReviewerAgent::technicalQuestion).toList());
		return template.render(values);
	}

	private static Map<String, Object> scenario(TestScenario scenario) {
		return PromptData.ordered("id", scenario.id(), "acceptanceCriterionId", scenario.acceptanceCriterionId(),
				"type", scenario.type().name(), "title", scenario.title(), "given", scenario.given(), "when",
				scenario.when(), "then", scenario.then(), "pendingQuestionIds", scenario.pendingQuestionIds());
	}

	private static Map<String, Object> risk(TechnicalRisk risk) {
		Map<String, Object> json = PromptData.ordered("id", risk.id(), "description", risk.description(), "severity",
				risk.severity().name());
		if (risk.recommendation() != null) {
			json.put("recommendation", risk.recommendation());
		}
		json.put("relatedCriterionIds", risk.relatedCriterionIds());
		json.put("questionIds", risk.questionIds());
		return json;
	}

	private static Map<String, Object> edgeCase(EdgeCase edgeCase) {
		return PromptData.ordered("id", edgeCase.id(), "description", edgeCase.description(), "relatedCriterionIds",
				edgeCase.relatedCriterionIds(), "scenarioIds", edgeCase.scenarioIds());
	}

	private static Map<String, Object> technicalQuestion(TechnicalQuestion question) {
		return PromptData.ordered("id", question.id(), "question", question.question(), "rationale",
				question.rationale(), "relatedCriterionIds", question.relatedCriterionIds());
	}

}
