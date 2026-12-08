package com.reqpilot.reqpilot_ai.analysis;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import com.reqpilot.reqpilot_ai.agent.Agent;
import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.requirement.RequirementNotFoundException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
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
 * </pre>
 *
 * Each stage receives only the typed, validated output of the previous one (no conversation
 * history). The first failing stage stops the workflow. Every stage is timed; the analysis id is
 * put into the logging MDC as {@code analysisId} for the duration of the run.
 *
 * <p>Not transactional on purpose: the stages call remote LLMs, so no database transaction may be
 * open around them. Synchronous: no executor, no broker. Persistence of runs and steps and the
 * Quality Reviewer stage are not implemented yet (P0.9).
 */
@Service
public class AnalysisOrchestrator {

	static final String MDC_KEY = "analysisId";

	private static final Logger log = LoggerFactory.getLogger(AnalysisOrchestrator.class);

	private final Agent<AnalysisRequest, RequirementContext> contextDiscovery;

	private final Agent<RequirementContext, RequirementSpecification> businessAnalyst;

	private final Agent<RequirementSpecification, TechnicalSpecification> technicalQa;

	public AnalysisOrchestrator(Agent<AnalysisRequest, RequirementContext> contextDiscovery,
			Agent<RequirementContext, RequirementSpecification> businessAnalyst,
			Agent<RequirementSpecification, TechnicalSpecification> technicalQa) {
		this.contextDiscovery = contextDiscovery;
		this.businessAnalyst = businessAnalyst;
		this.technicalQa = technicalQa;
	}

	/**
	 * @throws AnalysisFailedException if a stage fails; later stages are not run
	 */
	public AnalysisResult analyse(AnalysisRequest request) {
		var run = new Run(UUID.randomUUID());
		MDC.put(MDC_KEY, run.id.toString());
		try {
			log.info("Analysis started for project {} / {}", request.projectKey(), request.featureAreaCode());
			RequirementContext context = run.stage(AnalysisStage.CONTEXT_DISCOVERY, contextDiscovery, request,
					RequirementContext::promptVersion);
			RequirementSpecification specification = run.stage(AnalysisStage.BUSINESS_ANALYSIS, businessAnalyst,
					context, RequirementSpecification::promptVersion);
			TechnicalSpecification technical = run.stage(AnalysisStage.TECHNICAL_QA, technicalQa, specification,
					TechnicalSpecification::promptVersion);
			Instant finishedAt = Instant.now();
			log.info("Analysis completed in {} ms", finishedAt.toEpochMilli() - run.startedAt.toEpochMilli());
			return new AnalysisResult(run.id, run.startedAt, finishedAt, run.completed, technical);
		}
		finally {
			MDC.remove(MDC_KEY);
		}
	}

	private static final class Run {

		private final UUID id;

		private final Instant startedAt = Instant.now();

		private final List<StageExecution> completed = new ArrayList<>();

		private Run(UUID id) {
			this.id = id;
		}

		private <I, O> O stage(AnalysisStage stage, Agent<I, O> agent, I input, Function<O, String> promptVersion) {
			long started = System.nanoTime();
			O output;
			try {
				output = agent.execute(input);
			}
			catch (RuntimeException ex) {
				log.warn("Stage {} ({}) failed after {} ms: {}", stage, agent.name(), elapsedMs(started), describe(ex));
				throw new AnalysisFailedException(id, stage, completed, ex);
			}
			long durationMs = elapsedMs(started);
			completed.add(new StageExecution(stage, agent.name(), promptVersion.apply(output), durationMs));
			log.info("Stage {} ({}) completed in {} ms", stage, agent.name(), durationMs);
			return output;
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
