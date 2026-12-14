package com.reqpilot.reqpilot_ai.agent.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;

import com.reqpilot.reqpilot_ai.agent.QualityDimension;
import com.reqpilot.reqpilot_ai.agent.QualityIssue;
import com.reqpilot.reqpilot_ai.agent.QualityReview;
import com.reqpilot.reqpilot_ai.agent.ReviewQuestion;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference.SourceType;
import org.junit.jupiter.api.Test;

/** Invariants of {@link QualityReview} and {@link QualityIssue}, independent of any agent. */
class QualityReviewContractTest {

	private final TechnicalSpecification technical = TechnicalQaFixtures.technicalSpecification();

	@Test
	void listsEveryGeneratedArtifactButNoSource() {
		assertThat(QualityReview.artifactIds(technical)).containsExactly("F-1", "A-1", "Q-2", "BR-001", "BR-002",
				"US-001", "US-002", "AC-001", "AC-002", "AC-003", "TC-001", "TC-002", "TC-003", "TR-001", "EC-001",
				"TQ-001");
		assertThat(QualityReview.openQuestionIds(technical)).containsExactly("Q-2", "TQ-001");
	}

	@Test
	void acceptsAValidReview() {
		QualityReview review = QualityReviewFixtures.review(technical);

		assertThat(review.count(QualityIssue.Severity.MAJOR)).isEqualTo(2);
		assertThat(review.issuesOf("BR-002")).extracting(QualityIssue::id).containsExactly("QI-002");
	}

	@Test
	void rejectsReferencesThatDoNotResolve() {
		assertThatIllegalArgumentException().isThrownBy(() -> review(defect(List.of("AC-404"), List.of())))
			.withMessage("QI-001 refers to unknown AC-404");
		assertThatIllegalArgumentException()
			.isThrownBy(() -> review(defect(List.of("AC-001"),
					List.of(new SourceReference(SourceType.DOCUMENT_CHUNK, "US-LOY-01", null)))))
			.withMessage("QI-001 cites unknown source US-LOY-01");
		assertThatIllegalArgumentException()
			.isThrownBy(() -> new QualityReview(technical, List.of(),
					List.of(new ReviewQuestion("RQ-001", "Q?", "R.", List.of("BR-404"))), "quality-reviewer/v1"))
			.withMessage("RQ-001 refers to unknown BR-404");
	}

	@Test
	void requiresAffectedItemsForDefectsAndQuestionsForClarifications() {
		assertThatIllegalArgumentException().isThrownBy(() -> defect(List.of(), List.of()))
			.withMessage("QI-001 is an artifact defect without affected artifact");
		assertThatIllegalArgumentException()
			.isThrownBy(() -> new QualityIssue("QI-001", QualityDimension.COMPLETENESS, QualityIssue.Severity.MINOR,
					QualityIssue.Kind.BUSINESS_CLARIFICATION, List.of("AC-001"), List.of(), List.of(), "E.", "A."))
			.withMessage("QI-001 needs a business clarification but names no question");
	}

	@Test
	void rejectsDuplicateIds() {
		var issue = defect(List.of("AC-001"), List.of());
		assertThatIllegalArgumentException()
			.isThrownBy(() -> new QualityReview(technical, List.of(issue, issue), List.of(), "quality-reviewer/v1"))
			.withMessage("duplicate id QI-001");
	}

	private QualityReview review(QualityIssue issue) {
		return new QualityReview(technical, List.of(issue), List.of(), "quality-reviewer/v1");
	}

	private static QualityIssue defect(List<String> affected, List<SourceReference> sources) {
		return new QualityIssue("QI-001", QualityDimension.CONSISTENCY, QualityIssue.Severity.CRITICAL,
				QualityIssue.Kind.ARTIFACT_DEFECT, affected, sources, List.of(), "Explanation.", "Action.");
	}

}
