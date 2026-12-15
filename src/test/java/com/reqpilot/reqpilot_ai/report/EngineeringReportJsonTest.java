package com.reqpilot.reqpilot_ai.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures;
import com.reqpilot.reqpilot_ai.agent.review.QualityReviewFixtures;
import com.reqpilot.reqpilot_ai.analysis.AnalysisResult;
import com.reqpilot.reqpilot_ai.analysis.AnalysisStage;
import com.reqpilot.reqpilot_ai.analysis.ReviewOutcome;
import com.reqpilot.reqpilot_ai.analysis.StageExecution;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** The JSON report is the canonical, persisted form: it must read back into an equal report. */
class EngineeringReportJsonTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	static EngineeringReport report(ReviewOutcome.Completed review) {
		TechnicalSpecification technical = review.review().technicalSpecification();
		return new EngineeringReportAssembler().assemble(new AnalysisResult(UUID.randomUUID(),
				Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T10:01:00.123Z"),
				List.of(new StageExecution(AnalysisStage.CONTEXT_DISCOVERY, "context-discovery", "context-discovery/v2", 10)),
				technical, review));
	}

	@Test
	void readsBackAnEqualReport() {
		EngineeringReport report = report(
				new ReviewOutcome.Completed(QualityReviewFixtures.review(TechnicalQaFixtures.technicalSpecification())));

		String json = JSON.writeValueAsString(report);
		EngineeringReport read = JSON.readValue(json, EngineeringReport.class);

		assertThat(read).isEqualTo(report);
		assertThat(JSON.writeValueAsString(read)).isEqualTo(json);
		assertThat(json).contains("\"category\":\"BUSINESS_DECISION\"", "\"percent\":33.3");
	}

	@Test
	void readsBackAReportWithoutReview() {
		TechnicalSpecification technical = TechnicalQaFixtures.technicalSpecification();
		EngineeringReport report = new EngineeringReportAssembler().assemble(new AnalysisResult(UUID.randomUUID(),
				Instant.EPOCH, Instant.EPOCH, List.of(), technical,
				new ReviewOutcome.Unavailable("Quality Reviewer call failed (LlmGatewayException)", List.of())));

		assertThat(JSON.readValue(JSON.writeValueAsString(report), EngineeringReport.class)).isEqualTo(report);
	}

	@Test
	void summaryDetailKeepsOnlyCitedSourcesAndChangesNothingElse() {
		EngineeringReport full = report(
				new ReviewOutcome.Completed(QualityReviewFixtures.noIssues(TechnicalQaFixtures.technicalSpecification())));

		EngineeringReport summary = full.withDetail(ReportDetail.SUMMARY);

		assertThat(full.withDetail(ReportDetail.FULL)).isSameAs(full);
		assertThat(summary.sourceContext().existingRequirements()).extracting(EngineeringReport.ExistingRequirement::id)
			.containsExactly("US-LOY-01");
		assertThat(summary.generatedRequirements()).isEqualTo(full.generatedRequirements());
		assertThat(summary.traceability()).isEqualTo(full.traceability());
		assertThat(summary.status()).isEqualTo(full.status());
	}

}
