package com.reqpilot.reqpilot_ai.agent.analyst;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.reqpilot.reqpilot_ai.agent.Agent;
import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.agent.Assumption;
import com.reqpilot.reqpilot_ai.agent.ClarificationQuestion;
import com.reqpilot.reqpilot_ai.agent.ConfirmedFact;
import com.reqpilot.reqpilot_ai.agent.KnowledgeGap;
import com.reqpilot.reqpilot_ai.agent.PromptData;
import com.reqpilot.reqpilot_ai.agent.PromptTemplate;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGateway;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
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

	static final String PROMPT_VERSION = "business-analyst/v1";

	private static final Logger log = LoggerFactory.getLogger(BusinessAnalystAgent.class);

	private final LlmGateway llmGateway;

	private final PromptTemplate template = PromptTemplate.load(PROMPT_VERSION);

	public BusinessAnalystAgent(LlmGateway llmGateway) {
		this.llmGateway = llmGateway;
	}

	@Override
	public String name() {
		return NAME;
	}

	@Override
	public RequirementSpecification execute(RequirementContext context) {
		LlmPrompt prompt = render(context);
		long started = System.nanoTime();
		BusinessAnalystResponse response = llmGateway.generateStructured(prompt, BusinessAnalystResponse.class);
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
		values.put("confirmedFacts", context.confirmedFacts().stream().map(BusinessAnalystAgent::fact).toList());
		values.put("existingRequirements", PromptData.sources(context.sources()));
		values.put("knowledgeGaps", context.knowledgeGaps().stream().map(BusinessAnalystAgent::gap).toList());
		values.put("assumptions", context.assumptions().stream().map(BusinessAnalystAgent::assumption).toList());
		values.put("clarificationQuestions",
				context.clarificationQuestions().stream().map(BusinessAnalystAgent::question).toList());
		return template.render(values);
	}

	private static Map<String, Object> fact(ConfirmedFact fact) {
		List<Map<String, Object>> sources = fact.sources().stream().map(BusinessAnalystAgent::citation).toList();
		return ordered("id", fact.id(), "statement", fact.statement(), "sources", sources);
	}

	/** Key/value pairs in a map with stable iteration order, so the prompt is deterministic. */
	private static Map<String, Object> ordered(Object... keysAndValues) {
		Map<String, Object> json = new LinkedHashMap<>();
		for (int i = 0; i < keysAndValues.length; i += 2) {
			json.put((String) keysAndValues[i], keysAndValues[i + 1]);
		}
		return json;
	}

	private static Map<String, Object> citation(SourceReference reference) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("id", reference.sourceId());
		if (reference.excerpt() != null) {
			json.put("excerpt", reference.excerpt());
		}
		return json;
	}

	private static Map<String, Object> gap(KnowledgeGap gap) {
		return ordered("id", gap.id(), "description", gap.description(), "relatedSourceIds",
				PromptData.sourceIds(gap.relatedSources()));
	}

	private static Map<String, Object> assumption(Assumption assumption) {
		return ordered("id", assumption.id(), "statement", assumption.statement(), "rationale", assumption.rationale(),
				"basedOnSourceIds", PromptData.sourceIds(assumption.basedOn()));
	}

	private static Map<String, Object> question(ClarificationQuestion question) {
		return ordered("id", question.id(), "question", question.question(), "rationale", question.rationale(),
				"relatedSourceIds", PromptData.sourceIds(question.relatedSources()));
	}

}
