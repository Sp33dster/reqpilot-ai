package com.reqpilot.reqpilot_ai.report.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException.Reason;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.http.ProblemDetail;

class GatewayProblemTest {

	@ParameterizedTest
	@CsvSource({ "AUTHENTICATION, 502, false", "AUTHORIZATION, 502, false", "RATE_LIMITED, 503, true",
			"UNAVAILABLE, 503, true", "TIMEOUT, 504, true", "INVALID_RESPONSE, 502, false",
			"REQUEST_REJECTED, 502, false", "NOT_CONFIGURED, 503, false", "UNKNOWN, 502, false" })
	void mapsEveryFailureClassToAStatusAndRetryHint(Reason reason, int status, boolean retryable) {
		ProblemDetail problem = AnalysisExceptionHandler.gatewayProblem(reason);

		assertThat(problem.getStatus()).isEqualTo(status);
		assertThat(problem.getProperties()).containsEntry("aiFailure", reason).containsEntry("retryable", retryable);
	}

	@ParameterizedTest
	@EnumSource(Reason.class)
	void namesTheFailureClassWithoutProviderDetails(Reason reason) {
		ProblemDetail problem = AnalysisExceptionHandler.gatewayProblem(reason);

		assertThat(problem.getTitle()).isNotBlank();
		assertThat(problem.getDetail()).startsWith("The call to the AI service failed: ").doesNotContain("DIAL_API_KEY");
	}

	@Test
	void distinguishesAuthenticationFromAuthorization() {
		assertThat(AnalysisExceptionHandler.gatewayProblem(Reason.AUTHENTICATION).getDetail()).contains("HTTP 401");
		assertThat(AnalysisExceptionHandler.gatewayProblem(Reason.AUTHORIZATION).getDetail()).contains("HTTP 403");
	}

}
