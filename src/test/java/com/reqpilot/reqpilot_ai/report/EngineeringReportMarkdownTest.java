package com.reqpilot.reqpilot_ai.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures;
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
					TechnicalQaFixtures.technicalSpecification()),
			ReportDetail.SUMMARY);

	private final String markdown = EngineeringReportMarkdown.render(report);

	@Test
	void startsWithStatusAndTheWarningThatNothingIsReviewed() {
		assertThat(markdown).startsWith("# Engineering report (PRELIMINARY)\n\n> Preliminary analysis")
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
	void escapesTextSoModelOutputCannotBreakTablesOrInjectHtml() {
		assertThat(EngineeringReportMarkdown.cell("a | b\nc <script>")).isEqualTo("a \\| b c &lt;script>");
		assertThat(EngineeringReportMarkdown.text("Technical & QA\r\n  y")).isEqualTo("Technical & QA y");
	}

}
