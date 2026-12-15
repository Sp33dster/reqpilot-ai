package com.reqpilot.reqpilot_ai.report.api;

import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/analyses}. The key formats are the ones the database enforces for
 * project keys and feature area codes.
 */
@Schema(description = "A feature brief to analyse against the existing requirements of a project")
public record CreateAnalysisRequest(

		@Schema(description = "Key of an existing project", example = "ECOMMERCE") @NotBlank @Pattern(
				regexp = KEY_FORMAT, message = KEY_MESSAGE) String projectId,

		@Schema(description = "Code of an existing feature area of the project", example = "LOYALTY") @NotBlank @Pattern(
				regexp = KEY_FORMAT, message = KEY_MESSAGE) String featureArea,

		@Schema(description = "Incomplete business description of the feature",
				example = "Customers should be able to collect loyalty points for purchases and exchange them for discounts.",
				maxLength = AnalysisRequest.MAX_FEATURE_DESCRIPTION_LENGTH) @NotBlank @Size(
						max = AnalysisRequest.MAX_FEATURE_DESCRIPTION_LENGTH) @Pattern(regexp = NO_NUL,
								message = "must not contain NUL characters") String featureBrief) {

	/** PostgreSQL cannot store NUL in text columns; without this check the insert fails with a 500. */
	static final String NO_NUL = "[^\\x00]*";

	static final String KEY_FORMAT = "^[A-Z][A-Z0-9_]{1,31}$";

	static final String KEY_MESSAGE = "must be 2-32 upper-case letters, digits or underscores, starting with a letter";

	/**
	 * @throws InvalidAnalysisRequestException if the domain preconditions reject a value that Bean
	 * Validation accepted. Safety net only: today both apply the same rules (Hibernate Validator's
	 * {@code @NotBlank} uses {@link String#isBlank()} like {@link AnalysisRequest}), but a 500 must
	 * not appear if they ever diverge.
	 */
	AnalysisRequest toAnalysisRequest() {
		try {
			return new AnalysisRequest(projectId, featureArea, featureBrief);
		}
		catch (IllegalArgumentException ex) {
			// The domain messages name fields only, never values; use the API field names.
			throw new InvalidAnalysisRequestException(String.valueOf(ex.getMessage())
				.replace("featureDescription", "featureBrief")
				.replace("featureAreaCode", "featureArea")
				.replace("projectKey", "projectId"));
		}
	}

}
