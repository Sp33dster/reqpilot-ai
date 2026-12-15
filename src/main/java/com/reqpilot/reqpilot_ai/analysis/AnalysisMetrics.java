package com.reqpilot.reqpilot_ai.analysis;

import java.time.Duration;

import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.requirement.RequirementNotFoundException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmUsage;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.jspecify.annotations.Nullable;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * Micrometer metrics of the analysis workflow, served by Actuator ({@code /actuator/metrics}):
 *
 * <ul>
 * <li>{@value #STAGE}: timer per stage, tags {@code stage}, {@code agent}, {@code outcome}
 * ({@code success}/{@code failure}) and {@code error} (failure class, {@code none} on success);</li>
 * <li>{@value #WORKFLOW}: timer per run, tags {@code outcome} (execution status), {@code report.status}
 * and {@code failure} (stored failure type);</li>
 * <li>{@value #TOKENS}: counter of tokens per stage and {@code type} ({@code prompt}/{@code completion}),
 * incremented only with counts the provider reported, never with estimates;</li>
 * <li>{@value #CALLS}: counter of chat calls per stage, tag {@code usage} ({@code reported}/{@code unknown}),
 * so unreported tokens are visible instead of silently missing.</li>
 * </ul>
 * Tags are bounded enums and agent names: never ids, model output or user input. No costs are
 * computed: prices are not known to the application.
 */
@Component
public class AnalysisMetrics {

	public static final String STAGE = "reqpilot.analysis.stage";

	public static final String WORKFLOW = "reqpilot.analysis";

	public static final String TOKENS = "reqpilot.llm.tokens";

	public static final String CALLS = "reqpilot.llm.calls";

	static final String NONE = "none";

	private final MeterRegistry registry;

	public AnalysisMetrics(MeterRegistry registry) {
		this.registry = registry;
	}

	void stageCompleted(AnalysisStage stage, String agent, long durationMs, LlmUsage usage) {
		stageTimer(stage, agent, "success", NONE).record(Duration.ofMillis(durationMs));
		recordUsage(stage, usage);
	}

	void stageFailed(AnalysisStage stage, String agent, long durationMs, LlmUsage usage, Throwable failure) {
		stageTimer(stage, agent, "failure", errorOf(failure)).record(Duration.ofMillis(durationMs));
		recordUsage(stage, usage);
	}

	/**
	 * @param reportStatus report status of a completed run, {@code null} otherwise
	 * @param failureType stored failure type of a failed run, {@code null} otherwise
	 */
	public void workflowFinished(ExecutionStatus outcome, @Nullable String reportStatus,
			@Nullable String failureType, long durationMs) {
		Timer.builder(WORKFLOW)
			.description("Duration of an analysis run, from start to the stored final state")
			.tag("outcome", outcome.name())
			.tag("report.status", reportStatus == null ? NONE : reportStatus)
			.tag("failure", failureType == null ? NONE : failureType)
			.register(registry)
			.record(Duration.ofMillis(durationMs));
	}

	/** Bounded failure class for tags and logs; never an exception message. */
	public static String errorOf(@Nullable Throwable failure) {
		return switch (failure) {
			case LlmGatewayException gateway -> gateway.getReason().name();
			case AgentOutputValidationException ignored -> "OUTPUT_REJECTED";
			case RequirementNotFoundException ignored -> "NOT_FOUND";
			case DataAccessException ignored -> "DATABASE";
			case null, default -> "UNEXPECTED";
		};
	}

	private Timer stageTimer(AnalysisStage stage, String agent, String outcome, String error) {
		return Timer.builder(STAGE)
			.description("Duration of one workflow stage (one agent)")
			.tag("stage", stage.name())
			.tag("agent", agent)
			.tag("outcome", outcome)
			.tag("error", error)
			.register(registry);
	}

	private void recordUsage(AnalysisStage stage, LlmUsage usage) {
		if (usage.chatCalls() > 0) {
			Counter.builder(CALLS)
				.description("Completed chat calls, by whether the provider reported token usage")
				.tag("stage", stage.name())
				.tag("usage", usage.promptTokens() == null ? "unknown" : "reported")
				.register(registry)
				.increment(usage.chatCalls());
		}
		increment(stage, "prompt", usage.promptTokens());
		increment(stage, "completion", usage.completionTokens());
	}

	private void increment(AnalysisStage stage, String type, @Nullable Long tokens) {
		if (tokens != null) {
			Counter.builder(TOKENS)
				.description("Tokens reported by the model provider; unreported usage is not counted")
				.baseUnit("tokens")
				.tag("stage", stage.name())
				.tag("type", type)
				.register(registry)
				.increment(tokens);
		}
	}

}
