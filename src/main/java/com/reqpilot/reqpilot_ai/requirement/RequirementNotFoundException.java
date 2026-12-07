package com.reqpilot.reqpilot_ai.requirement;

/**
 * The requested project or feature area does not exist.
 */
public class RequirementNotFoundException extends RuntimeException {

	public RequirementNotFoundException(String message) {
		super(message);
	}

}
