package com.reqpilot.reqpilot_ai.agent;

import java.util.List;
import java.util.Objects;

import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;

/**
 * Traceability of one generated item: what it is based on. A source-grounded item relies on no
 * assumption and depends on no open question.
 *
 * @param basis source-grounded or proposed
 * @param factIds confirmed facts of the {@link RequirementContext} the item is derived from
 * @param sources source references: those of the cited facts (with their excerpts) and the
 * directly cited sources
 * @param assumptionIds unresolved assumptions the item relies on
 * @param questionIds open clarification questions the item depends on
 */
public record Grounding(RequirementBasis basis, List<String> factIds, List<SourceReference> sources,
		List<String> assumptionIds, List<String> questionIds) {

	public Grounding {
		Objects.requireNonNull(basis, "basis must not be null");
		factIds = List.copyOf(factIds);
		sources = List.copyOf(sources);
		assumptionIds = List.copyOf(assumptionIds);
		questionIds = List.copyOf(questionIds);
		if (basis == RequirementBasis.SOURCE_GROUNDED) {
			if (!assumptionIds.isEmpty() || !questionIds.isEmpty()) {
				throw new IllegalArgumentException(
						"a source-grounded item must not rely on assumptions or open questions");
			}
			if (factIds.isEmpty() && sources.isEmpty()) {
				throw new IllegalArgumentException("a source-grounded item needs a fact or a source");
			}
		}
	}

	public boolean isSourceGrounded() {
		return basis == RequirementBasis.SOURCE_GROUNDED;
	}

}
