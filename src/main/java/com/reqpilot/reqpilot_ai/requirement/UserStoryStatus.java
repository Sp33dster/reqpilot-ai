package com.reqpilot.reqpilot_ai.requirement;

/**
 * Maturity of an existing user story.
 */
public enum UserStoryStatus {

	/** Agreed with the business: its content is a confirmed source fact. */
	CONFIRMED,

	/** Written down but not agreed: content may be incomplete and must not be treated as a confirmed rule. */
	DRAFT

}
