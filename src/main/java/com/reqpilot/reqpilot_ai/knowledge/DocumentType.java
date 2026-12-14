package com.reqpilot.reqpilot_ai.knowledge;

/** Kind of knowledge document; stored as chunk metadata and usable as a retrieval filter. */
public enum DocumentType {

	/** Business rules approved by product management. */
	BUSINESS_RULES,

	/** Team processes, e.g. the Definition of Ready. */
	PROCESS_GUIDELINE,

	/** Technical conventions, e.g. API guidelines. */
	TECHNICAL_GUIDELINE,

	/** Quality and testing standards. */
	QUALITY_STANDARD

}
