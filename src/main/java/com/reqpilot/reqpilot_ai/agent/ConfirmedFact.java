package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.List;

import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;

/**
 * A statement backed by at least one confirmed source. The reference that contains the
 * supporting verbatim quote carries it as {@link SourceReference#excerpt()}.
 *
 * @param id identifier unique within one analysis, e.g. {@code F-1}
 */
public record ConfirmedFact(String id, String statement, List<SourceReference> sources) {

	public ConfirmedFact {
		requireText(id, "id");
		requireText(statement, "statement");
		sources = List.copyOf(sources);
		if (sources.isEmpty()) {
			throw new IllegalArgumentException("a confirmed fact needs at least one source");
		}
	}

}
