package com.reqpilot.reqpilot_ai.report;

import java.util.UUID;

/** No analysis run with this id exists. */
public class AnalysisNotFoundException extends RuntimeException {

	public AnalysisNotFoundException(UUID analysisId) {
		super("Analysis " + analysisId + " does not exist");
	}

}
