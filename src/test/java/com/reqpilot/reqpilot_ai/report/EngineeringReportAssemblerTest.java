package com.reqpilot.reqpilot_ai.report;

import static com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures.CONTEXT;
import static com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures.SPECIFICATION;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.agent.GeneratedAcceptanceCriterion;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures;
import com.reqpilot.reqpilot_ai.analysis.AnalysisResult;
import com.reqpilot.reqpilot_ai.analysis.AnalysisStage;
import com.reqpilot.reqpilot_ai.analysis.StageExecution;
import com.reqpilot.reqpilot_ai.agent.QualityIssue;
import com.reqpilot.reqpilot_ai.agent.review.QualityReviewFixtures;
import com.reqpilot.reqpilot_ai.analysis.ReviewOutcome;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.ReportStatus;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference.SourceType;
import org.junit.jupiter.api.Test;

class EngineeringReportAssemblerTest {

	private static final UUID ANALYSIS_ID = UUID.fromString("7d3f4c1e-2b6a-4f0e-9c8d-1a2b3c4d5e6f");

	private final TechnicalSpecification technical = TechnicalQaFixtures.technicalSpecification();

	private final EngineeringReport report = new EngineeringReportAssembler().assemble(new AnalysisResult(ANALYSIS_ID,
			Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T10:01:00Z"),
			List.of(new StageExecution(AnalysisStage.CONTEXT_DISCOVERY, "context-discovery", "context-discovery/v1", 10),
					new StageExecution(AnalysisStage.BUSINESS_ANALYSIS, "business-analyst", "business-analyst/v1", 20),
					new StageExecution(AnalysisStage.TECHNICAL_QA, "technical-qa", "technical-qa/v1", 30),
					new StageExecution(AnalysisStage.QUALITY_REVIEW, "quality-reviewer", "quality-reviewer/v1", 40)),
			QualityReviewFixtures.review(technical)), ReportDetail.SUMMARY);

	@Test
	void letsTheQualityGateDecideTheStatus() {
		// QI-001 is a MAJOR artifact defect; Q-2 blocks AC-003: revision takes precedence, both are listed
		assertThat(report.executionStatus()).isEqualTo(com.reqpilot.reqpilot_ai.analysis.ExecutionStatus.COMPLETED);
		assertThat(report.status()).isEqualTo(ReportStatus.REVISION_REQUIRED);
		assertThat(report.statusNote()).isEqualTo(ReportStatus.REVISION_REQUIRED.note()).contains("Human review");
		assertThat(report.qualityGate().issues()).extracting(issue -> issue.code().name())
			.containsExactly("BLOCKED_CRITERION", "REVIEW_ARTIFACT_DEFECT", "REVIEW_BUSINESS_CLARIFICATION");
		assertThat(report.traceability().rows()).hasSize(3);
		assertThat(report.analysisId()).isEqualTo(ANALYSIS_ID);
		assertThat(report.stages()).extracting(EngineeringReport.Stage::durationMs).containsExactly(10L, 20L, 30L, 40L);
		assertThat(report.request())
			.isEqualTo(new EngineeringReport.Request("ECOMMERCE", "LOYALTY", CONTEXT.request().featureDescription()));
	}

	@Test
	void keepsSourceDataSeparateAndUnchanged() {
		assertThat(report.sourceContext().existingRequirements()).singleElement()
			.isEqualTo(new EngineeringReport.ExistingRequirement("US-LOY-01", SourceType.USER_STORY, "CONFIRMED", null,
					"LOYALTY", "Join the loyalty programme",
					"Membership is free of charge. Guests cannot join without creating an account."));
		assertThat(report.sourceContext().confirmedFacts()).isEqualTo(CONTEXT.confirmedFacts());
		assertThat(report.sourceContext().confirmedFacts().getFirst().sources()).containsExactly(new SourceReference(
				SourceType.USER_STORY, "US-LOY-01", "Guests cannot join without creating an account"));
	}

	@Test
	void preservesGeneratedIdsTextsAndGrounding() {
		var generated = report.generatedRequirements();
		assertThat(generated.businessRequirements()).extracting(EngineeringReport.BusinessRequirement::statement)
			.containsExactlyElementsOf(SPECIFICATION.businessRequirements().stream().map(r -> r.statement()).toList());
		assertThat(generated.userStories().getFirst().text())
			.isEqualTo(SPECIFICATION.userStories().getFirst().text());
		assertThat(generated.acceptanceCriteria()).extracting(EngineeringReport.AcceptanceCriterion::id)
			.containsExactlyElementsOf(
					SPECIFICATION.acceptanceCriteria().stream().map(GeneratedAcceptanceCriterion::id).toList());
		assertThat(generated.acceptanceCriteria().get(1).grounding())
			.isEqualTo(new EngineeringReport.Grounding("PROPOSED", List.of(), List.of(), List.of("A-1"), List.of()));
		assertThat(generated.scopeBoundaries()).singleElement()
			.satisfies(scope -> assertThat(scope.kind()).isEqualTo("OUT_OF_SCOPE"));
	}

	@Test
	void linksCriteriaToScenariosAndKeepsBlockedCriteriaUnresolved() {
		var criteria = report.generatedRequirements().acceptanceCriteria();
		assertThat(criteria).extracting(EngineeringReport.AcceptanceCriterion::testScenarioIds)
			.containsExactly(List.of("TC-001"), List.of("TC-002"), List.of("TC-003"));
		assertThat(criteria).extracting(EngineeringReport.AcceptanceCriterion::blockingQuestionIds)
			.containsExactly(List.of(), List.of(), List.of("Q-2"));
		assertThat(report.testSpecification().testScenarios()).filteredOn(EngineeringReport.TestScenario::pending)
			.singleElement()
			.satisfies(scenario -> {
				assertThat(scenario.id()).isEqualTo("TC-003");
				assertThat(scenario.then()).isEqualTo("the effect on points is pending Q-2");
				assertThat(scenario.pendingQuestionIds()).containsExactly("Q-2");
			});
		// disjoint: AC-001 and AC-002 covered, AC-003 blocked (its only scenario is pending)
		assertThat(report.coverage()).isEqualTo(new EngineeringReport.Coverage(3, 2, 1, List.of()));
	}

	@Test
	void listsSourcesOtherThanRequirementsSeparately() {
		var chunk = new ContextSource(new SourceReference(SourceType.DOCUMENT_CHUNK, "DOC-7#2", null), null, null, false,
				"Loyalty policy draft", "Points may expire.");
		var context = new RequirementContext(CONTEXT.request(), CONTEXT.project(),
				List.of(CONTEXT.sources().getFirst(), chunk), CONTEXT.confirmedFacts(), CONTEXT.knowledgeGaps(),
				CONTEXT.assumptions(), CONTEXT.clarificationQuestions(), CONTEXT.promptVersion());
		var specification = new RequirementSpecification(context, SPECIFICATION.businessRequirements(),
				SPECIFICATION.userStories(), SPECIFICATION.acceptanceCriteria(), SPECIFICATION.scopeBoundaries(),
				SPECIFICATION.assumptions(), SPECIFICATION.clarificationQuestions(), SPECIFICATION.unaddressedFactIds(),
				SPECIFICATION.promptVersion());
		var withChunk = new TechnicalSpecification(specification, technical.testScenarios(),
				technical.blockedCriteria(), technical.risks(), technical.edgeCases(), technical.technicalQuestions(),
				technical.promptVersion());

		var result = new AnalysisResult(ANALYSIS_ID, Instant.EPOCH, Instant.EPOCH, List.of(),
				QualityReviewFixtures.noIssues(withChunk));
		EngineeringReport.SourceContext full = new EngineeringReportAssembler().assemble(result, ReportDetail.FULL)
			.sourceContext();
		EngineeringReport.SourceContext summary = new EngineeringReportAssembler()
			.assemble(result, ReportDetail.SUMMARY)
			.sourceContext();

		assertThat(full.existingRequirements()).extracting(EngineeringReport.ExistingRequirement::id)
			.containsExactly("US-LOY-01");
		assertThat(full.additionalSources()).containsExactly(new EngineeringReport.AdditionalSource("DOC-7#2",
				SourceType.DOCUMENT_CHUNK, false, "Loyalty policy draft", "Points may expire."));
		assertThat(full.sourcesGivenToAgents()).isEqualTo(2);
		// the chunk is cited nowhere: the summary leaves it out but still counts it
		assertThat(summary.existingRequirements()).extracting(EngineeringReport.ExistingRequirement::id)
			.containsExactly("US-LOY-01");
		assertThat(summary.additionalSources()).isEmpty();
		assertThat(summary.sourcesGivenToAgents()).isEqualTo(2);
	}

	@Test
	void preservesOpenQuestionsAssumptionsAndTechnicalFindings() {
		assertThat(report.openItems().clarificationQuestions()).isEqualTo(SPECIFICATION.clarificationQuestions());
		assertThat(report.openItems().assumptions()).isEqualTo(SPECIFICATION.assumptions());
		assertThat(report.openItems().knowledgeGaps()).isEqualTo(CONTEXT.knowledgeGaps());
		assertThat(report.openItems().technicalQuestions()).isEqualTo(technical.technicalQuestions());
		assertThat(report.openItems().blockedCriteria()).isEqualTo(technical.blockedCriteria());
		assertThat(report.testSpecification().technicalRisks()).isEqualTo(technical.risks());
		assertThat(report.testSpecification().edgeCases()).isEqualTo(technical.edgeCases());
	}

	@Test
	void copiesTheQualityReviewAndSummarisesItWithoutChangingTheStatus() {
		var review = report.qualityReview();

		assertThat(review.status()).isEqualTo(EngineeringReport.ReviewStatus.COMPLETED);
		assertThat(review.unavailableReason()).isNull();
		assertThat(review.issues()).extracting(QualityIssue::id).containsExactly("QI-001", "QI-002");
		assertThat(review.unresolvedQuestions()).extracting("id").containsExactly("RQ-001");
		assertThat(review.summary()).isEqualTo(new EngineeringReport.ReviewSummary(2, 0, 2, 0, 1, 1,
				List.of("BR-002", "AC-002")));
		// the reviewer's findings never change the generated items; Java decides the status from them
		assertThat(report.generatedRequirements().acceptanceCriteria()).extracting(EngineeringReport.AcceptanceCriterion::id)
			.containsExactly("AC-001", "AC-002", "AC-003");
		assertThat(report.status()).isEqualTo(ReportStatus.REVISION_REQUIRED);
		// a source cited only by an issue is listed in the summary, so the reference resolves
		assertThat(report.sourceContext().existingRequirements()).extracting(EngineeringReport.ExistingRequirement::id)
			.contains("US-LOY-01");
	}

	@Test
	void keepsTheGeneratedContentWhenTheReviewIsUnavailable() {
		var result = new AnalysisResult(ANALYSIS_ID, Instant.EPOCH, Instant.EPOCH, List.of(), technical,
				new ReviewOutcome.Unavailable("Quality Reviewer output rejected (1 violations)",
						List.of("issues[0].affectedArtifactIds[0] is not a known id")));

		EngineeringReport unreviewed = new EngineeringReportAssembler().assemble(result, ReportDetail.SUMMARY);

		assertThat(unreviewed.qualityReview()).satisfies(review -> {
			assertThat(review.status()).isEqualTo(EngineeringReport.ReviewStatus.UNAVAILABLE);
			assertThat(review.unavailableReason()).isEqualTo("Quality Reviewer output rejected (1 violations)");
			assertThat(review.violations()).containsExactly("issues[0].affectedArtifactIds[0] is not a known id");
			assertThat(review.issues()).isEmpty();
			assertThat(review.summary().issues()).isZero();
		});
		assertThat(unreviewed.generatedRequirements()).isEqualTo(report.generatedRequirements());
		assertThat(unreviewed.testSpecification()).isEqualTo(report.testSpecification());
		assertThat(MarkdownReportRenderer.render(unreviewed))
			.contains("The quality review is unavailable: Quality Reviewer output rejected (1 violations)",
					"- issues\\[0\\].affectedArtifactIds\\[0\\] is not a known id", "- Quality review: unavailable");
	}

	@Test
	void rejectsAReviewOfAnotherSpecification() {
		var otherReview = QualityReviewFixtures.noIssues(TechnicalQaFixtures.technicalSpecification());

		org.assertj.core.api.Assertions.assertThatIllegalArgumentException()
			.isThrownBy(() -> new AnalysisResult(ANALYSIS_ID, Instant.EPOCH, Instant.EPOCH, List.of(), technical,
					new ReviewOutcome.Completed(otherReview)))
			.withMessage("the quality review belongs to another technical specification");
	}

}
