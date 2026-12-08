package com.reqpilot.reqpilot_ai.agent.analyst;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.reqpilot.reqpilot_ai.agent.Assumption;
import com.reqpilot.reqpilot_ai.agent.BusinessRequirement;
import com.reqpilot.reqpilot_ai.agent.ClarificationQuestion;
import com.reqpilot.reqpilot_ai.agent.ConfirmedFact;
import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.agent.GeneratedAcceptanceCriterion;
import com.reqpilot.reqpilot_ai.agent.GeneratedUserStory;
import com.reqpilot.reqpilot_ai.agent.Grounding;
import com.reqpilot.reqpilot_ai.agent.OutputChecks;
import com.reqpilot.reqpilot_ai.agent.RequirementBasis;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.ScopeBoundary;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import org.jspecify.annotations.Nullable;

/**
 * Validates the raw model answer of the Business Analyst Agent and maps it onto the typed
 * contract. Deterministic rules:
 *
 * <ul>
 * <li>Rejected (the whole answer fails): missing lists or fields, ids not matching
 * {@code BR-001}/{@code US-001}/{@code AC-001} (new assumptions {@code A-n}, new questions
 * {@code Q-n}), duplicate ids, a story or criterion pointing to an unknown parent, a business
 * requirement without story, a story without acceptance criterion, unknown fact, source,
 * assumption or question ids, an unknown basis or scope kind, a generated id equal to the id of an
 * existing requirement.</li>
 * <li>Corrected: an item claimed {@code SOURCE_GROUNDED} that cites no evidence, cites a DRAFT
 * source, relies on an assumption or depends on an open question becomes {@code PROPOSED};
 * unresolved assumptions and questions are never turned into confirmed rules. Leading "As", "I want", "so that", "Given", "When", "Then" are
 * removed from the respective fields.</li>
 * <li>Preserved: all assumptions and clarification questions of the context come first, with
 * their ids; the model can only add new ones.</li>
 * </ul>
 *
 * Violation messages name fields, indexes and validated ids only, never free model text.
 */
final class BusinessAnalystOutputMapper {

	static final int MAX_ITEMS_PER_LIST = 50;

	private static final Pattern ASSUMPTION_ID = Pattern.compile("A-\\d+");

	private static final Pattern QUESTION_ID = Pattern.compile("Q-\\d+");

	record Result(List<BusinessRequirement> businessRequirements, List<GeneratedUserStory> userStories,
			List<GeneratedAcceptanceCriterion> acceptanceCriteria, List<ScopeBoundary> scopeBoundaries,
			List<Assumption> assumptions, List<ClarificationQuestion> clarificationQuestions,
			List<String> unaddressedFactIds, int downgradedItems) {
	}

	sealed interface Mapping {

	}

	record Valid(Result result) implements Mapping {
	}

	record Invalid(List<String> violations) implements Mapping {
	}

	private final Map<String, ContextSource> sourcesById;

	private final Map<String, ConfirmedFact> factsById;

	private final Set<String> assumptionIds = new HashSet<>();

	private final Set<String> questionIds = new HashSet<>();

	private final List<String> factOrder;

	private final OutputChecks checks;

	private int downgradedItems;

	private BusinessAnalystOutputMapper(RequirementContext context) {
		this.sourcesById = context.sources()
			.stream()
			.collect(Collectors.toMap(ContextSource::id, Function.identity()));
		this.factsById = context.confirmedFacts()
			.stream()
			.collect(Collectors.toMap(ConfirmedFact::id, Function.identity()));
		this.checks = new OutputChecks(MAX_ITEMS_PER_LIST, sourcesById.keySet());
		this.factOrder = context.confirmedFacts().stream().map(ConfirmedFact::id).toList();
	}

	static Mapping map(BusinessAnalystResponse response, RequirementContext context) {
		return new BusinessAnalystOutputMapper(context).mapResponse(response, context);
	}

	private Mapping mapResponse(BusinessAnalystResponse response, RequirementContext context) {
		var requirementItems = checks.requireList(response.businessRequirements(), "businessRequirements");
		var storyItems = checks.requireList(response.userStories(), "userStories");
		var criterionItems = checks.requireList(response.acceptanceCriteria(), "acceptanceCriteria");
		var scopeItems = checks.requireList(response.scopeBoundaries(), "scopeBoundaries");
		var newAssumptionItems = checks.optionalList(response.additionalAssumptions(), "additionalAssumptions");
		var newQuestionItems = checks.optionalList(response.additionalQuestions(), "additionalQuestions");
		if (response.businessRequirements() != null && response.businessRequirements().isEmpty()) {
			checks.add("businessRequirements is empty");
		}

		List<Assumption> assumptions = new ArrayList<>(context.assumptions());
		context.assumptions().forEach(assumption -> assumptionIds.add(assumption.id()));
		for (int i = 0; i < newAssumptionItems.size(); i++) {
			String path = "additionalAssumptions[" + i + "]";
			var item = newAssumptionItems.get(i);
			if (checks.requireItem(item, path)) {
				String id = checks.requireId(item.id(), ASSUMPTION_ID, path, assumptionIds);
				String statement = checks.requireText(item.statement(), path + ".statement");
				String rationale = checks.requireText(item.rationale(), path + ".rationale");
				List<SourceReference> basedOn = sources(item.basedOnSourceIds(), path + ".basedOnSourceIds");
				if (id != null && statement != null && rationale != null) {
					assumptions.add(new Assumption(id, statement, rationale, basedOn));
				}
			}
		}

		List<ClarificationQuestion> questions = new ArrayList<>(context.clarificationQuestions());
		context.clarificationQuestions().forEach(question -> questionIds.add(question.id()));
		for (int i = 0; i < newQuestionItems.size(); i++) {
			String path = "additionalQuestions[" + i + "]";
			var item = newQuestionItems.get(i);
			if (checks.requireItem(item, path)) {
				String id = checks.requireId(item.id(), QUESTION_ID, path, questionIds);
				String question = checks.requireText(item.question(), path + ".question");
				String rationale = checks.requireText(item.rationale(), path + ".rationale");
				List<SourceReference> related = sources(item.relatedSourceIds(), path + ".relatedSourceIds");
				if (id != null && question != null && rationale != null) {
					questions.add(new ClarificationQuestion(id, question, rationale, related));
				}
			}
		}

		Set<String> requirementIds = new LinkedHashSet<>();
		List<BusinessRequirement> requirements = new ArrayList<>();
		for (int i = 0; i < requirementItems.size(); i++) {
			String path = "businessRequirements[" + i + "]";
			var item = requirementItems.get(i);
			if (checks.requireItem(item, path)) {
				String id = checks.requireId(item.id(), BusinessRequirement.ID_FORMAT, path, requirementIds);
				String statement = checks.requireText(item.statement(), path + ".statement");
				Grounding grounding = grounding(item.basis(), item.factIds(), item.sourceIds(), item.assumptionIds(),
						item.questionIds(), path);
				if (id != null && statement != null && grounding != null) {
					requirements.add(new BusinessRequirement(id, statement, grounding));
				}
			}
		}

		Set<String> storyIds = new LinkedHashSet<>();
		List<GeneratedUserStory> stories = new ArrayList<>();
		for (int i = 0; i < storyItems.size(); i++) {
			String path = "userStories[" + i + "]";
			var item = storyItems.get(i);
			if (checks.requireItem(item, path)) {
				String id = checks.requireId(item.id(), GeneratedUserStory.ID_FORMAT, path, storyIds);
				String parent = checks.requireParent(item.businessRequirementId(), requirementIds,
						path + ".businessRequirementId");
				String role = OutputChecks.stripKeyword(checks.requireText(item.role(), path + ".role"), "as ");
				String capability = OutputChecks.stripKeyword(checks.requireText(item.capability(), path + ".capability"), "i want ");
				String benefit = OutputChecks.stripKeyword(checks.requireText(item.benefit(), path + ".benefit"), "so that ");
				Grounding grounding = grounding(item.basis(), item.factIds(), item.sourceIds(), item.assumptionIds(),
						item.questionIds(), path);
				if (id != null && parent != null && role != null && capability != null && benefit != null
						&& grounding != null) {
					stories.add(new GeneratedUserStory(id, parent, role, capability, benefit, grounding));
				}
			}
		}

		Set<String> criterionIds = new LinkedHashSet<>();
		List<GeneratedAcceptanceCriterion> criteria = new ArrayList<>();
		for (int i = 0; i < criterionItems.size(); i++) {
			String path = "acceptanceCriteria[" + i + "]";
			var item = criterionItems.get(i);
			if (checks.requireItem(item, path)) {
				String id = checks.requireId(item.id(), GeneratedAcceptanceCriterion.ID_FORMAT, path, criterionIds);
				String parent = checks.requireParent(item.userStoryId(), storyIds, path + ".userStoryId");
				String given = OutputChecks.stripKeyword(checks.requireText(item.given(), path + ".given"), "given ");
				String when = OutputChecks.stripKeyword(checks.requireText(item.when(), path + ".when"), "when ");
				String then = OutputChecks.stripKeyword(checks.requireText(item.then(), path + ".then"), "then ");
				Grounding grounding = grounding(item.basis(), item.factIds(), item.sourceIds(), item.assumptionIds(),
						item.questionIds(), path);
				if (id != null && parent != null && given != null && when != null && then != null
						&& grounding != null) {
					criteria.add(new GeneratedAcceptanceCriterion(id, parent, given, when, then, grounding));
				}
			}
		}

		List<ScopeBoundary> scope = new ArrayList<>();
		for (int i = 0; i < scopeItems.size(); i++) {
			String path = "scopeBoundaries[" + i + "]";
			var item = scopeItems.get(i);
			if (checks.requireItem(item, path)) {
				ScopeBoundary.Kind kind = checks.parseEnum(ScopeBoundary.Kind.class, item.kind(), path + ".kind");
				String description = checks.requireText(item.description(), path + ".description");
				Grounding grounding = grounding(item.basis(), item.factIds(), item.sourceIds(), item.assumptionIds(),
						item.questionIds(), path);
				if (kind != null && description != null && grounding != null) {
					scope.add(new ScopeBoundary(kind, description, grounding));
				}
			}
		}

		Set<String> requirementsWithStories = stories.stream()
			.map(GeneratedUserStory::businessRequirementId)
			.collect(Collectors.toSet());
		requirementIds.stream()
			.filter(id -> !requirementsWithStories.contains(id))
			.forEach(id -> checks.add(id + " has no user story"));
		Set<String> storiesWithCriteria = criteria.stream()
			.map(GeneratedAcceptanceCriterion::userStoryId)
			.collect(Collectors.toSet());
		storyIds.stream()
			.filter(id -> !storiesWithCriteria.contains(id))
			.forEach(id -> checks.add(id + " has no acceptance criterion"));

		if (checks.hasViolations()) {
			return new Invalid(checks.violations());
		}
		Set<String> addressed = new HashSet<>();
		requirements.forEach(item -> addressed.addAll(item.grounding().factIds()));
		stories.forEach(item -> addressed.addAll(item.grounding().factIds()));
		criteria.forEach(item -> addressed.addAll(item.grounding().factIds()));
		scope.forEach(item -> addressed.addAll(item.grounding().factIds()));
		List<String> unaddressed = factOrder.stream().filter(id -> !addressed.contains(id)).toList();
		return new Valid(new Result(requirements, stories, criteria, scope, assumptions, questions, unaddressed,
				downgradedItems));
	}

	/**
	 * Resolves the citations of one item. The item's sources are the sources of its facts (with
	 * their excerpts) followed by its directly cited sources, without duplicates.
	 */
	private @Nullable Grounding grounding(@Nullable String basisValue, @Nullable List<String> factIds,
			@Nullable List<String> sourceIds, @Nullable List<String> itemAssumptionIds,
			@Nullable List<String> itemQuestionIds, String path) {
		int violationsBefore = checks.count();
		RequirementBasis basis = checks.parseEnum(RequirementBasis.class, basisValue, path + ".basis");
		List<String> facts = checks.knownIds(factIds, factsById.keySet(), path + ".factIds");
		List<SourceReference> direct = sources(sourceIds, path + ".sourceIds");
		List<String> assumptions = checks.knownIds(itemAssumptionIds, assumptionIds, path + ".assumptionIds");
		List<String> questions = checks.knownIds(itemQuestionIds, questionIds, path + ".questionIds");
		if (checks.count() > violationsBefore) {
			return null;
		}
		Map<String, SourceReference> sources = new LinkedHashMap<>();
		facts.forEach(id -> factsById.get(id).sources().forEach(ref -> sources.putIfAbsent(ref.sourceId(), ref)));
		direct.forEach(ref -> sources.putIfAbsent(ref.sourceId(), ref));

		boolean citesEvidence = !facts.isEmpty() || !direct.isEmpty();
		boolean citesDraft = direct.stream().anyMatch(ref -> !sourcesById.get(ref.sourceId()).confirmed());
		boolean unresolved = !assumptions.isEmpty() || !questions.isEmpty();
		if (basis == RequirementBasis.SOURCE_GROUNDED && (!citesEvidence || citesDraft || unresolved)) {
			basis = RequirementBasis.PROPOSED;
			downgradedItems++;
		}
		return new Grounding(basis, facts, List.copyOf(sources.values()), assumptions, questions);
	}

	private List<SourceReference> sources(@Nullable List<String> ids, String path) {
		return checks.knownIds(ids, sourcesById.keySet(), path).stream()
			.map(id -> sourcesById.get(id).reference())
			.toList();
	}

}
