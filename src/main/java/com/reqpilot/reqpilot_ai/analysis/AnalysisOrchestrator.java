package com.reqpilot.reqpilot_ai.analysis;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import com.reqpilot.reqpilot_ai.agent.Agent;
import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.QualityReview;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.requirement.RequirementNotFoundException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmUsage;
import com.reqpilot.reqpilot_ai.shared.llm.LlmUsageMeter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import org.springframework.stereotype.Service;

/**
 * Runs the analysis workflow as explicit, sequential Java code:
 *
 * <pre>
 * AnalysisRequest ─► Context Discovery ─► RequirementContext
 *                 ─► Business Analyst  ─► RequirementSpecification
 *                 ─► Technical &amp; QA     ─► TechnicalSpecification
 *                 ─► Quality Reviewer  ─► QualityReview
 * </pre>
 *
 * Each stage receives only the typed, validated output of the previous one (no conversation
 * history). The first failing stage stops the workflow. Every stage is timed and measured
 * ({@link AnalysisMetrics}); the analysis id is put into the logging MDC as {@code analysisId} for
 * the duration of the run, stage and agent name as {@code analysisStage} and {@code agent} while
 * a stage runs.
 *
 * <p>Not transactional on purpose: the stages call remote LLMs, so no database transaction may be
 * open around them. Synchronous: no executor, no broker. The Quality Reviewer only reports: its
 * findings never trigger a correction loop and never change earlier results, and its failure
 * (rejected output, failed LLM call) does not fail the analysis. Runs are persisted by the
 * caller ({@code report.AnalysisService}); the orchestrator itself has no database access. Model
 * ids and optional token counts of each stage are collected with {@link LlmUsageMeter}.
 */
@Service
public class AnalysisOrchestrator {

	static final String MDC_KEY = "analysisId";

	/** MDC keys set while a stage runs, so every log line of an agent and its LLM calls names it. */
	static final String MDC_STAGE = "analysisStage";

	static final String MDC_AGENT = "agent";

	private static final Logger log = LoggerFactory.getLogger(AnalysisOrchestrator.class);

	private final Agent<AnalysisRequest, RequirementContext> contextDiscovery;

	private final Agent<RequirementContext, RequirementSpecification> businessAnalyst;

	private final Agent<RequirementSpecification, TechnicalSpecification> technicalQa;

	private final Agent<TechnicalSpecification, QualityReview> qualityReviewer;

	private final AnalysisMetrics metrics;

	public AnalysisOrchestrator(Agent<AnalysisRequest, RequirementContext> contextDiscovery,
			Agent<RequirementContext, RequirementSpecification> businessAnalyst,
			Agent<RequirementSpecification, TechnicalSpecification> technicalQa,
			Agent<TechnicalSpecification, QualityReview> qualityReviewer, AnalysisMetrics metrics) {
		this.contextDiscovery = contextDiscovery;
		this.businessAnalyst = businessAnalyst;
		this.technicalQa = technicalQa;
		this.qualityReviewer = qualityReviewer;
		this.metrics = metrics;
	}

	/**
	 * @throws AnalysisFailedException if a stage fails; later stages are not run
	 */
	public AnalysisResult analyse(AnalysisRequest request) {
		return analyse(UUID.randomUUID(), request);
	}

	/**
	 * Runs the workflow under an id chosen by the caller, e.g. of an already persisted run.
	 * @throws AnalysisFailedException if a stage fails; later stages are not run
	 */
	public AnalysisResult analyse(UUID analysisId, AnalysisRequest request) {
		var run = new Run(analysisId, metrics);
		MDC.put(MDC_KEY, run.id.toString());
		try {
			log.info("Analysis started for project {} / {}", request.projectKey(), request.featureAreaCode());
			RequirementContext context = run.stage(AnalysisStage.CONTEXT_DISCOVERY, contextDiscovery, request,
					RequirementContext::promptVersion);
			RequirementSpecification specification = run.stage(AnalysisStage.BUSINESS_ANALYSIS, businessAnalyst,
					context, RequirementSpecification::promptVersion);
			TechnicalSpecification technical = run.stage(AnalysisStage.TECHNICAL_QA, technicalQa, specification,
					TechnicalSpecification::promptVersion);
			ReviewOutcome review = run.advisoryReview(qualityReviewer, technical);
			Instant finishedAt = Instant.now();
			log.info("Analysis completed in {} ms{}", finishedAt.toEpochMilli() - run.startedAt.toEpochMilli(),
					review.completed().isPresent() ? "" : " without quality review");
			return new AnalysisResult(run.id, run.startedAt, finishedAt, run.completed, technical, review);
		}
		finally {
			MDC.remove(MDC_KEY);
		}
	}

	private static final class Run {

		private final UUID id;

		private final AnalysisMetrics metrics;

		private final Instant startedAt = Instant.now();

		private final List<StageExecution> completed = new ArrayList<>();

		private Run(UUID id, AnalysisMetrics metrics) {
			this.id = id;
			this.metrics = metrics;
		}

		private <I, O> O stage(AnalysisStage stage, Agent<I, O> agent, I input, Function<O, String> promptVersion) {
			MDC.put(MDC_STAGE, stage.name());
			MDC.put(MDC_AGENT, agent.name());
			long started = System.nanoTime();
			try (LlmUsageMeter.Scope meter = LlmUsageMeter.open()) {
				O output;
				try {
					output = agent.execute(input);
				}
				catch (RuntimeException ex) {
					long durationMs = elapsedMs(started);
					// Tokens of a rejected answer were used too: they count in the metrics.
					metrics.stageFailed(stage, agent.name(), durationMs, meter.usage(), ex);
					log.warn("Stage {} ({}) failed after {} ms [{}]: {}", stage, agent.name(), durationMs,
							AnalysisMetrics.errorOf(ex), describe(ex));
					throw new AnalysisFailedException(id, stage, completed, ex);
				}
				long durationMs = elapsedMs(started);
				LlmUsage usage = meter.usage();
				completed.add(new StageExecution(stage, agent.name(), promptVersion.apply(output), durationMs, usage));
				metrics.stageCompleted(stage, agent.name(), durationMs, usage);
				log.info("Stage {} ({}) completed in {} ms ({} chat calls, tokens {})", stage, agent.name(), durationMs,
						usage.chatCalls(), usage.totalTokens() == null ? "not reported" : usage.totalTokens());
				return output;
			}
			finally {
				MDC.remove(MDC_STAGE);
				MDC.remove(MDC_AGENT);
			}
		}

		/**
		 * The Quality Reviewer is advisory: when its output is rejected or its LLM call fails, the
		 * results of the earlier stages are kept and returned without review. Unexpected exceptions
		 * (programming errors) still fail the analysis.
		 */
		private ReviewOutcome advisoryReview(Agent<TechnicalSpecification, QualityReview> agent,
				TechnicalSpecification technical) {
			try {
				return new ReviewOutcome.Completed(
						stage(AnalysisStage.QUALITY_REVIEW, agent, technical, QualityReview::promptVersion));
			}
			catch (AnalysisFailedException ex) {
				ReviewOutcome.Unavailable unavailable;
				if (ex.getCause() instanceof AgentOutputValidationException invalid) {
					unavailable = new ReviewOutcome.Unavailable(
							"Quality Reviewer output rejected (" + invalid.getViolations().size() + " violations)",
							invalid.getViolations());
				}
				else if (ex.getCause() instanceof LlmGatewayException gateway) {
					unavailable = new ReviewOutcome.Unavailable(
							"Quality Reviewer call failed (" + gateway.getClass().getSimpleName() + ")", List.of());
				}
				else {
					throw ex;
				}
				log.warn("Stage {} is advisory: continuing without quality review", AnalysisStage.QUALITY_REVIEW);
				return unavailable;
			}
		}

		/**
		 * Messages of the expected failures are safe to log by contract: they name project keys,
		 * fields, ids, exception types and HTTP statuses, never prompts, model output or provider
		 * bodies. Anything else is logged by type only (the error handler logs its stack trace).
		 */
		private static String describe(RuntimeException ex) {
			return switch (ex) {
				case AgentOutputValidationException invalid ->
					invalid.getViolations().size() + " violations: " + String.join("; ", invalid.getViolations());
				case RequirementNotFoundException notFound -> "RequirementNotFoundException: " + notFound.getMessage();
				case LlmGatewayException gateway -> gateway.getClass().getSimpleName() + ": " + gateway.getMessage();
				default -> ex.getClass().getName() + " (details in the error log)";
			};
		}

		private static long elapsedMs(long startedNanos) {
			return (System.nanoTime() - startedNanos) / 1_000_000;
		}

	}

}
