package com.reqpilot.reqpilot_ai.agent;

import java.util.List;

/**
 * The model answered in the right structure, but the content violates the agent's output
 * contract (missing mandatory fields, unknown source references, ...). The violations are
 * suitable for a corrective retry prompt. They name fields and source ids only, never quote
 * model output or user content.
 */
public class AgentOutputValidationException extends RuntimeException {

	private final String agentName;

	private final List<String> violations;

	public AgentOutputValidationException(String agentName, List<String> violations) {
		super(agentName + " output is invalid: " + String.join("; ", violations));
		this.agentName = agentName;
		this.violations = List.copyOf(violations);
	}

	public String getAgentName() {
		return agentName;
	}

	public List<String> getViolations() {
		return violations;
	}

}
