package com.reqpilot.reqpilot_ai.knowledge;

/**
 * Agreement status of a knowledge document, with the same meaning as for user stories: only
 * {@code CONFIRMED} content can support confirmed facts.
 */
public enum DocumentStatus {

	/** Approved content. */
	CONFIRMED,

	/** A proposal; its content is not agreed. */
	DRAFT

}
