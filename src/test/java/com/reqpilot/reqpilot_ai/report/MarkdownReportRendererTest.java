package com.reqpilot.reqpilot_ai.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures;
import com.reqpilot.reqpilot_ai.agent.review.QualityReviewFixtures;
import com.reqpilot.reqpilot_ai.analysis.ReviewOutcome;
import com.reqpilot.reqpilot_ai.report.quality.ReportContent;
import com.reqpilot.reqpilot_ai.report.quality.ReportValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class MarkdownReportRendererTest {

	private static final Pattern ANCHOR = Pattern.compile("<a id=\"([a-z0-9-]+)\"></a>");

	private static final Pattern LINK = Pattern.compile("\\]\\(#([^)]+)\\)");

	private final EngineeringReport report = EngineeringReportJsonTest.report(
			new ReviewOutcome.Completed(QualityReviewFixtures.review(TechnicalQaFixtures.technicalSpecification())));

	private final String markdown = MarkdownReportRenderer.render(report);

	@Test
	void containsTheRequiredSectionsInOrder() {
		List<String> sections = List.of("## Executive Summary", "## Original Feature Brief", "## Existing Context",
				"## Confirmed Facts and Sources", "## Business Requirements", "## User Stories",
				"## Acceptance Criteria", "## Test Scenarios", "## Requirements Traceability Matrix",
				"## Clarification Questions", "## Assumptions", "## Technical Risks", "## Quality Review",
				"## Report Status");
		int previous = -1;
		for (String section : sections) {
			int index = markdown.indexOf(section);
			assertThat(index).as(section).isGreaterThan(previous);
			previous = index;
		}
	}

	@Test
	void isDeterministic() {
		assertThat(MarkdownReportRenderer.render(report)).isEqualTo(markdown);
	}

	@ParameterizedTest
	@EnumSource(ReportDetail.class)
	void hasUniqueAnchorsAndEveryLinkResolves(ReportDetail detail) {
		String document = MarkdownReportRenderer.render(report.withDetail(detail));
		List<String> anchors = all(ANCHOR, document);

		assertThat(anchors).doesNotHaveDuplicates();
		assertThat(new HashSet<>(anchors)).containsAll(all(LINK, document));
	}

	@Test
	void anchorsEveryItemOfTheJsonReport() {
		var content = new ReportContent(report.sourceContext(), report.generatedRequirements(),
				report.testSpecification(), report.openItems(), report.qualityReview());
		Set<String> anchors = new HashSet<>(all(ANCHOR, markdown));

		assertThat(ReportValidator.artifactIds(content)).allSatisfy(
				id -> assertThat(anchors).contains(MarkdownReportRenderer.anchorOf(id)));
		assertThat(anchors).contains("qi-001", "qi-002", "rq-001", "source-us-loy-01");
	}

	@Test
	void linksScenariosAndCriteriaInBothDirections() {
		assertThat(markdown)
			// criterion -> story and scenarios; blocked criterion -> question
			.contains("| <a id=\"ac-001\"></a>AC-001 | [US-001](#us-001) |")
			.contains("| [TC-001](#tc-001) | covered |")
			.contains("| [TC-003](#tc-003) | **blocked** by [Q-2](#q-2) |")
			// scenario -> criterion; pending scenario -> question
			.contains("| <a id=\"tc-003\"></a>TC-003 | [AC-003](#ac-003) |")
			.contains("*pending [Q-2](#q-2)*")
			// traceability matrix row: requirement, story, criterion, scenarios, questions, evidence, review
			.contains("| [BR-002](#br-002) | [US-002](#us-002) | [AC-003](#ac-003) | BLOCKED | [TC-003](#tc-003) "
					+ "(pending [TC-003](#tc-003)) | [Q-2](#q-2) |")
			.contains("| [BR-001](#br-001) | [US-001](#us-001) | [AC-001](#ac-001) | COVERED | [TC-001](#tc-001) | – | "
					+ "[F-1](#f-1) | – |")
			.contains("| [AC-003](#ac-003) | BLOCKED | [TC-003](#tc-003) (pending [TC-003](#tc-003)) | [Q-2](#q-2) | – | "
					+ "[QI-002](#qi-002) |")
			// fact -> source with its verbatim excerpt
			.contains("[US-LOY-01](#source-us-loy-01): “Guests cannot join without creating an account”");
	}

	@Test
	void showsStatusOpenQuestionsAndReview() {
		assertThat(markdown).startsWith("# Engineering report: ECOMMERCE / LOYALTY\n")
			.contains("**Status: REVISION_REQUIRED**", "Human review and approval are required")
			.contains("**Q-2**", "– **blocking**: blocks [AC-003](#ac-003)")
			.contains("| <a id=\"qi-001\"></a>QI-001 | MAJOR | defect | AMBIGUITY | [AC-002](#ac-002); sources "
					+ "[US-LOY-01](#source-us-loy-01) |")
			.contains("| BUSINESS_DECISION | BLOCKED_CRITERION | Java | [AC-003](#ac-003) |")
			.contains("- Testable criteria covered: 2 of 2 (100.0 %)");
	}

	@Test
	void escapesModelTextSoItCannotInjectHtmlOrBreakTables() {
		assertThat(MarkdownReportRenderer.cell("a | b <script>\nnext")).isEqualTo("a \\| b &lt;script> next");
		assertThat(MarkdownReportRenderer.text("x &amp; <b>")).isEqualTo("x &amp;amp; &lt;b>");
	}

	@Test
	void rendersInjectedLinksImagesAndCodeAsPlainText() {
		assertThat(MarkdownReportRenderer.text("![x](https://attacker.example/?d=1) [click](https://phish.example)"))
			.isEqualTo("!\\[x\\](https://attacker.example/?d=1) \\[click\\](https://phish.example)");
		assertThat(MarkdownReportRenderer.text("<https://attacker.example> `code` *bold* _em_ ~~del~~ a\\b"))
			.isEqualTo("&lt;https://attacker.example> \\`code\\` \\*bold\\* \\_em\\_ \\~\\~del\\~\\~ a\\\\b");
		assertThat(MarkdownReportRenderer.text("[ref]: https://attacker.example")).startsWith("\\[ref\\]:");
	}

	@Test
	void quotesTheBriefWithoutLinksOrBlockSyntax() {
		assertThat(MarkdownReportRenderer.quotedLine("# Not a heading")).isEqualTo("\\# Not a heading");
		assertThat(MarkdownReportRenderer.quotedLine("  - not a list")).isEqualTo("\\- not a list");
		assertThat(MarkdownReportRenderer.quotedLine("![img](https://attacker.example/x.png)"))
			.isEqualTo("!\\[img\\](https://attacker.example/x.png)");
		assertThat(MarkdownReportRenderer.quotedLine("Points for 1.5 % of the price.")).isEqualTo(
				"Points for 1.5 % of the price.");
	}

	@Test
	void keepsReferencesToSourcesThatAreNotShownAsPlainText() {
		String summary = MarkdownReportRenderer.render(report.withDetail(ReportDetail.SUMMARY));

		assertThat(summary).contains("<a id=\"source-us-loy-01\"></a>US-LOY-01");
		assertThat(all(LINK, summary)).noneMatch(target -> target.startsWith("source-")
				&& !summary.contains("<a id=\"" + target + "\"></a>"));
	}

	private static List<String> all(Pattern pattern, String text) {
		List<String> found = new ArrayList<>();
		Matcher matcher = pattern.matcher(text);
		while (matcher.find()) {
			found.add(matcher.group(1));
		}
		return found;
	}

}
