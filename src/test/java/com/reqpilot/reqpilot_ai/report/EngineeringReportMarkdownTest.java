package com.reqpilot.reqpilot_ai.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures;
import com.reqpilot.reqpilot_ai.agent.review.QualityReviewFixtures;
import com.reqpilot.reqpilot_ai.analysis.AnalysisResult;
import com.reqpilot.reqpilot_ai.analysis.AnalysisStage;
import com.reqpilot.reqpilot_ai.analysis.StageExecution;
import org.junit.jupiter.api.Test;

class EngineeringReportMarkdownTest {

	private final EngineeringReport report = new EngineeringReportAssembler().assemble(
			new AnalysisResult(UUID.fromString("7d3f4c1e-2b6a-4f0e-9c8d-1a2b3c4d5e6f"),
					Instant.parse("2026-12-08T10:00:00Z"), Instant.parse("2026-12-08T10:01:00Z"),
					List.of(new StageExecution(AnalysisStage.CONTEXT_DISCOVERY, "context-discovery",
							"context-discovery/v1", 1500)),
					QualityReviewFixtures.review(TechnicalQaFixtures.technicalSpecification())),
			ReportDetail.SUMMARY);

	private final String markdown = EngineeringReportMarkdown.render(report);

	@Test
	void startsWithTheStatusDecidedByTheQualityGateAndRendersGateAndTraceability() {
		assertThat(markdown).startsWith("# Engineering report (REVISION_REQUIRED)\n\n> The report has correctable")
			.contains("## Quality gate", "| ARTIFACT_QUALITY | REVIEW_ARTIFACT_DEFECT | Quality Reviewer | AC-002 |",
					"| Q-2 | BUSINESS | **yes** | AC-003 | – |", "## Traceability",
					"- Testable criteria covered: 2 of 2 (100.0 %)", "- Blocked by open decisions: 1 of 3 (33.3 %)",
					"| BR-002 | US-002 | AC-003 | BLOCKED | TC-003 (pending TC-003) | Q-2 |")
			.contains("| Project | ECOMMERCE", "CONTEXT_DISCOVERY 1.5 s (context-discovery/v1)");
	}

	@Test
	void groupsCriteriaUnderTheirStoryWithCoverageStatus() {
		var criteria = report.generatedRequirements().acceptanceCriteria();
		assertThat(markdown).contains("### BR-001", "**US-001**", "| AC | Criterion | Basis | Tests | Status |")
			.contains("| " + criteria.get(0).id() + " | ")
			.contains("**blocked by Q-2**")
			.contains("## Summary", "2 covered, 1 blocked by open questions, 0 uncovered");
	}

	@Test
	void listsOpenItemsRisksAndSources() {
		assertThat(markdown).contains("## Open items", "### Business questions", "**Q-2**", "### Technical questions", "**TQ-001**")
			.contains("## Technical risks (assessments)", "## Sources", "| US-LOY-01 | CONFIRMED | **Join the loyalty programme**<br>")
			.contains("sources shown)");
	}

	@Test
	void listsTheQualityReviewAsAnAssessment() {
		assertThat(markdown).contains("## Quality review (AI assessment)",
				"| QI-001 | MAJOR | defect | AMBIGUITY | AC-002, source US-LOY-01 | ",
				"| QI-002 | MAJOR | business decision | UNSUPPORTED_BUSINESS_RULE | BR-002, question RQ-001 | ",
				"### Unresolved questions raised by the review", "**RQ-001** When can credited points be used?",
				"- Quality review: 2 issues (0 critical, 2 major, 0 minor; 1 artifact defects, 1 need a business decision)");
	}

	@Test
	void escapesTextSoModelOutputCannotBreakTablesOrInjectHtml() {
		assertThat(EngineeringReportMarkdown.cell("a | b\nc <script>")).isEqualTo("a \\| b c &lt;script>");
		assertThat(EngineeringReportMarkdown.text("Technical & QA\r\n  y")).isEqualTo("Technical & QA y");
	}

}
