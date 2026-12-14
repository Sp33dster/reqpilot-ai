package com.reqpilot.reqpilot_ai.agent.review;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.agent.OutputChecks;
import com.reqpilot.reqpilot_ai.agent.QualityDimension;
import com.reqpilot.reqpilot_ai.agent.QualityIssue;
import com.reqpilot.reqpilot_ai.agent.QualityReview;
import com.reqpilot.reqpilot_ai.agent.ReviewQuestion;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import org.jspecify.annotations.Nullable;

/**
 * Validates the raw model answer of the Quality Reviewer Agent and maps it onto the typed
 * contract. Any violation rejects the whole answer:
 *
 * <ul>
 * <li>missing {@code issues} list or fields; unknown dimension, severity or kind;</li>
 * <li>ids not matching {@code QI-001} / {@code RQ-001}, duplicated or equal to an existing
 * requirement id;</li>
 * <li>references that do not resolve: affected artifacts must be ids the analysis generated
 * ({@link QualityReview#artifactIds}), supporting sources must be sources given to the agents,
 * questions must be open business, technical or reviewer questions;</li>
 * <li>an {@code ARTIFACT_DEFECT} without affected artifact, a {@code BUSINESS_CLARIFICATION}
 * without question;</li>
 * <li>explanations, actions and questions longer than {@value #MAX_TEXT_LENGTH} characters: the
 * reviewer comments, it does not rewrite the specification.</li>
 * </ul>
 *
 * Source references are resolved by Java (type from the source, no excerpt). Violation messages
 * name fields, indexes and validated ids only, never free model text.
 */
final class QualityReviewOutputMapper {

	static final int MAX_ITEMS_PER_LIST = 50;

	static final int MAX_TEXT_LENGTH = 1_500;

	record Result(List<QualityIssue> issues, List<ReviewQuestion> unresolvedQuestions) {
	}

	sealed interface Mapping {

	}

	record Valid(Result result) implements Mapping {
	}

	record Invalid(List<String> violations) implements Mapping {
	}

	private final Set<String> artifactIds;

	private final Set<String> questionIds;

	private final Map<String, ContextSource> sources;

	private final OutputChecks checks;

	private QualityReviewOutputMapper(TechnicalSpecification technical) {
		this.artifactIds = QualityReview.artifactIds(technical);
		this.questionIds = new HashSet<>(QualityReview.openQuestionIds(technical));
		this.sources = technical.specification()
			.context()
			.sources()
			.stream()
			.collect(Collectors.toMap(ContextSource::id, Function.identity()));
		this.checks = new OutputChecks(MAX_ITEMS_PER_LIST, sources.keySet());
	}

	static Mapping map(QualityReviewResponse response, TechnicalSpecification technical) {
		return new QualityReviewOutputMapper(technical).mapResponse(response);
	}

	private Mapping mapResponse(QualityReviewResponse response) {
		var issueItems = checks.requireList(response.issues(), "issues");
		var questionItems = checks.optionalList(response.unresolvedQuestions(), "unresolvedQuestions");
		Set<String> ids = new HashSet<>();
		List<ReviewQuestion> questions = mapQuestions(questionItems, ids);
		List<QualityIssue> issues = mapIssues(issueItems, ids);
		if (checks.hasViolations()) {
			return new Invalid(checks.violations());
		}
		return new Valid(new Result(issues, questions));
	}

	private List<ReviewQuestion> mapQuestions(List<QualityReviewResponse.Question> items, Set<String> ids) {
		List<ReviewQuestion> questions = new ArrayList<>();
		for (int i = 0; i < items.size(); i++) {
			String path = "unresolvedQuestions[" + i + "]";
			var item = items.get(i);
			if (!checks.requireItem(item, path)) {
				continue;
			}
			int violationsBefore = checks.count();
			String id = checks.requireId(item.id(), ReviewQuestion.ID_FORMAT, path, ids);
			String question = boundedText(item.question(), path + ".question");
			String rationale = boundedText(item.rationale(), path + ".rationale");
			List<String> related = checks.knownIds(item.relatedArtifactIds(), artifactIds,
					path + ".relatedArtifactIds");
			if (checks.count() == violationsBefore) {
				questions.add(new ReviewQuestion(id, question, rationale, related));
				questionIds.add(id);
			}
		}
		return questions;
	}

	private List<QualityIssue> mapIssues(List<QualityReviewResponse.Issue> items, Set<String> ids) {
		List<QualityIssue> issues = new ArrayList<>();
		for (int i = 0; i < items.size(); i++) {
			String path = "issues[" + i + "]";
			var item = items.get(i);
			if (!checks.requireItem(item, path)) {
				continue;
			}
			int violationsBefore = checks.count();
			String id = checks.requireId(item.id(), QualityIssue.ID_FORMAT, path, ids);
			QualityDimension dimension = checks.parseEnum(QualityDimension.class, item.dimension(), path + ".dimension");
			QualityIssue.Severity severity = checks.parseEnum(QualityIssue.Severity.class, item.severity(),
					path + ".severity");
			QualityIssue.Kind kind = checks.parseEnum(QualityIssue.Kind.class, item.kind(), path + ".kind");
			List<String> affected = checks.knownIds(item.affectedArtifactIds(), artifactIds,
					path + ".affectedArtifactIds");
			List<SourceReference> supporting = supportingSources(item.supportingSourceIds(),
					path + ".supportingSourceIds");
			List<String> questions = checks.knownIds(item.questionIds(), questionIds, path + ".questionIds");
			String explanation = boundedText(item.explanation(), path + ".explanation");
			String action = boundedText(item.recommendedAction(), path + ".recommendedAction");
			if (kind == QualityIssue.Kind.ARTIFACT_DEFECT && affected.isEmpty()) {
				checks.add(path + ".affectedArtifactIds is empty, an ARTIFACT_DEFECT must name the defective items");
			}
			if (kind == QualityIssue.Kind.BUSINESS_CLARIFICATION && questions.isEmpty()) {
				checks.add(path + ".questionIds is empty, a BUSINESS_CLARIFICATION must name the open questions");
			}
			if (checks.count() == violationsBefore) {
				issues.add(new QualityIssue(id, dimension, severity, kind, affected, supporting, questions,
						explanation, action));
			}
		}
		return issues;
	}

	/** Resolves source ids to references (type from the source, no excerpt); order kept, duplicates dropped. */
	private List<SourceReference> supportingSources(@Nullable List<String> ids, String path) {
		if (ids == null) {
			return List.of();
		}
		Map<String, SourceReference> references = new LinkedHashMap<>();
		for (int i = 0; i < ids.size(); i++) {
			String id = ids.get(i) == null ? null : ids.get(i).strip();
			ContextSource source = id == null ? null : sources.get(id);
			if (source == null) {
				checks.add(path + "[" + i + "] is not a known source id");
			}
			else {
				references.putIfAbsent(id, new SourceReference(source.reference().type(), id, null));
			}
		}
		return List.copyOf(references.values());
	}

	private @Nullable String boundedText(@Nullable String value, String path) {
		String text = checks.requireText(value, path);
		if (text != null && text.length() > MAX_TEXT_LENGTH) {
			checks.add(path + " is longer than " + MAX_TEXT_LENGTH + " characters");
			return null;
		}
		return text;
	}

}
