package com.reqpilot.reqpilot_ai.report.quality;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.reqpilot.reqpilot_ai.agent.Assumption;
import com.reqpilot.reqpilot_ai.agent.BlockedCriterion;
import com.reqpilot.reqpilot_ai.agent.ClarificationQuestion;
import com.reqpilot.reqpilot_ai.agent.ConfirmedFact;
import com.reqpilot.reqpilot_ai.agent.EdgeCase;
import com.reqpilot.reqpilot_ai.agent.KnowledgeGap;
import com.reqpilot.reqpilot_ai.agent.QualityIssue;
import com.reqpilot.reqpilot_ai.agent.ReviewQuestion;
import com.reqpilot.reqpilot_ai.agent.TechnicalQuestion;
import com.reqpilot.reqpilot_ai.agent.TechnicalRisk;
import com.reqpilot.reqpilot_ai.report.EngineeringReport;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.AcceptanceCriterion;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.BusinessRequirement;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.Grounding;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.TestScenario;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.UserStory;
import com.reqpilot.reqpilot_ai.report.quality.ValidationIssue.Code;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import org.jspecify.annotations.Nullable;

/**
 * Deterministic checks of a report, independent of any LLM: required fields, unique ids,
 * requirement → story → criterion → scenario relationships, existence of every referenced item and
 * source, verbatim support of confirmed facts, test coverage of testable criteria, blocked criteria
 * kept undecided, and the references of the Quality Reviewer's findings.
 *
 * <p>Reference checks prove that a cited item exists, never that it supports the content: semantic
 * correctness is left to the Quality Reviewer and to human review. All issues are returned; none
 * stops the checks. The result depends only on the content, so it is reproducible.
 */
public final class ReportValidator {

	private final ReportContent content;

	private final List<ValidationIssue> issues = new ArrayList<>();

	/** Source id to source; text and title are what an excerpt may be quoted from. */
	private final Map<String, Source> sources = new LinkedHashMap<>();

	private record Source(boolean confirmed, List<String> quotableTexts) {
	}

	private ReportValidator(ReportContent content) {
		this.content = content;
		for (EngineeringReport.ExistingRequirement requirement : content.sourceContext().existingRequirements()) {
			sources.putIfAbsent(requirement.id(),
					new Source("CONFIRMED".equals(requirement.status()), texts(requirement.title(), requirement.text())));
		}
		for (EngineeringReport.AdditionalSource source : content.sourceContext().additionalSources()) {
			sources.putIfAbsent(source.id(), new Source(source.confirmed(), texts(source.title(), source.text())));
		}
	}

	public static List<ValidationIssue> validate(ReportContent content) {
		var validator = new ReportValidator(content);
		validator.requiredFields();
		validator.uniqueIds();
		validator.relationships();
		validator.references();
		validator.confirmedFacts();
		validator.coverage();
		validator.reviewReferences();
		return List.copyOf(validator.issues);
	}

	/**
	 * Ids of every generated item a review may refer to, in report order: facts, gaps,
	 * assumptions, business questions, requirements, stories, criteria, scenarios, risks, edge
	 * cases, technical questions. Existing requirements and document chunks are sources.
	 */
	public static List<String> artifactIds(ReportContent content) {
		var generated = content.generatedRequirements();
		var tests = content.testSpecification();
		var open = content.openItems();
		return Stream.of(content.sourceContext().confirmedFacts().stream().map(ConfirmedFact::id),
				open.knowledgeGaps().stream().map(KnowledgeGap::id), open.assumptions().stream().map(Assumption::id),
				open.clarificationQuestions().stream().map(ClarificationQuestion::id),
				generated.businessRequirements().stream().map(BusinessRequirement::id),
				generated.userStories().stream().map(UserStory::id),
				generated.acceptanceCriteria().stream().map(AcceptanceCriterion::id),
				tests.testScenarios().stream().map(TestScenario::id), tests.technicalRisks().stream().map(TechnicalRisk::id),
				tests.edgeCases().stream().map(EdgeCase::id), open.technicalQuestions().stream().map(TechnicalQuestion::id))
			.flatMap(Function.identity())
			.filter(Objects::nonNull)
			.toList();
	}

	private void requiredFields() {
		var generated = content.generatedRequirements();
		for (int i = 0; i < generated.businessRequirements().size(); i++) {
			BusinessRequirement item = generated.businessRequirements().get(i);
			String owner = owner(item.id(), "businessRequirements", i);
			require(item.id(), owner, "id");
			require(item.statement(), owner, "statement");
			requireGrounding(item.grounding(), owner);
		}
		for (int i = 0; i < generated.userStories().size(); i++) {
			UserStory item = generated.userStories().get(i);
			String owner = owner(item.id(), "userStories", i);
			require(item.id(), owner, "id");
			require(item.businessRequirementId(), owner, "businessRequirementId");
			require(item.text(), owner, "text");
			requireGrounding(item.grounding(), owner);
		}
		for (int i = 0; i < generated.acceptanceCriteria().size(); i++) {
			AcceptanceCriterion item = generated.acceptanceCriteria().get(i);
			String owner = owner(item.id(), "acceptanceCriteria", i);
			require(item.id(), owner, "id");
			require(item.userStoryId(), owner, "userStoryId");
			require(item.given(), owner, "given");
			require(item.when(), owner, "when");
			require(item.then(), owner, "then");
			requireGrounding(item.grounding(), owner);
		}
		for (int i = 0; i < content.testSpecification().testScenarios().size(); i++) {
			TestScenario item = content.testSpecification().testScenarios().get(i);
			String owner = owner(item.id(), "testScenarios", i);
			require(item.id(), owner, "id");
			require(item.acceptanceCriterionId(), owner, "acceptanceCriterionId");
			require(item.type(), owner, "type");
			require(item.title(), owner, "title");
			require(item.given(), owner, "given");
			require(item.when(), owner, "when");
			require(item.then(), owner, "then");
		}
		var review = content.qualityReview();
		for (int i = 0; i < review.issues().size(); i++) {
			QualityIssue issue = review.issues().get(i);
			require(issue.id(), owner(issue.id(), "qualityReview.issues", i), "id");
		}
	}

	private void requireGrounding(@Nullable Grounding grounding, String owner) {
		if (grounding == null) {
			missing(owner, "grounding");
		}
		else {
			require(grounding.basis(), owner, "grounding.basis");
		}
	}

	private void uniqueIds() {
		Map<String, Integer> counts = new LinkedHashMap<>();
		Stream.concat(artifactIds(content).stream(), reviewIds().stream())
			.forEach(id -> counts.merge(id, 1, Integer::sum));
		counts.forEach((id, count) -> {
			if (count > 1) {
				add(Code.DUPLICATE_ID, List.of(id), "id " + id + " is used by " + count + " items");
			}
			if (sources.containsKey(id)) {
				add(Code.DUPLICATE_ID, List.of(id), "id " + id + " is also the id of an existing source");
			}
		});
	}

	private void relationships() {
		var generated = content.generatedRequirements();
		if (generated.acceptanceCriteria().isEmpty()) {
			add(Code.NO_ACCEPTANCE_CRITERIA, List.of(), "the report has no acceptance criteria");
		}
		Set<String> requirementIds = ids(generated.businessRequirements().stream().map(BusinessRequirement::id));
		Set<String> storyIds = ids(generated.userStories().stream().map(UserStory::id));
		Set<String> criterionIds = criterionIds();
		for (UserStory story : generated.userStories()) {
			if (story.businessRequirementId() != null && !requirementIds.contains(story.businessRequirementId())) {
				add(Code.UNKNOWN_PARENT, List.of(story.id()),
						story.id() + " refers to unknown business requirement " + story.businessRequirementId());
			}
		}
		Set<String> requirementsWithStories = ids(generated.userStories().stream().map(UserStory::businessRequirementId));
		requirementIds.stream()
			.filter(id -> !requirementsWithStories.contains(id))
			.forEach(id -> add(Code.REQUIREMENT_WITHOUT_STORY, List.of(id), id + " has no user story"));
		for (AcceptanceCriterion criterion : generated.acceptanceCriteria()) {
			if (criterion.userStoryId() != null && !storyIds.contains(criterion.userStoryId())) {
				add(Code.UNKNOWN_PARENT, List.of(criterion.id()),
						criterion.id() + " refers to unknown user story " + criterion.userStoryId());
			}
		}
		Set<String> storiesWithCriteria = ids(generated.acceptanceCriteria().stream().map(AcceptanceCriterion::userStoryId));
		storyIds.stream()
			.filter(id -> !storiesWithCriteria.contains(id))
			.forEach(id -> add(Code.STORY_WITHOUT_CRITERION, List.of(id), id + " has no acceptance criterion"));
		for (TestScenario scenario : content.testSpecification().testScenarios()) {
			if (scenario.acceptanceCriterionId() != null && !criterionIds.contains(scenario.acceptanceCriterionId())) {
				add(Code.UNKNOWN_PARENT, List.of(scenario.id()),
						scenario.id() + " refers to unknown acceptance criterion " + scenario.acceptanceCriterionId());
			}
		}
	}

	private void references() {
		var generated = content.generatedRequirements();
		var open = content.openItems();
		Set<String> factIds = ids(content.sourceContext().confirmedFacts().stream().map(ConfirmedFact::id));
		Set<String> assumptionIds = ids(open.assumptions().stream().map(Assumption::id));
		Set<String> businessQuestionIds = ids(open.clarificationQuestions().stream().map(ClarificationQuestion::id));
		Set<String> questionIds = openQuestionIds();
		Set<String> criterionIds = criterionIds();
		Set<String> scenarioIds = ids(content.testSpecification().testScenarios().stream().map(TestScenario::id));

		generated.businessRequirements().forEach(item -> grounding(item.id(), item.grounding(), factIds, assumptionIds,
				businessQuestionIds));
		generated.userStories().forEach(item -> grounding(item.id(), item.grounding(), factIds, assumptionIds,
				businessQuestionIds));
		generated.acceptanceCriteria().forEach(item -> grounding(item.id(), item.grounding(), factIds, assumptionIds,
				businessQuestionIds));
		for (int i = 0; i < generated.scopeBoundaries().size(); i++) {
			grounding("scopeBoundaries[" + i + "]", generated.scopeBoundaries().get(i).grounding(), factIds,
					assumptionIds, businessQuestionIds);
		}
		for (BlockedCriterion blocked : open.blockedCriteria()) {
			known(blocked.acceptanceCriterionId(), criterionIds, "blocked criterion");
			blocked.questionIds().forEach(id -> known(id, questionIds, "blocked " + blocked.acceptanceCriterionId()));
		}
		for (TestScenario scenario : content.testSpecification().testScenarios()) {
			scenario.pendingQuestionIds().forEach(id -> known(id, questionIds, scenario.id()));
		}
		for (TechnicalRisk risk : content.testSpecification().technicalRisks()) {
			risk.relatedCriterionIds().forEach(id -> known(id, criterionIds, risk.id()));
			risk.questionIds().forEach(id -> known(id, questionIds, risk.id()));
		}
		for (EdgeCase edgeCase : content.testSpecification().edgeCases()) {
			edgeCase.relatedCriterionIds().forEach(id -> known(id, criterionIds, edgeCase.id()));
			edgeCase.scenarioIds().forEach(id -> known(id, scenarioIds, edgeCase.id()));
		}
		for (TechnicalQuestion question : open.technicalQuestions()) {
			question.relatedCriterionIds().forEach(id -> known(id, criterionIds, question.id()));
		}
		open.clarificationQuestions().forEach(question -> sources(question.id(), question.relatedSources()));
		open.assumptions().forEach(assumption -> sources(assumption.id(), assumption.basedOn()));
		open.knowledgeGaps().forEach(gap -> sources(gap.id(), gap.relatedSources()));
		open.unaddressedFactIds().forEach(id -> known(id, factIds, "unaddressedFactIds"));
	}

	private void grounding(@Nullable String owner, @Nullable Grounding grounding, Set<String> factIds,
			Set<String> assumptionIds, Set<String> questionIds) {
		if (owner == null || grounding == null) {
			return;
		}
		grounding.factIds().forEach(id -> known(id, factIds, owner));
		grounding.assumptionIds().forEach(id -> known(id, assumptionIds, owner));
		grounding.questionIds().forEach(id -> known(id, questionIds, owner));
		sources(owner, grounding.sources());
		if ("SOURCE_GROUNDED".equals(grounding.basis())) {
			if (grounding.factIds().isEmpty() && grounding.sources().isEmpty()) {
				add(Code.GROUNDED_WITHOUT_EVIDENCE, List.of(owner), owner + " is source-grounded but cites no fact or source");
			}
			boolean citesUnconfirmed = grounding.sources()
				.stream()
				.map(reference -> sources.get(reference.sourceId()))
				.anyMatch(source -> source != null && !source.confirmed());
			if (citesUnconfirmed) {
				add(Code.GROUNDED_WITHOUT_EVIDENCE, List.of(owner), owner + " is source-grounded but cites a DRAFT source");
			}
			if (!grounding.assumptionIds().isEmpty() || !grounding.questionIds().isEmpty()) {
				add(Code.GROUNDED_WITHOUT_EVIDENCE, List.of(owner),
						owner + " is source-grounded but relies on assumptions or open questions");
			}
		}
	}

	/** A confirmed fact needs a verbatim excerpt of a confirmed source; existence alone is not enough. */
	private void confirmedFacts() {
		for (ConfirmedFact fact : content.sourceContext().confirmedFacts()) {
			sources(fact.id(), fact.sources());
			boolean supported = fact.sources().stream().anyMatch(reference -> {
				Source source = sources.get(reference.sourceId());
				return source != null && source.confirmed() && reference.excerpt() != null
						&& source.quotableTexts().stream().anyMatch(text -> text.contains(reference.excerpt()));
			});
			if (!supported) {
				add(Code.UNSUPPORTED_CONFIRMED_FACT, List.of(fact.id()),
						fact.id() + " has no verbatim excerpt from a confirmed source");
			}
		}
	}

	private void coverage() {
		Map<String, BlockedCriterion> blocked = blockedCriteria();
		Map<String, List<TestScenario>> scenarios = content.testSpecification()
			.testScenarios()
			.stream()
			.filter(scenario -> scenario.acceptanceCriterionId() != null)
			.collect(Collectors.groupingBy(TestScenario::acceptanceCriterionId));
		for (AcceptanceCriterion criterion : content.generatedRequirements().acceptanceCriteria()) {
			if (criterion.id() == null) {
				continue;
			}
			List<TestScenario> tests = scenarios.getOrDefault(criterion.id(), List.of());
			BlockedCriterion block = blocked.get(criterion.id());
			if (block == null && tests.isEmpty()) {
				add(Code.MISSING_TEST_COVERAGE, List.of(criterion.id()),
						criterion.id() + " is testable but has no test scenario");
			}
			if (block != null) {
				tests.stream()
					.filter(scenario -> !Set.copyOf(scenario.pendingQuestionIds()).containsAll(block.questionIds()))
					.forEach(scenario -> add(Code.UNDECIDED_RESULT_NOT_PENDING, List.of(scenario.id(), criterion.id()),
							scenario.id() + " tests blocked " + criterion.id()
									+ " but is not pending on all blocking questions " + block.questionIds()));
			}
		}
	}

	private void reviewReferences() {
		var review = content.qualityReview();
		if (review.status() != EngineeringReport.ReviewStatus.COMPLETED) {
			return;
		}
		Set<String> artifacts = Set.copyOf(artifactIds(content));
		Set<String> questions = new HashSet<>(openQuestionIds());
		review.unresolvedQuestions().forEach(question -> questions.add(question.id()));
		for (QualityIssue issue : review.issues()) {
			issue.affectedArtifactIds().stream().filter(id -> !artifacts.contains(id)).forEach(
					id -> add(Code.INVALID_REVIEW_REFERENCE, List.of(), issue.id() + " refers to unknown artifact " + id));
			issue.questionIds().stream().filter(id -> !questions.contains(id)).forEach(
					id -> add(Code.INVALID_REVIEW_REFERENCE, List.of(), issue.id() + " refers to unknown question " + id));
			issue.supportingSources().stream().map(SourceReference::sourceId).filter(id -> !sources.containsKey(id))
				.forEach(id -> add(Code.INVALID_REVIEW_REFERENCE, List.of(), issue.id() + " cites unknown source " + id));
		}
		for (ReviewQuestion question : review.unresolvedQuestions()) {
			question.relatedArtifactIds().stream().filter(id -> !artifacts.contains(id)).forEach(id -> add(
					Code.INVALID_REVIEW_REFERENCE, List.of(), question.id() + " refers to unknown artifact " + id));
		}
	}

	private Set<String> criterionIds() {
		return ids(content.generatedRequirements().acceptanceCriteria().stream().map(AcceptanceCriterion::id));
	}

	/** Open business ({@code Q-n}) and technical ({@code TQ-nnn}) questions. */
	private Set<String> openQuestionIds() {
		return ids(Stream.concat(content.openItems().clarificationQuestions().stream().map(ClarificationQuestion::id),
				content.openItems().technicalQuestions().stream().map(TechnicalQuestion::id)));
	}

	private Map<String, BlockedCriterion> blockedCriteria() {
		Map<String, BlockedCriterion> blocked = new HashMap<>();
		content.openItems().blockedCriteria().forEach(block -> blocked.putIfAbsent(block.acceptanceCriterionId(), block));
		return blocked;
	}

	private List<String> reviewIds() {
		var review = content.qualityReview();
		return Stream.concat(review.issues().stream().map(QualityIssue::id),
				review.unresolvedQuestions().stream().map(ReviewQuestion::id))
			.filter(Objects::nonNull)
			.toList();
	}

	private void sources(String owner, List<SourceReference> references) {
		references.stream()
			.map(SourceReference::sourceId)
			.filter(id -> !sources.containsKey(id))
			.distinct()
			.forEach(id -> add(Code.UNKNOWN_SOURCE, List.of(owner), owner + " cites unknown source " + id));
	}

	private void known(@Nullable String id, Set<String> known, String owner) {
		if (id != null && !known.contains(id)) {
			add(Code.UNKNOWN_REFERENCE, List.of(owner), owner + " refers to unknown " + id);
		}
	}

	private void require(@Nullable Object value, String owner, String field) {
		if (value == null || value instanceof String text && text.isBlank()) {
			missing(owner, field);
		}
	}

	private void missing(String owner, String field) {
		add(Code.REQUIRED_FIELD_MISSING, List.of(), owner + " has no " + field);
	}

	private void add(Code code, List<String> artifactIds, String message) {
		issues.add(ValidationIssue.deterministic(code, artifactIds, message));
	}

	private static String owner(@Nullable String id, String list, int index) {
		return id == null || id.isBlank() ? list + "[" + index + "]" : id;
	}

	private static Set<String> ids(Stream<String> ids) {
		return ids.filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
	}

	private static List<String> texts(@Nullable String title, @Nullable String text) {
		List<String> texts = new ArrayList<>(2);
		if (title != null) {
			texts.add(title);
		}
		if (text != null) {
			texts.add(text);
		}
		return texts;
	}

}
