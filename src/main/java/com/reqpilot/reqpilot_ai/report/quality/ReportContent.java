package com.reqpilot.reqpilot_ai.report.quality;

import java.util.Objects;

import com.reqpilot.reqpilot_ai.report.EngineeringReport;

/**
 * The content sections of an {@link EngineeringReport} that the quality gate checks. The source
 * context must list every source given to the agents (detail {@code FULL}), so the result never
 * depends on the requested report detail.
 */
public record ReportContent(EngineeringReport.SourceContext sourceContext,
		EngineeringReport.GeneratedRequirements generatedRequirements,
		EngineeringReport.TestSpecification testSpecification, EngineeringReport.OpenItems openItems,
		EngineeringReport.Review qualityReview) {

	public ReportContent {
		Objects.requireNonNull(sourceContext, "sourceContext must not be null");
		Objects.requireNonNull(generatedRequirements, "generatedRequirements must not be null");
		Objects.requireNonNull(testSpecification, "testSpecification must not be null");
		Objects.requireNonNull(openItems, "openItems must not be null");
		Objects.requireNonNull(qualityReview, "qualityReview must not be null");
	}

}
