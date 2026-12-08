package com.reqpilot.reqpilot_ai.analysis;

/**
 * Stages of the analysis workflow, in execution order. The Quality Reviewer (stage 4) is not
 * implemented yet: every analysis is preliminary until it is.
 */
public enum AnalysisStage {

	/** Agent 1: existing requirements, confirmed facts, gaps, assumptions, questions. */
	CONTEXT_DISCOVERY,

	/** Agent 2: business requirements, user stories, acceptance criteria. */
	BUSINESS_ANALYSIS,

	/** Agent 3: test scenarios, blocked criteria, risks, edge cases, technical questions. */
	TECHNICAL_QA

}
