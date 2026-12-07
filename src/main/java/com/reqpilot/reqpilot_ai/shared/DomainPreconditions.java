package com.reqpilot.reqpilot_ai.shared;

/**
 * Argument checks shared by domain records. Kept deliberately tiny.
 */
public final class DomainPreconditions {

	private DomainPreconditions() {
	}

	/** @return the value, unchanged, if it is not null and not blank */
	public static String requireText(String value, String name) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException(name + " must not be blank");
		}
		return value;
	}

}
