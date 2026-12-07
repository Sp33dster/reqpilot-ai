package com.reqpilot.reqpilot_ai.agent;

/**
 * One step of the analysis workflow: a typed input, one bounded piece of semantic work,
 * a validated typed output. The order of agents is decided by Java code, never by an agent.
 *
 * <p>Implementations call remote LLMs: never invoke them inside a database transaction.
 *
 * @param <I> input contract
 * @param <O> output contract, validated before it is returned
 */
public interface Agent<I, O> {

	/** Stable name, e.g. {@code context-discovery}; used in logs and persisted analysis steps. */
	String name();

	/**
	 * @throws AgentOutputValidationException if the model output violates the output contract
	 * @throws com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException if the LLM call fails
	 */
	O execute(I input);

}
