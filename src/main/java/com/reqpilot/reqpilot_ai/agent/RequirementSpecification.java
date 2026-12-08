package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;

/**
 * Output of the Business Analyst Agent: a structured, reviewable specification of the requested
 * feature. Everything in it is generated; the existing requirements stay in {@link #context()}.
 *
 * <p>Relationships: business requirement 1─* user story 1─* acceptance criterion, expressed by the
 * child's parent id. Invariants enforced on construction (messages name ids only):
 * <ul>
 * <li>unique ids per item type; every story and criterion points to an existing parent;</li>
 * <li>every business requirement has a story, every story has an acceptance criterion;</li>
 * <li>every fact, source, assumption and question cited exists in the context or the
 * specification; source-grounded items cite only confirmed facts and sources and rely on no
 * assumption or open question;</li>
 * <li>generated ids do not collide with ids of existing requirements;</li>
 * <li>all assumptions and clarification questions of the context are preserved.</li>
 * </ul>
 *
 * @param context the Context Discovery result this specification is based on, unchanged
 * (original request, existing requirements as sources, confirmed facts, gaps)
 * @param assumptions the context's assumptions followed by those added by this agent
 * @param clarificationQuestions the context's questions followed by those added by this agent
 * @param unaddressedFactIds confirmed facts no item refers to; shown for review so that no
 * existing constraint is dropped silently
 * @param promptVersion prompt template version that produced the generated content
 */
public record RequirementSpecification(RequirementContext context, List<BusinessRequirement> businessRequirements,
		List<GeneratedUserStory> userStories, List<GeneratedAcceptanceCriterion> acceptanceCriteria,
		List<ScopeBoundary> scopeBoundaries, List<Assumption> assumptions,
		List<ClarificationQuestion> clarificationQuestions, List<String> unaddressedFactIds, String promptVersion) {

	public RequirementSpecification {
		Objects.requireNonNull(context, "context must not be null");
		requireText(promptVersion, "promptVersion");
		businessRequirements = List.copyOf(businessRequirements);
		userStories = List.copyOf(userStories);
		acceptanceCriteria = List.copyOf(acceptanceCriteria);
		scopeBoundaries = List.copyOf(scopeBoundaries);
		assumptions = List.copyOf(assumptions);
		clarificationQuestions = List.copyOf(clarificationQuestions);
		unaddressedFactIds = List.copyOf(unaddressedFactIds);

		Set<String> requirementIds = uniqueIds(businessRequirements.stream().map(BusinessRequirement::id));
		Set<String> storyIds = uniqueIds(userStories.stream().map(GeneratedUserStory::id));
		Set<String> criterionIds = uniqueIds(acceptanceCriteria.stream().map(GeneratedAcceptanceCriterion::id));
		Set<String> existingIds = context.sources().stream().map(ContextSource::id).collect(Collectors.toSet());
		Stream.of(requirementIds, storyIds, criterionIds)
			.flatMap(Set::stream)
			.forEach(id -> require(!existingIds.contains(id), id + " collides with an existing requirement id"));
		Set<String> assumptionIds = uniqueIds(assumptions.stream().map(Assumption::id));
		Set<String> questionIds = uniqueIds(clarificationQuestions.stream().map(ClarificationQuestion::id));

		for (GeneratedUserStory story : userStories) {
			require(requirementIds.contains(story.businessRequirementId()),
					story.id() + " refers to unknown " + story.businessRequirementId());
		}
		for (GeneratedAcceptanceCriterion criterion : acceptanceCriteria) {
			require(storyIds.contains(criterion.userStoryId()),
					criterion.id() + " refers to unknown " + criterion.userStoryId());
		}
		Set<String> requirementsWithStories = userStories.stream()
			.map(GeneratedUserStory::businessRequirementId)
			.collect(Collectors.toSet());
		requirementIds.forEach(id -> require(requirementsWithStories.contains(id), id + " has no user story"));
		Set<String> storiesWithCriteria = acceptanceCriteria.stream()
			.map(GeneratedAcceptanceCriterion::userStoryId)
			.collect(Collectors.toSet());
		storyIds.forEach(id -> require(storiesWithCriteria.contains(id), id + " has no acceptance criterion"));

		require(Set.copyOf(assumptions).containsAll(context.assumptions()), "assumptions of the context must be preserved");
		require(Set.copyOf(clarificationQuestions).containsAll(context.clarificationQuestions()),
				"clarification questions of the context must be preserved");

		Set<String> factIds = context.confirmedFacts().stream().map(ConfirmedFact::id).collect(Collectors.toSet());
		Map<String, ContextSource> sourcesById = context.sources()
			.stream()
			.collect(Collectors.toMap(ContextSource::id, Function.identity()));
		Stream.of(businessRequirements.stream().map(item -> Map.entry(item.id(), item.grounding())),
				userStories.stream().map(item -> Map.entry(item.id(), item.grounding())),
				acceptanceCriteria.stream().map(item -> Map.entry(item.id(), item.grounding())),
				scopeBoundaries.stream().map(item -> Map.entry("scope", item.grounding())))
			.flatMap(Function.identity())
			.forEach(entry -> checkGrounding(entry.getKey(), entry.getValue(), factIds, sourcesById, assumptionIds,
					questionIds));
		require(factIds.containsAll(unaddressedFactIds), "unaddressedFactIds contains an unknown fact");
	}

	/** Stories implementing the given business requirement, in specification order. */
	public List<GeneratedUserStory> storiesOf(String businessRequirementId) {
		return userStories.stream().filter(story -> story.businessRequirementId().equals(businessRequirementId)).toList();
	}

	/** Acceptance criteria of the given story, in specification order. */
	public List<GeneratedAcceptanceCriterion> criteriaOf(String userStoryId) {
		return acceptanceCriteria.stream().filter(criterion -> criterion.userStoryId().equals(userStoryId)).toList();
	}

	/**
	 * Open questions the given acceptance criterion depends on: its own, then those of its user
	 * story and business requirement (a criterion inherits its parents' undecided rules). Empty for
	 * an unknown id.
	 */
	public List<String> openQuestionsOf(String acceptanceCriterionId) {
		Set<String> questions = new LinkedHashSet<>();
		acceptanceCriteria.stream().filter(criterion -> criterion.id().equals(acceptanceCriterionId)).forEach(criterion -> {
			questions.addAll(criterion.grounding().questionIds());
			userStories.stream().filter(story -> story.id().equals(criterion.userStoryId())).forEach(story -> {
				questions.addAll(story.grounding().questionIds());
				businessRequirements.stream()
					.filter(requirement -> requirement.id().equals(story.businessRequirementId()))
					.forEach(requirement -> questions.addAll(requirement.grounding().questionIds()));
			});
		});
		return List.copyOf(questions);
	}

	private static void checkGrounding(String itemId, Grounding grounding, Set<String> factIds,
			Map<String, ContextSource> sourcesById, Set<String> assumptionIds, Set<String> questionIds) {
		grounding.factIds().forEach(id -> require(factIds.contains(id), itemId + " cites unknown fact " + id));
		grounding.assumptionIds()
			.forEach(id -> require(assumptionIds.contains(id), itemId + " relies on unknown assumption " + id));
		grounding.questionIds()
			.forEach(id -> require(questionIds.contains(id), itemId + " depends on unknown question " + id));
		for (SourceReference reference : grounding.sources()) {
			ContextSource source = sourcesById.get(reference.sourceId());
			require(source != null && source.reference().type() == reference.type(),
					itemId + " cites unknown source " + reference.sourceId());
		}
		if (grounding.isSourceGrounded()) {
			// Sources of cited facts are confirmed by construction; every other source must be too.
			boolean onlyConfirmed = grounding.sources()
				.stream()
				.allMatch(reference -> sourcesById.get(reference.sourceId()).confirmed());
			require(onlyConfirmed, itemId + " is source-grounded but cites a DRAFT source");
		}
	}

	private static Set<String> uniqueIds(Stream<String> ids) {
		Set<String> unique = new HashSet<>();
		ids.forEach(id -> require(unique.add(id), "duplicate id " + id));
		return unique;
	}

	private static void require(boolean condition, String message) {
		if (!condition) {
			throw new IllegalArgumentException(message);
		}
	}

}
