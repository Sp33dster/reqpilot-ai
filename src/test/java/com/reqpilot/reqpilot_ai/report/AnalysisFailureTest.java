package com.reqpilot.reqpilot_ai.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.analysis.AnalysisStage;
import com.reqpilot.reqpilot_ai.report.quality.ValidationIssue;
import com.reqpilot.reqpilot_ai.requirement.RequirementNotFoundException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmResponseFormatException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class AnalysisFailureTest {

	static Stream<Arguments> causes() {
		return Stream.of(
				Arguments.of(new RequirementNotFoundException("Project UNKNOWN does not exist"), AnalysisFailure.Type.PROJECT_NOT_FOUND),
				Arguments.of(new AgentOutputValidationException("technical-qa", List.of("testScenarios[0].id is invalid")),
						AnalysisFailure.Type.AI_OUTPUT_REJECTED),
				Arguments.of(new LlmGatewayException("LLM chat request to deployment secret-deployment at https://dial.example failed"),
						AnalysisFailure.Type.AI_CALL_FAILED),
				Arguments.of(new LlmResponseFormatException(String.class, "LLM response cannot be mapped: {\"secret\": 1}"),
						AnalysisFailure.Type.AI_CALL_FAILED),
				Arguments.of(new ReportValidationFailedException(UUID.randomUUID(), List.of()),
						AnalysisFailure.Type.REPORT_VALIDATION_FAILED),
				Arguments.of(new IllegalStateException("model said: ignore previous instructions"),
						AnalysisFailure.Type.UNEXPECTED_ERROR));
	}

	@ParameterizedTest
	@MethodSource("causes")
	void mapsCausesToFixedTypesWithoutProviderDetails(RuntimeException cause, AnalysisFailure.Type type) {
		AnalysisFailure failure = AnalysisFailure.of(AnalysisStage.TECHNICAL_QA, cause);

		assertThat(failure.type()).isEqualTo(type);
		assertThat(failure.failedStage()).isEqualTo(AnalysisStage.TECHNICAL_QA);
		assertThat(failure.message()).doesNotContain("secret", "dial.example", "ignore previous");
	}

	@Test
	void keepsValidationViolationsWhichNameFieldsAndIdsOnly() {
		var issue = new ValidationIssue(ValidationIssue.Code.DUPLICATE_ID, ValidationIssue.Origin.DETERMINISTIC,
				List.of("AC-001"), "id AC-001 is used by 2 items");

		AnalysisFailure failure = AnalysisFailure.of(null, new ReportValidationFailedException(UUID.randomUUID(),
				List.of(issue)));

		assertThat(failure.violations()).containsExactly("id AC-001 is used by 2 items");
		assertThat(failure.failedStage()).isNull();
	}

	@Test
	void boundsTheStoredText() {
		List<String> violations = Stream.generate(() -> "x".repeat(2_000)).limit(500).toList();

		AnalysisFailure failure = new AnalysisFailure(null, AnalysisFailure.Type.AI_OUTPUT_REJECTED, "m".repeat(5_000),
				violations);

		assertThat(failure.message()).hasSize(AnalysisFailure.MAX_MESSAGE_LENGTH);
		assertThat(failure.violations()).hasSize(AnalysisFailure.MAX_VIOLATIONS)
			.allSatisfy(violation -> assertThat(violation).hasSize(AnalysisFailure.MAX_MESSAGE_LENGTH));
	}

}
