package com.reqpilot.reqpilot_ai.agent.discovery;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.reqpilot.reqpilot_ai.agent.AdditionalContextProvider;
import com.reqpilot.reqpilot_ai.agent.Agent;
import com.reqpilot.reqpilot_ai.agent.AgentModels;
import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.agent.ProjectContext;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.requirement.ProjectRequirements;
import com.reqpilot.reqpilot_ai.requirement.RequirementCatalog;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGateway;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Agent 1 of the workflow: analyses a feature brief against the project's existing
 * requirements and separates confirmed facts from knowledge gaps, assumptions and questions.
 *
 * <ol>
 * <li>Java loads the requirements (read-only transaction, closed before the LLM call) and
 * selects the sources ({@link RequirementSources}), plus the sources of every
 * {@link AdditionalContextProvider}, i.e. knowledge document chunks similar to the brief
 * ({@link KnowledgeContextProvider}, RAG). Unknown projects fail before any remote call.</li>
 * <li>The LLM receives them as untrusted data and answers with {@link ContextDiscoveryResponse}.</li>
 * <li>Java validates the answer ({@link ContextDiscoveryOutputMapper}) and builds the
 * {@link RequirementContext}, which re-checks source integrity.</li>
 * </ol>
 *
 * Not transactional on purpose: no database transaction is open during the remote call.
 */
@Component
public class ContextDiscoveryAgent implements Agent<AnalysisRequest, RequirementContext> {

	public static final String NAME = "context-discovery";

	private static final Logger log = LoggerFactory.getLogger(ContextDiscoveryAgent.class);

	private final RequirementCatalog catalog;

	private final LlmGateway llmGateway;

	/** Chat model of this agent ({@code reqpilot.agents.models.*}); {@code null} = the default model. */
	private final @Nullable String model;

	private final ObjectProvider<AdditionalContextProvider> additionalContextProviders;

	private final ContextDiscoveryPrompt prompt = new ContextDiscoveryPrompt();

	public ContextDiscoveryAgent(RequirementCatalog catalog, LlmGateway llmGateway,
			ObjectProvider<AdditionalContextProvider> additionalContextProviders, AgentModels models) {
		this.catalog = catalog;
		this.llmGateway = llmGateway;
		this.additionalContextProviders = additionalContextProviders;
		this.model = models.contextDiscovery();
	}

	@Override
	public String name() {
		return NAME;
	}

	/**
	 * @throws com.reqpilot.reqpilot_ai.requirement.RequirementNotFoundException if the project
	 * or feature area does not exist (checked before any LLM call)
	 */
	@Override
	public RequirementContext execute(AnalysisRequest request) {
		ProjectRequirements requirements = catalog.loadProjectRequirements(request.projectKey(),
				request.featureAreaCode());
		ProjectContext project = projectContext(requirements);
		List<ContextSource> requirementSources = RequirementSources.select(requirements);
		int excludedStories = RequirementSources.excludedStories(requirements, requirementSources);
		List<ContextSource> sources = withAdditionalSources(request, requirementSources);

		LlmPrompt llmPrompt = prompt.render(request, project, sources);
		long started = System.nanoTime();
		ContextDiscoveryResponse response = llmGateway.generateStructured(llmPrompt.withModel(model), ContextDiscoveryResponse.class);
		long durationMs = (System.nanoTime() - started) / 1_000_000;

		ContextDiscoveryOutputMapper.Result result = switch (ContextDiscoveryOutputMapper.map(response, sources)) {
			case ContextDiscoveryOutputMapper.Valid valid -> valid.result();
			case ContextDiscoveryOutputMapper.Invalid invalid -> {
				log.warn("{} output rejected for project {} / {}: {} violations, prompt {}", NAME,
						request.projectKey(), request.featureAreaCode(), invalid.violations().size(),
						ContextDiscoveryPrompt.VERSION);
				throw new AgentOutputValidationException(NAME, invalid.violations());
			}
		};

		log.info(
				"{} done for project {} / {} in {} ms: {} sources ({} document chunks, {} stories excluded), {} facts, "
						+ "{} gaps, {} assumptions ({} demoted facts), {} questions, prompt {}",
				NAME, request.projectKey(), request.featureAreaCode(), durationMs, sources.size(),
				sources.stream().filter(ContextSource::isDocumentChunk).count(), excludedStories,
				result.confirmedFacts().size(),
				result.knowledgeGaps().size(), result.assumptions().size(), result.demotedFacts(),
				result.clarificationQuestions().size(), ContextDiscoveryPrompt.VERSION);

		try {
			return new RequirementContext(request, project, sources, result.confirmedFacts(), result.knowledgeGaps(),
					result.assumptions(), result.clarificationQuestions(), ContextDiscoveryPrompt.VERSION);
		}
		catch (IllegalArgumentException ex) {
			// Defensive: the mapper already enforces these rules; messages contain ids only.
			throw new AgentOutputValidationException(NAME, List.of(ex.getMessage()));
		}
	}

	private List<ContextSource> withAdditionalSources(AnalysisRequest request, List<ContextSource> requirementSources) {
		List<ContextSource> sources = new ArrayList<>(requirementSources);
		additionalContextProviders.orderedStream()
			.forEach(provider -> sources.addAll(Objects.requireNonNull(provider.retrieve(request),
					() -> provider.getClass().getName() + ".retrieve returned null instead of a list")));
		Set<String> ids = new HashSet<>();
		for (ContextSource source : sources) {
			if (!ids.add(source.id())) {
				throw new IllegalStateException("Duplicate context source id " + source.id());
			}
		}
		return sources;
	}

	private static ProjectContext projectContext(ProjectRequirements requirements) {
		return new ProjectContext(requirements.project().key(), requirements.project().name(),
				requirements.project().description(), requirements.focusArea().code(), requirements.focusArea().name(),
				requirements.focusArea().description());
	}

}
