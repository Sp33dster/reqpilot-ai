package com.reqpilot.reqpilot_ai.analysis;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.agent.QualityReview;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;

/**
 * Result of a completed analysis. The typed outputs are nested: the {@link TechnicalSpecification}
 * contains the {@link RequirementSpecification} it was derived from, which contains the
 * {@link RequirementContext}; nothing else is handed between the stages. The advisory
 * {@link QualityReview} of the technical specification is attached when the reviewer succeeded.
 *
 * @param analysisId generated per request; also the correlation id in logs and error responses
 * @param stages completed stages in execution order (a failed review is not listed)
 * @param qualityReview the review of exactly {@code technicalSpecification}, or why it is unavailable
 */
public record AnalysisResult(UUID analysisId, Instant startedAt, Instant finishedAt, List<StageExecution> stages,
		TechnicalSpecification technicalSpecification, ReviewOutcome qualityReview) {

	public AnalysisResult {
		Objects.requireNonNull(analysisId, "analysisId must not be null");
		Objects.requireNonNull(startedAt, "startedAt must not be null");
		Objects.requireNonNull(finishedAt, "finishedAt must not be null");
		Objects.requireNonNull(technicalSpecification, "technicalSpecification must not be null");
		Objects.requireNonNull(qualityReview, "qualityReview must not be null");
		stages = List.copyOf(stages);
		qualityReview.completed()
			.filter(review -> review.technicalSpecification() != technicalSpecification)
			.ifPresent(review -> {
				throw new IllegalArgumentException("the quality review belongs to another technical specification");
			});
	}

	/** Convenience for a result whose review completed. */
	public AnalysisResult(UUID analysisId, Instant startedAt, Instant finishedAt, List<StageExecution> stages,
			QualityReview review) {
		this(analysisId, startedAt, finishedAt, stages, review.technicalSpecification(),
				new ReviewOutcome.Completed(review));
	}

	public RequirementSpecification requirementSpecification() {
		return technicalSpecification.specification();
	}

	public RequirementContext requirementContext() {
		return requirementSpecification().context();
	}

}
