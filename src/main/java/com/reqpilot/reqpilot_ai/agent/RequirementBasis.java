package com.reqpilot.reqpilot_ai.agent;

/**
 * Why a generated requirement exists.
 */
public enum RequirementBasis {

	/**
	 * Derived from confirmed facts or confirmed sources only: no DRAFT source, no assumption,
	 * no open question.
	 */
	SOURCE_GROUNDED,

	/**
	 * Proposed by the agent: not (fully) backed by confirmed sources, citing DRAFT content, or
	 * depending on unresolved assumptions or open questions. Needs business confirmation.
	 */
	PROPOSED

}
