package com.reqpilot.reqpilot_ai.agent;

/** The aspect of the generated specification a {@link QualityIssue} is about. */
public enum QualityDimension {

	/** Something the brief or a confirmed source requires is not specified, or not tested. */
	COMPLETENESS,

	/** Generated items contradict each other or a confirmed source. */
	CONSISTENCY,

	/** An acceptance criterion or test scenario has no observable, verifiable outcome. */
	TESTABILITY,

	/** A link is wrong or missing, e.g. a test scenario that does not verify its criterion. */
	TRACEABILITY,

	/** An item presented as grounded in sources is not supported by them. */
	SOURCE_GROUNDEDNESS,

	/** Wording that allows more than one interpretation (e.g. "quickly", "appropriate"). */
	AMBIGUITY,

	/** A business rule (rate, limit, period, effect) that no confirmed source or decision defines. */
	UNSUPPORTED_BUSINESS_RULE

}
