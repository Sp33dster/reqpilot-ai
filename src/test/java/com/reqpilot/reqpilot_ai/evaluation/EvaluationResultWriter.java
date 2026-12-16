package com.reqpilot.reqpilot_ai.evaluation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.reqpilot.reqpilot_ai.evaluation.EvaluationSummary.TargetResult;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes the measurements of one evaluation run as JSON (complete) and Markdown (for people), with
 * an empty human assessment table to fill in. Only ids, counts and durations: no model text.
 */
final class EvaluationResultWriter {

	private EvaluationResultWriter() {
	}

	static void write(Path directory, String runId, EvaluationSummary summary, List<CaseScore> scores) {
		try {
			Files.createDirectories(directory);
			Files.writeString(directory.resolve(runId + ".json"), JsonMapper.builder()
				.build()
				.writerWithDefaultPrettyPrinter()
				.writeValueAsString(Map.of("runId", runId, "summary", summary, "cases", scores)), StandardCharsets.UTF_8);
			Files.writeString(directory.resolve(runId + ".md"), markdown(runId, summary, scores), StandardCharsets.UTF_8);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	static String markdown(String runId, EvaluationSummary summary, List<CaseScore> scores) {
		StringBuilder md = new StringBuilder();
		md.append("# Evaluation run ").append(runId).append("\n\n");
		md.append("Model: `").append(summary.model()).append("` · cases: ").append(summary.cases())
			.append(" · golden dataset version ").append(GoldenDataset.load().version()).append("\n\n");

		md.append("## Targets (measured in this run)\n\n| Target | Threshold | Measured | Verdict |\n|---|---|---|---|\n");
		for (TargetResult target : summary.targets()) {
			md.append("| ").append(target.target()).append(" | ").append(target.threshold()).append(" | ")
				.append(target.measured()).append(" | ").append(target.verdict()).append(" |\n");
		}

		md.append("\n## Other measurements\n\n| Measurement | Value |\n|---|---|\n");
		row(md, "Outcome as expected (execution, failure type, acceptable status)", EvaluationSummary.format(summary.outcomesAsExpected()));
		row(md, "First-pass structured-output validity (no retry exists)", EvaluationSummary.format(summary.firstPassOutputValidity()));
		row(md, "Expected confirmed facts found (keyword proxy)", EvaluationSummary.format(summary.expectedFactsFound()));
		row(md, "Required source references cited", EvaluationSummary.format(summary.requiredSourcesCited()));
		row(md, "Workflow latency of completed runs, median / max", ms(summary.medianDurationMs()) + " / " + ms(summary.maxDurationMs()));
		row(md, "Tokens reported by the provider (sum)", summary.totalTokens() == null
				? "not reported (" + summary.runsWithUnknownTokens() + " runs with unknown usage: no usage reported, a failed stage or an unavailable review)"
				: String.valueOf(summary.totalTokens()));

		md.append("\n## Cases\n\n| Case | Category | Execution | Report status | As expected | Ambiguities | Facts | Sources | "
				+ "Valid outputs | Linked ACs | Unsupported | Duration | Tokens |\n|---|---|---|---|---|---|---|---|---|---|---|---|---|\n");
		for (CaseScore s : scores) {
			md.append("| ").append(s.caseId()).append(" | ").append(s.category()).append(" | ")
				.append(s.executionStatus()).append(s.failureType() == null ? "" : " (" + s.failureType() + ")").append(" | ")
				.append(s.reportStatus() == null ? "–" : s.reportStatus()).append(" | ")
				.append(s.outcomeAsExpected() ? "yes" : "**no**").append(" | ")
				.append(of(s.detectedAmbiguities().size(), s.detectedAmbiguities().size() + s.missedAmbiguities().size()))
				.append(" | ").append(of(s.foundFacts().size(), s.foundFacts().size() + s.missingFacts().size()))
				.append(" | ").append(of(s.citedRequiredSources().size(),
						s.citedRequiredSources().size() + s.missingRequiredSources().size()))
				.append(" | ").append(of(s.validAgentOutputs(), s.receivedAgentOutputs()))
				.append(" | ").append(of(s.testableCriteriaWithScenarios(), s.testableCriteria()))
				.append(" | ").append(s.unsupportedConfirmedClaims().isEmpty() ? "0" : String.join(", ", s.unsupportedConfirmedClaims()))
				.append(" | ").append(ms(s.durationMs()))
				.append(" | ").append(s.totalTokens() == null ? "–" : s.totalTokens()).append(" |\n");
		}

		md.append("\nMissed items per case (ids from the golden dataset):\n\n");
		for (CaseScore s : scores) {
			md.append("- ").append(s.caseId()).append(": ambiguities ").append(s.missedAmbiguities())
				.append(", facts ").append(s.missingFacts()).append(", sources ").append(s.missingRequiredSources())
				.append(s.evaluationError() == null ? "" : ", **evaluation error " + s.evaluationError() + "**")
				.append('\n');
		}

		md.append("\n## Human assessment (to fill in)\n\nKeyword matches are proxies. For each completed case, a reviewer "
				+ "reads the Markdown report and records the semantic judgement.\n\n| Case | Ambiguities really raised? | "
				+ "Confirmed facts correct and supported? | Generated stories/ACs useful? | Reviewer | Notes |\n|---|---|---|---|---|---|\n");
		scores.stream()
			.filter(s -> s.reportStatus() != null)
			.forEach(s -> md.append("| ").append(s.caseId()).append(" | | | | | |\n"));
		return md.toString();
	}

	private static void row(StringBuilder md, String name, String value) {
		md.append("| ").append(name).append(" | ").append(value).append(" |\n");
	}

	private static String of(int count, int total) {
		return total == 0 ? "–" : count + "/" + total;
	}

	private static String ms(Long millis) {
		return millis == null ? "–" : String.format(java.util.Locale.ROOT, "%.1f s", millis / 1000.0);
	}

}
