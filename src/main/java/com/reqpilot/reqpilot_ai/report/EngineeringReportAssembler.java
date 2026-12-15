package com.reqpilot.reqpilot_ai.report;

import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.reqpilot.reqpilot_ai.agent.BlockedCriterion;
import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.agent.GeneratedAcceptanceCriterion;
import com.reqpilot.reqpilot_ai.agent.GeneratedUserStory;
import com.reqpilot.reqpilot_ai.agent.Grounding;
import com.reqpilot.reqpilot_ai.agent.QualityIssue;
import com.reqpilot.reqpilot_ai.agent.QualityReview;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.agent.TestScenario;
import com.reqpilot.reqpilot_ai.analysis.AnalysisResult;
import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.analysis.ReviewOutcome;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.ReportStatus;
import com.reqpilot.reqpilot_ai.report.quality.ReportContent;
import com.reqpilot.reqpilot_ai.report.quality.ReportQualityGate;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import org.jspecify.annotations.Nullable;

import org.springframework.stereotype.Component;

/**
 * Builds the {@link EngineeringReport} of a completed analysis. It copies ids, texts, source
 * references and open questions from the agent outputs, computes links and coverage, and runs the
 * {@link ReportQualityGate} on the complete source context (so the status never depends on the
 * requested detail), which decides the status. It never calls an LLM and never adds business content of its own. With
 * {@link ReportDetail#SUMMARY} only the cited sources are listed; ids in the report always resolve.
 */
@Component
public class EngineeringReportAssembler {

	/**
	 * @throws ReportValidationFailedException if the report is structurally unusable
	 */
	public EngineeringReport assemble(AnalysisResult result, ReportDetail detail) {
		TechnicalSpecification technical = result.technicalSpecification();
		RequirementSpecification specification = result.requirementSpecification();
		RequirementContext context = result.requirementContext();

		List<EngineeringReport.Stage> stages = result.stages()
			.stream()
			.map(stage -> new EngineeringReport.Stage(stage.stage(), stage.agent(), stage.promptVersion(),
					stage.durationMs()))
			.toList();
		var request = new EngineeringReport.Request(context.request().projectKey(),
				context.request().featureAreaCode(), context.request().featureDescription());

		EngineeringReport.SourceContext allSources = sourceContext(context, null);
		EngineeringReport.GeneratedRequirements generated = generated(specification, technical);
		EngineeringReport.TestSpecification tests = testSpecification(technical);
		EngineeringReport.OpenItems openItems = openItems(technical);
		EngineeringReport.Review review = review(result.qualityReview());
		ReportQualityGate.Result gate = ReportQualityGate
			.evaluate(new ReportContent(allSources, generated, tests, openItems, review));
		if (gate.resolution().executionStatus() == ExecutionStatus.FAILED) {
			throw new ReportValidationFailedException(result.analysisId(), gate.issues());
		}
		ReportStatus status = gate.resolution().reportStatus();
		return new EngineeringReport(result.analysisId(), ExecutionStatus.COMPLETED, status, status.note(),
				result.startedAt(), result.finishedAt(), request, stages,
				detail == ReportDetail.FULL ? allSources
						: sourceContext(context, citedSourceIds(technical, result.qualityReview())),
				generated, tests, openItems, coverage(technical), review,
				new EngineeringReport.QualityGate(gate.issues(), gate.unresolvedQuestions(), ReportQualityGate.NOTE),
				gate.traceability());
	}

	/**
	 * @param shownIds the sources to list; {@code null} lists all of them
	 */
	private static EngineeringReport.SourceContext sourceContext(RequirementContext context,
			@Nullable Set<String> shownIds) {
		var project = new EngineeringReport.Project(context.project().projectKey(), context.project().projectName(),
				context.project().featureAreaCode(), context.project().featureAreaName());
		List<ContextSource> shown = context.sources()
			.stream()
			.filter(source -> shownIds == null || shownIds.contains(source.id()))
			.toList();
		List<EngineeringReport.ExistingRequirement> existing = shown.stream()
			.filter(EngineeringReportAssembler::isRequirement)
			.map(EngineeringReportAssembler::existingRequirement)
			.toList();
		List<EngineeringReport.AdditionalSource> additional = shown.stream()
			.filter(source -> !isRequirement(source))
			.map(source -> new EngineeringReport.AdditionalSource(source.id(), source.reference().type(),
					source.confirmed(), source.title(), source.text()))
			.toList();
		return new EngineeringReport.SourceContext(project, context.sources().size(), existing, additional,
				context.confirmedFacts());
	}

	/** Every source id referenced by a fact, gap, assumption, question, generated item or quality issue. */
	private static Set<String> citedSourceIds(TechnicalSpecification technical, ReviewOutcome review) {
		RequirementSpecification specification = technical.specification();
		RequirementContext context = specification.context();
		Stream<SourceReference> references = Stream.of(
				context.confirmedFacts().stream().flatMap(fact -> fact.sources().stream()),
				context.knowledgeGaps().stream().flatMap(gap -> gap.relatedSources().stream()),
				specification.assumptions().stream().flatMap(assumption -> assumption.basedOn().stream()),
				specification.clarificationQuestions().stream().flatMap(question -> question.relatedSources().stream()),
				specification.businessRequirements().stream().flatMap(item -> item.grounding().sources().stream()),
				specification.userStories().stream().flatMap(item -> item.grounding().sources().stream()),
				specification.acceptanceCriteria().stream().flatMap(item -> item.grounding().sources().stream()),
				specification.scopeBoundaries().stream().flatMap(item -> item.grounding().sources().stream()),
				review.completed()
					.stream()
					.flatMap(completed -> completed.issues().stream())
					.flatMap(issue -> issue.supportingSources().stream()))
			.flatMap(Function.identity());
		return references.map(SourceReference::sourceId).collect(Collectors.toSet());
	}

	private static boolean isRequirement(ContextSource source) {
		return switch (source.reference().type()) {
			case USER_STORY, ACCEPTANCE_CRITERION -> true;
			case DOCUMENT_CHUNK -> false;
		};
	}

	private static EngineeringReport.ExistingRequirement existingRequirement(ContextSource source) {
		return new EngineeringReport.ExistingRequirement(source.id(), source.reference().type(),
				source.confirmed() ? "CONFIRMED" : "DRAFT", source.parentId(), source.featureAreaCode(), source.title(),
				source.text());
	}

	private static EngineeringReport.GeneratedRequirements generated(RequirementSpecification specification,
			TechnicalSpecification technical) {
		return new EngineeringReport.GeneratedRequirements(
				specification.businessRequirements()
					.stream()
					.map(requirement -> new EngineeringReport.BusinessRequirement(requirement.id(),
							requirement.statement(), grounding(requirement.grounding())))
					.toList(),
				specification.userStories().stream().map(EngineeringReportAssembler::story).toList(),
				specification.acceptanceCriteria().stream().map(criterion -> criterion(criterion, technical)).toList(),
				specification.scopeBoundaries()
					.stream()
					.map(scope -> new EngineeringReport.ScopeBoundary(scope.kind().name(), scope.description(),
							grounding(scope.grounding())))
					.toList());
	}

	private static EngineeringReport.UserStory story(GeneratedUserStory story) {
		return new EngineeringReport.UserStory(story.id(), story.businessRequirementId(), story.text(), story.role(),
				story.capability(), story.benefit(), grounding(story.grounding()));
	}

	private static EngineeringReport.AcceptanceCriterion criterion(GeneratedAcceptanceCriterion criterion,
			TechnicalSpecification technical) {
		List<String> scenarioIds = technical.scenariosFor(criterion.id()).stream().map(TestScenario::id).toList();
		List<String> blockingQuestionIds = technical.blockedCriteria()
			.stream()
			.filter(blocked -> blocked.acceptanceCriterionId().equals(criterion.id()))
			.flatMap(blocked -> blocked.questionIds().stream())
			.toList();
		return new EngineeringReport.AcceptanceCriterion(criterion.id(), criterion.userStoryId(), criterion.text(),
				criterion.given(), criterion.when(), criterion.then(), grounding(criterion.grounding()), scenarioIds,
				blockingQuestionIds);
	}

	private static EngineeringReport.Grounding grounding(Grounding grounding) {
		return new EngineeringReport.Grounding(grounding.basis().name(), grounding.factIds(), grounding.sources(),
				grounding.assumptionIds(), grounding.questionIds());
	}

	private static EngineeringReport.TestSpecification testSpecification(TechnicalSpecification technical) {
		List<EngineeringReport.TestScenario> scenarios = technical.testScenarios()
			.stream()
			.map(scenario -> new EngineeringReport.TestScenario(scenario.id(), scenario.acceptanceCriterionId(),
					scenario.type().name(), scenario.title(), scenario.given(), scenario.when(), scenario.then(),
					scenario.isPending(), scenario.pendingQuestionIds()))
			.toList();
		return new EngineeringReport.TestSpecification(scenarios, technical.edgeCases(), technical.risks());
	}

	private static EngineeringReport.OpenItems openItems(TechnicalSpecification technical) {
		RequirementSpecification specification = technical.specification();
		return new EngineeringReport.OpenItems(specification.clarificationQuestions(),
				technical.technicalQuestions(), technical.blockedCriteria(), specification.assumptions(),
				specification.context().knowledgeGaps(), specification.unaddressedFactIds());
	}

	private static EngineeringReport.Coverage coverage(TechnicalSpecification technical) {
		List<String> criterionIds = technical.specification()
			.acceptanceCriteria()
			.stream()
			.map(GeneratedAcceptanceCriterion::id)
			.toList();
		Set<String> blocked = technical.blockedCriteria()
			.stream()
			.map(BlockedCriterion::acceptanceCriterionId)
			.collect(Collectors.toSet());
		long covered = criterionIds.stream()
			.filter(id -> !blocked.contains(id) && !technical.scenariosFor(id).isEmpty())
			.count();
		List<String> uncovered = criterionIds.stream()
			.filter(id -> !blocked.contains(id) && technical.scenariosFor(id).isEmpty())
			.toList();
		return new EngineeringReport.Coverage(criterionIds.size(), (int) covered, blocked.size(), uncovered);
	}

	private static EngineeringReport.Review review(ReviewOutcome outcome) {
		return switch (outcome) {
			case ReviewOutcome.Completed completed -> review(completed.review());
			case ReviewOutcome.Unavailable unavailable -> new EngineeringReport.Review(
					EngineeringReport.ReviewStatus.UNAVAILABLE, unavailable.reason(), unavailable.violations(), List.of(),
					List.of(), new EngineeringReport.ReviewSummary(0, 0, 0, 0, 0, 0, List.of()));
		};
	}

	private static EngineeringReport.Review review(QualityReview review) {
		Set<String> affected = review.issues()
			.stream()
			.flatMap(issue -> issue.affectedArtifactIds().stream())
			.collect(Collectors.toSet());
		List<String> affectedInReportOrder = QualityReview.artifactIds(review.technicalSpecification())
			.stream()
			.filter(affected::contains)
			.toList();
		var summary = new EngineeringReport.ReviewSummary(review.issues().size(),
				(int) review.count(QualityIssue.Severity.CRITICAL), (int) review.count(QualityIssue.Severity.MAJOR),
				(int) review.count(QualityIssue.Severity.MINOR), (int) review.count(QualityIssue.Kind.ARTIFACT_DEFECT),
				(int) review.count(QualityIssue.Kind.BUSINESS_CLARIFICATION), affectedInReportOrder);
		return new EngineeringReport.Review(EngineeringReport.ReviewStatus.COMPLETED, null, List.of(), review.issues(),
				review.unresolvedQuestions(), summary);
	}

}
