package com.reqpilot.reqpilot_ai.report.quality;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.reqpilot.reqpilot_ai.agent.BlockedCriterion;
import com.reqpilot.reqpilot_ai.agent.ClarificationQuestion;
import com.reqpilot.reqpilot_ai.agent.QualityIssue;
import com.reqpilot.reqpilot_ai.agent.ReviewQuestion;
import com.reqpilot.reqpilot_ai.agent.TechnicalQuestion;
import com.reqpilot.reqpilot_ai.report.EngineeringReport;
import com.reqpilot.reqpilot_ai.report.quality.ValidationIssue.Code;
import com.reqpilot.reqpilot_ai.report.quality.ValidationIssue.Origin;

/**
 * The report quality gate: combines the deterministic checks ({@link ReportValidator}) with the
 * semantic findings of the Quality Reviewer, lists every open question, builds the traceability
 * matrix and lets {@link ReportStatusResolver} decide the status. All issues are returned, also
 * those of lower precedence than the one that decides the status.
 *
 * <p>Review findings count as follows: CRITICAL or MAJOR artifact defects require a revision,
 * CRITICAL or MAJOR business clarifications need a business decision, MINOR findings are advisory.
 * A missing review is no artifact defect, but the semantic gate was not passed: clarification
 * needed (run the analysis again), never ready for review. Reference checks never prove semantic correctness; every status needs human review.
 */
public final class ReportQualityGate {

	public static final String NOTE = "Deterministic checks prove that ids are unique, relationships are complete and "
			+ "cited items exist; they do not prove that a source supports the content. Semantic findings come from "
			+ "the Quality Reviewer, an AI assessment. Every report requires human review and approval.";

	private ReportQualityGate() {
	}

	public record Result(List<ValidationIssue> issues, List<UnresolvedQuestion> unresolvedQuestions,
			RequirementsTraceabilityMatrix traceability, ReportStatusResolver.Resolution resolution) {

		public Result {
			issues = List.copyOf(issues);
			unresolvedQuestions = List.copyOf(unresolvedQuestions);
			Objects.requireNonNull(traceability, "traceability must not be null");
			Objects.requireNonNull(resolution, "resolution must not be null");
		}

	}

	public static Result evaluate(ReportContent content) {
		List<ValidationIssue> issues = new ArrayList<>(ReportValidator.validate(content));
		for (BlockedCriterion blocked : content.openItems().blockedCriteria()) {
			issues.add(ValidationIssue.deterministic(Code.BLOCKED_CRITERION, List.of(blocked.acceptanceCriterionId()),
					blocked.acceptanceCriterionId() + " is blocked until " + String.join(", ", blocked.questionIds())
							+ " " + (blocked.questionIds().size() == 1 ? "is" : "are") + " answered"));
		}
		issues.addAll(semanticIssues(content.qualityReview()));
		return new Result(issues, unresolvedQuestions(content), RequirementsTraceabilityMatrix.of(content),
				ReportStatusResolver.resolve(issues));
	}

	private static List<ValidationIssue> semanticIssues(EngineeringReport.Review review) {
		if (review.status() != EngineeringReport.ReviewStatus.COMPLETED) {
			return List.of(new ValidationIssue(Code.REVIEW_UNAVAILABLE, Origin.SEMANTIC_REVIEW, List.of(),
					"the Quality Reviewer did not review the report (" + review.unavailableReason()
							+ "); run the analysis again"));
		}
		return review.issues()
			.stream()
			.filter(issue -> issue.id() != null)
			.map(issue -> new ValidationIssue(code(issue), Origin.SEMANTIC_REVIEW, issue.affectedArtifactIds(),
					"Quality Reviewer " + issue.id() + ": " + issue.severity() + " " + issue.dimension() + " ("
							+ issue.kind() + "), see qualityReview"))
			.toList();
	}

	private static Code code(QualityIssue issue) {
		if (!isBlocking(issue)) {
			return Code.REVIEW_MINOR_FINDING;
		}
		return issue.kind() == QualityIssue.Kind.ARTIFACT_DEFECT ? Code.REVIEW_ARTIFACT_DEFECT
				: Code.REVIEW_BUSINESS_CLARIFICATION;
	}

	private static boolean isBlocking(QualityIssue issue) {
		return issue.severity() != QualityIssue.Severity.MINOR;
	}

	/** Every open business, technical and review question, none hidden, with what it blocks. */
	private static List<UnresolvedQuestion> unresolvedQuestions(ReportContent content) {
		var open = content.openItems();
		var review = content.qualityReview();
		List<UnresolvedQuestion> questions = new ArrayList<>();
		open.clarificationQuestions()
			.stream()
			.map(ClarificationQuestion::id)
			.forEach(id -> questions.add(question(id, UnresolvedQuestion.Kind.BUSINESS, content)));
		open.technicalQuestions()
			.stream()
			.map(TechnicalQuestion::id)
			.forEach(id -> questions.add(question(id, UnresolvedQuestion.Kind.TECHNICAL, content)));
		review.unresolvedQuestions()
			.stream()
			.map(ReviewQuestion::id)
			.forEach(id -> questions.add(question(id, UnresolvedQuestion.Kind.REVIEW, content)));
		return questions;
	}

	private static UnresolvedQuestion question(String id, UnresolvedQuestion.Kind kind, ReportContent content) {
		List<String> blockedCriteria = content.openItems()
			.blockedCriteria()
			.stream()
			.filter(blocked -> blocked.questionIds().contains(id))
			.map(BlockedCriterion::acceptanceCriterionId)
			.toList();
		List<QualityIssue> naming = content.qualityReview()
			.issues()
			.stream()
			.filter(issue -> issue.questionIds().contains(id))
			.toList();
		boolean blocking = !blockedCriteria.isEmpty() || naming.stream()
			.anyMatch(issue -> issue.kind() == QualityIssue.Kind.BUSINESS_CLARIFICATION && isBlocking(issue));
		return new UnresolvedQuestion(id, kind, blocking, blockedCriteria,
				naming.stream().map(QualityIssue::id).toList());
	}

	/** Number of issues per category, for summaries. */
	public static long count(List<ValidationIssue> issues, ValidationIssue.Category category) {
		return issues.stream().filter(issue -> issue.category() == category).count();
	}

}
