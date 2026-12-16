package com.reqpilot.reqpilot_ai.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.TestcontainersConfiguration;
import com.reqpilot.reqpilot_ai.agent.AgentModels;
import com.reqpilot.reqpilot_ai.analysis.AnalysisFailedException;
import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.evaluation.GoldenDataset.GoldenCase;
import com.reqpilot.reqpilot_ai.knowledge.KnowledgeIngestionService;
import com.reqpilot.reqpilot_ai.knowledge.demo.DemoKnowledgeBase;
import com.reqpilot.reqpilot_ai.report.AnalysisFailure;
import com.reqpilot.reqpilot_ai.report.AnalysisRun;
import com.reqpilot.reqpilot_ai.report.AnalysisService;
import com.reqpilot.reqpilot_ai.report.AnalysisStorageException;
import com.reqpilot.reqpilot_ai.report.EngineeringReport;
import com.reqpilot.reqpilot_ai.report.MarkdownReportRenderer;
import com.reqpilot.reqpilot_ai.report.ReportDetail;
import com.reqpilot.reqpilot_ai.report.ReportValidationFailedException;
import com.reqpilot.reqpilot_ai.requirement.demo.DemoDatasetLoader;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Runs the golden dataset through the complete workflow with real DIAL calls (chat and embeddings),
 * the demo SQL dataset and the ingested demo knowledge base, scores every case deterministically and
 * writes the results to {@code target/evaluation/<run>.{json,md}} plus the Markdown report of every
 * completed case for human assessment ({@code target/evaluation/<run>/<case>.md}).
 *
 * <p>Disabled unless {@code REQPILOT_EVALUATION=true}; needs {@code DIAL_BASE_URL},
 * {@code DIAL_API_KEY} and Docker. The model is {@code DIAL_CHAT_MODEL} (default: the primary model).
 * This is a measurement, not a gate: it fails only if the evaluation itself cannot run.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = { "spring.ai.model.chat=openai", "spring.ai.model.embedding=openai",
		"spring.ai.vectorstore.type=pgvector", "reqpilot.knowledge.enabled=true" })
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "REQPILOT_EVALUATION", matches = "true")
class GoldenDatasetEvaluationLiveTest {

	private static final Logger log = LoggerFactory.getLogger(GoldenDatasetEvaluationLiveTest.class);

	private static final Path OUTPUT = Path.of("target", "evaluation");

	@Autowired
	private AnalysisService analyses;

	@Autowired
	private DemoDatasetLoader demoDataset;

	@Autowired
	private KnowledgeIngestionService ingestion;

	@Value("${spring.ai.openai.chat.model}")
	private String chatModel;

	@Autowired
	private AgentModels agentModels;

	@Test
	void evaluatesTheGoldenDataset() throws IOException {
		demoDataset.load();
		DemoKnowledgeBase.ingest(ingestion);
		String runId = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC).format(Instant.now())
				+ "-" + chatModel.replaceAll("[^A-Za-z0-9.-]", "_") + (modelsLabel().equals(chatModel) ? "" : "-mixed");
		Path reports = OUTPUT.resolve(runId);
		Files.createDirectories(reports);

		List<CaseScore> scores = new ArrayList<>();
		try {
			for (GoldenCase goldenCase : GoldenDataset.load().cases()) {
				CaseScore score = evaluate(goldenCase, reports);
				scores.add(score);
				log.info("Evaluation {}: {} {} as expected: {}, {} ms{}", goldenCase.id(), score.executionStatus(),
						score.reportStatus(), score.outcomeAsExpected(), score.durationMs(),
						score.evaluationError() == null ? "" : ", evaluation error " + score.evaluationError());
			}
		}
		finally {
			// written even if the run stops early: the cases already paid for are never lost
			EvaluationSummary summary = EvaluationSummary.of(modelsLabel(), scores);
			EvaluationResultWriter.write(OUTPUT, runId, summary, scores);
			log.info("Evaluation {} ({} cases) written to {}: {}", runId, scores.size(), OUTPUT.toAbsolutePath(),
					summary.targets());
		}
		assertThat(OUTPUT.resolve(runId + ".md")).exists();
	}

	/**
	 * One case. Expected failures are scored from the stored run. Any other exception is recorded as an
	 * evaluation error of this case (exception type only), and the evaluation continues.
	 */
	private CaseScore evaluate(GoldenCase goldenCase, Path reports) throws IOException {
		@Nullable EngineeringReport report = null;
		@Nullable UUID id = null;
		@Nullable RuntimeException unexpected = null;
		try {
			report = analyses.analyse(goldenCase.request().toAnalysisRequest());
			id = report.analysisId();
		}
		catch (AnalysisFailedException ex) {
			id = ex.getAnalysisId();
		}
		catch (ReportValidationFailedException ex) {
			id = ex.getAnalysisId();
		}
		catch (AnalysisStorageException ex) {
			id = ex.getAnalysisId();
		}
		catch (RuntimeException ex) {
			unexpected = ex;
		}
		if (unexpected != null) {
			// the service does not expose the id of a run that failed unexpectedly: scored without a run
			var run = new AnalysisRun(UUID.randomUUID(), goldenCase.request().projectId(),
					goldenCase.request().featureArea(), goldenCase.request().featureBrief(), ExecutionStatus.FAILED, null,
					List.of(), List.of(), List.of(), AnalysisFailure.of(null, unexpected), Instant.now(), null, null, null);
			return EvaluationScorer.score(goldenCase, run, null).withEvaluationError(unexpected.getClass().getName());
		}
		if (report != null) {
			Files.writeString(reports.resolve(goldenCase.id() + ".md"),
					MarkdownReportRenderer.render(analyses.report(id, ReportDetail.FULL)), StandardCharsets.UTF_8);
		}
		return EvaluationScorer.score(goldenCase, analyses.run(id), report);
	}

	/** The default chat model, or the model of every agent when they differ (reqpilot.agents.models.*). */
	private String modelsLabel() {
		var models = new LinkedHashMap<String, String>();
		models.put("context-discovery", effective(agentModels.contextDiscovery()));
		models.put("business-analyst", effective(agentModels.businessAnalyst()));
		models.put("technical-qa", effective(agentModels.technicalQa()));
		models.put("quality-reviewer", effective(agentModels.qualityReviewer()));
		return models.values().stream().allMatch(chatModel::equals) ? chatModel : models.toString();
	}

	private String effective(@Nullable String model) {
		return model == null ? chatModel : model;
	}

}
