package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;

/**
 * Output of the Context Discovery Agent and input of the downstream agents.
 *
 * <p>Separates what is confirmed from what is not:
 * <ul>
 * <li>{@link #confirmedFacts()}: backed by confirmed sources (enforced here),</li>
 * <li>{@link #knowledgeGaps()}, {@link #assumptions()}, {@link #clarificationQuestions()}:
 * generated, unconfirmed content.</li>
 * </ul>
 * Integrity is enforced on construction: every reference points to one of {@link #sources()},
 * and every confirmed fact cites at least one confirmed source.
 *
 * @param request the original request, unchanged, for downstream agents
 * @param project project and feature area from the database
 * @param sources all evidence given to the agent, in prompt order; the only valid reference targets
 * @param promptVersion prompt template version that produced the generated content
 */
public record RequirementContext(AnalysisRequest request, ProjectContext project, List<ContextSource> sources,
		List<ConfirmedFact> confirmedFacts, List<KnowledgeGap> knowledgeGaps, List<Assumption> assumptions,
		List<ClarificationQuestion> clarificationQuestions, String promptVersion) {

	public RequirementContext {
		Objects.requireNonNull(request, "request must not be null");
		Objects.requireNonNull(project, "project must not be null");
		requireText(promptVersion, "promptVersion");
		sources = List.copyOf(sources);
		confirmedFacts = List.copyOf(confirmedFacts);
		knowledgeGaps = List.copyOf(knowledgeGaps);
		assumptions = List.copyOf(assumptions);
		clarificationQuestions = List.copyOf(clarificationQuestions);

		Map<String, ContextSource> sourcesById = new HashMap<>();
		for (ContextSource source : sources) {
			if (sourcesById.put(source.id(), source) != null) {
				throw new IllegalArgumentException("duplicate source id " + source.id());
			}
		}
		Stream<SourceReference> allReferences = Stream.of(
				confirmedFacts.stream().flatMap(fact -> fact.sources().stream()),
				knowledgeGaps.stream().flatMap(gap -> gap.relatedSources().stream()),
				assumptions.stream().flatMap(assumption -> assumption.basedOn().stream()),
				clarificationQuestions.stream().flatMap(question -> question.relatedSources().stream()))
			.flatMap(references -> references);
		allReferences.forEach(reference -> requireKnown(sourcesById, reference));
		for (ConfirmedFact fact : confirmedFacts) {
			boolean backedByConfirmedSource = fact.sources()
				.stream()
				.anyMatch(reference -> sourcesById.get(reference.sourceId()).confirmed());
			if (!backedByConfirmedSource) {
				throw new IllegalArgumentException("fact " + fact.id() + " cites no confirmed source");
			}
		}
	}

	private static void requireKnown(Map<String, ContextSource> sourcesById, SourceReference reference) {
		ContextSource source = sourcesById.get(reference.sourceId());
		if (source == null || source.reference().type() != reference.type()) {
			throw new IllegalArgumentException("unknown source reference " + reference.type() + " "
					+ reference.sourceId());
		}
	}

}
