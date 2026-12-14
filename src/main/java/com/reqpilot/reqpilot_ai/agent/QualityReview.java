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
 * Output of the Quality Reviewer Agent: findings about a {@link TechnicalSpecification}, which is
 * kept unchanged. The reviewer reports; it never rewrites, adds or renumbers requirements,
 * criteria or scenarios. It is a semantic assessment and not the authority for the report status.
 *
 * <p>Invariants enforced on construction (messages name ids only):
 * <ul>
 * <li>unique issue and question ids, none equal to the id of an existing requirement;</li>
 * <li>every affected artifact id is one of {@link #artifactIds(TechnicalSpecification)};</li>
 * <li>every supporting source is a source of the context, with the same type;</li>
 * <li>every question id is an open business, technical or reviewer question.</li>
 * </ul>
 *
 * @param technicalSpecification the reviewed result, unchanged (contains the requirement
 * specification and the context)
 * @param issues findings, most important first as answered by the model
 * @param unresolvedQuestions new business questions raised by the reviewer
 * @param promptVersion prompt template version that produced the review
 */
public record QualityReview(TechnicalSpecification technicalSpecification, List<QualityIssue> issues,
		List<ReviewQuestion> unresolvedQuestions, String promptVersion) {

	public QualityReview {
		Objects.requireNonNull(technicalSpecification, "technicalSpecification must not be null");
		requireText(promptVersion, "promptVersion");
		issues = List.copyOf(issues);
		unresolvedQuestions = List.copyOf(unresolvedQuestions);

		RequirementContext context = technicalSpecification.specification().context();
		Map<String, ContextSource> sources = context.sources()
			.stream()
			.collect(Collectors.toMap(ContextSource::id, Function.identity()));
		Set<String> ids = new HashSet<>();
		Stream.concat(issues.stream().map(QualityIssue::id), unresolvedQuestions.stream().map(ReviewQuestion::id))
			.forEach(id -> {
				require(ids.add(id), "duplicate id " + id);
				require(!sources.containsKey(id), id + " collides with an existing requirement id");
			});

		Set<String> artifacts = artifactIds(technicalSpecification);
		Set<String> questions = new HashSet<>(openQuestionIds(technicalSpecification));
		unresolvedQuestions.forEach(question -> questions.add(question.id()));
		for (ReviewQuestion question : unresolvedQuestions) {
			requireKnown(question.relatedArtifactIds(), artifacts, question.id());
		}
		for (QualityIssue issue : issues) {
			requireKnown(issue.affectedArtifactIds(), artifacts, issue.id());
			requireKnown(issue.questionIds(), questions, issue.id());
			for (SourceReference reference : issue.supportingSources()) {
				ContextSource source = sources.get(reference.sourceId());
				require(source != null && source.reference().type() == reference.type(),
						issue.id() + " cites unknown source " + reference.sourceId());
			}
		}
	}

	/**
	 * Ids of everything the analysis generated and a review may refer to, in report order: confirmed
	 * facts, knowledge gaps, assumptions, business questions, business requirements, user stories,
	 * acceptance criteria, test scenarios, technical risks, edge cases, technical questions.
	 * Existing requirements and document chunks are sources, not artifacts.
	 */
	public static Set<String> artifactIds(TechnicalSpecification technical) {
		RequirementSpecification specification = technical.specification();
		RequirementContext context = specification.context();
		Set<String> ids = new LinkedHashSet<>();
		context.confirmedFacts().forEach(fact -> ids.add(fact.id()));
		context.knowledgeGaps().forEach(gap -> ids.add(gap.id()));
		specification.assumptions().forEach(assumption -> ids.add(assumption.id()));
		specification.clarificationQuestions().forEach(question -> ids.add(question.id()));
		specification.businessRequirements().forEach(requirement -> ids.add(requirement.id()));
		specification.userStories().forEach(story -> ids.add(story.id()));
		specification.acceptanceCriteria().forEach(criterion -> ids.add(criterion.id()));
		technical.testScenarios().forEach(scenario -> ids.add(scenario.id()));
		technical.risks().forEach(risk -> ids.add(risk.id()));
		technical.edgeCases().forEach(edgeCase -> ids.add(edgeCase.id()));
		technical.technicalQuestions().forEach(question -> ids.add(question.id()));
		return ids;
	}

	/** Open business ({@code Q-n}) and technical ({@code TQ-nnn}) questions of the analysis. */
	public static Set<String> openQuestionIds(TechnicalSpecification technical) {
		Set<String> ids = new LinkedHashSet<>();
		technical.specification().clarificationQuestions().forEach(question -> ids.add(question.id()));
		technical.technicalQuestions().forEach(question -> ids.add(question.id()));
		return ids;
	}

	/** Issues concerning the given artifact, in review order. */
	public List<QualityIssue> issuesOf(String artifactId) {
		return issues.stream().filter(issue -> issue.affectedArtifactIds().contains(artifactId)).toList();
	}

	public long count(QualityIssue.Severity severity) {
		return issues.stream().filter(issue -> issue.severity() == severity).count();
	}

	public long count(QualityIssue.Kind kind) {
		return issues.stream().filter(issue -> issue.kind() == kind).count();
	}

	private static void requireKnown(List<String> ids, Set<String> known, String owner) {
		ids.forEach(id -> require(known.contains(id), owner + " refers to unknown " + id));
	}

	private static void require(boolean condition, String message) {
		if (!condition) {
			throw new IllegalArgumentException(message);
		}
	}

}
