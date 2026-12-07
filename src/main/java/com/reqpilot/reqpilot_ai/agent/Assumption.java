package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.List;

import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;

/**
 * A statement an agent had to assume because no source confirms it. Assumptions are always
 * shown separately from confirmed requirements and should be turned into clarification
 * questions or confirmed by the business.
 *
 * @param id identifier unique within one analysis, e.g. {@code A-1}
 * @param statement what is assumed
 * @param rationale why the assumption was needed
 * @param basedOn existing requirements that made the assumption plausible; may be empty
 */
public record Assumption(String id, String statement, String rationale, List<SourceReference> basedOn) {

	public Assumption {
		requireText(id, "id");
		requireText(statement, "statement");
		requireText(rationale, "rationale");
		basedOn = List.copyOf(basedOn);
	}

}
