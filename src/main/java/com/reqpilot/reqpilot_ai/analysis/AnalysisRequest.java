package com.reqpilot.reqpilot_ai.analysis;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

/**
 * A request to analyse an incomplete feature description in the context of a project's
 * existing requirements, e.g. project {@code ECOMMERCE}, feature area {@code LOYALTY}:
 * "Customers should be able to collect loyalty points for purchases and exchange them for discounts."
 *
 * @param projectKey key of an existing project
 * @param featureAreaCode code of an existing feature area of that project
 * @param featureDescription the business description to analyse, as written by the requester
 */
public record AnalysisRequest(String projectKey, String featureAreaCode, String featureDescription) {

	public static final int MAX_FEATURE_DESCRIPTION_LENGTH = 10_000;

	public AnalysisRequest {
		requireText(projectKey, "projectKey");
		requireText(featureAreaCode, "featureAreaCode");
		requireText(featureDescription, "featureDescription");
		if (featureDescription.length() > MAX_FEATURE_DESCRIPTION_LENGTH) {
			throw new IllegalArgumentException(
					"featureDescription must not exceed " + MAX_FEATURE_DESCRIPTION_LENGTH + " characters");
		}
	}

}
