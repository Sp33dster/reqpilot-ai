package com.reqpilot.reqpilot_ai.analysis;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import com.reqpilot.reqpilot_ai.agent.QualityReview;
import com.reqpilot.reqpilot_ai.shared.DomainPreconditions;

/**
 * Result of the advisory Quality Reviewer stage. The review does not decide the report, so a
 * failed review leaves the analysis usable: the report is returned without review findings.
 */
public sealed interface ReviewOutcome {

	/** The review, if the stage completed. */
	Optional<QualityReview> completed();

	record Completed(QualityReview review) implements ReviewOutcome {

		public Completed {
			Objects.requireNonNull(review, "review must not be null");
		}

		@Override
		public Optional<QualityReview> completed() {
			return Optional.of(review);
		}

	}

	/**
	 * The reviewer failed in an expected way (rejected output, failed LLM call).
	 *
	 * @param reason what failed, naming exception types only, never model output
	 * @param violations contract violations of a rejected output (fields and ids only); empty otherwise
	 */
	record Unavailable(String reason, List<String> violations) implements ReviewOutcome {

		public Unavailable {
			DomainPreconditions.requireText(reason, "reason");
			violations = List.copyOf(violations);
		}

		@Override
		public Optional<QualityReview> completed() {
			return Optional.empty();
		}

	}

}
