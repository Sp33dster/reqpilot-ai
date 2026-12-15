package com.reqpilot.reqpilot_ai.report;

import java.util.UUID;

/**
 * The run was started, but its result could not be stored (the database failed while the agents
 * ran or when the report was written). The run is stored as {@code FAILED} if the database is
 * reachable again; otherwise it stays unfinished until the next start marks it
 * {@code INTERRUPTED}.
 *
 * <p>Carries no cause on purpose: SQL exception messages may quote row values (the feature brief,
 * report content). The message names the exception type and SQLState only.
 */
public class AnalysisStorageException extends RuntimeException {

	private final UUID analysisId;

	public AnalysisStorageException(UUID analysisId, String message) {
		super(message);
		this.analysisId = analysisId;
	}

	public UUID getAnalysisId() {
		return analysisId;
	}

}
