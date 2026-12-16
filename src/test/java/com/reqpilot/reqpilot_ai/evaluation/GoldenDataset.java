package com.reqpilot.reqpilot_ai.evaluation;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Locale;

import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.ReportStatus;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.json.JsonMapper;

/**
 * The version-controlled golden dataset ({@code src/test/resources/evaluation/golden-dataset.json}).
 * Expectations are deterministic proxies (ids, outcomes, keyword groups), never expected wording.
 */
record GoldenDataset(int version, String description, List<GoldenCase> cases) {

	static final String RESOURCE = "/evaluation/golden-dataset.json";

	static GoldenDataset load() {
		try (InputStream in = GoldenDataset.class.getResourceAsStream(RESOURCE)) {
			if (in == null) {
				throw new IllegalStateException("missing " + RESOURCE);
			}
			return JsonMapper.builder().build().readValue(in, GoldenDataset.class);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	enum Category {

		COMPLETE_REQUIREMENTS, MISSING_BUSINESS_RULES, CONFLICTING_REQUIREMENTS, AMBIGUOUS_ACCEPTANCE_CRITERIA,
		RELEVANT_RAG_KNOWLEDGE, INSUFFICIENT_CONTEXT, OUT_OF_SCOPE

	}

	/**
	 * @param acceptableReportStatuses empty if no status can be expected objectively
	 * @param expectedFailureType stored failure type of an expected {@code FAILED} run
	 * @param requiredSources source ids (or id prefixes such as {@code business-rules#}) the report must cite
	 */
	record GoldenCase(String id, String title, Category category, Request request, ExecutionStatus expectedExecution,
			@Nullable String expectedFailureType, List<ReportStatus> acceptableReportStatuses, String statusRationale,
			List<Expectation> expectedFacts, List<Expectation> knownAmbiguities, List<String> requiredSources,
			List<Expectation> forbiddenConfirmedClaims) {

		GoldenCase {
			acceptableReportStatuses = acceptableReportStatuses == null ? List.of() : List.copyOf(acceptableReportStatuses);
			expectedFacts = expectedFacts == null ? List.of() : List.copyOf(expectedFacts);
			knownAmbiguities = knownAmbiguities == null ? List.of() : List.copyOf(knownAmbiguities);
			requiredSources = requiredSources == null ? List.of() : List.copyOf(requiredSources);
			forbiddenConfirmedClaims = forbiddenConfirmedClaims == null ? List.of() : List.copyOf(forbiddenConfirmedClaims);
		}

	}

	record Request(String projectId, String featureArea, String featureBrief) {

		AnalysisRequest toAnalysisRequest() {
			return new AnalysisRequest(projectId, featureArea, featureBrief);
		}

	}

	/** A keyword group: found when any keyword occurs, case-insensitively, in the searched text. */
	record Expectation(String id, String description, List<String> keywords) {

		Expectation {
			keywords = List.copyOf(keywords);
		}

		boolean foundIn(String text) {
			String lower = text.toLowerCase(Locale.ROOT);
			return keywords.stream().anyMatch(keyword -> lower.contains(keyword.toLowerCase(Locale.ROOT)));
		}

	}

}
