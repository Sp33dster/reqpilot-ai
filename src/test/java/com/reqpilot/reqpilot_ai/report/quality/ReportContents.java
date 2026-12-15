package com.reqpilot.reqpilot_ai.report.quality;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import com.reqpilot.reqpilot_ai.agent.Assumption;
import com.reqpilot.reqpilot_ai.agent.BlockedCriterion;
import com.reqpilot.reqpilot_ai.agent.ConfirmedFact;
import com.reqpilot.reqpilot_ai.agent.QualityIssue;
import com.reqpilot.reqpilot_ai.agent.QualityReview;
import com.reqpilot.reqpilot_ai.agent.ReviewQuestion;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures;
import com.reqpilot.reqpilot_ai.agent.review.QualityReviewFixtures;
import com.reqpilot.reqpilot_ai.analysis.AnalysisResult;
import com.reqpilot.reqpilot_ai.analysis.ReviewOutcome;
import com.reqpilot.reqpilot_ai.report.EngineeringReport;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.AcceptanceCriterion;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.TestScenario;
import com.reqpilot.reqpilot_ai.report.EngineeringReportAssembler;
import com.reqpilot.reqpilot_ai.report.ReportDetail;

/**
 * Mutable copy of the report content of the Technical & QA fixtures, for building invalid
 * variants. As built: F-1, BR-001/002, US-001/002, AC-001..003, TC-001..003, AC-003 blocked by Q-2,
 * a completed review without issues.
 */
final class ReportContents {

	final EngineeringReport.SourceContext sources;

	final List<EngineeringReport.ExistingRequirement> existingRequirements;

	final List<ConfirmedFact> facts;

	final List<EngineeringReport.BusinessRequirement> requirements;

	final List<EngineeringReport.UserStory> stories;

	final List<AcceptanceCriterion> criteria;

	final List<TestScenario> scenarios;

	final List<BlockedCriterion> blocked;

	final List<Assumption> assumptions;

	final EngineeringReport report;

	EngineeringReport.Review review;

	private ReportContents(QualityReview review) {
		this.report = new EngineeringReportAssembler().assemble(new AnalysisResult(UUID.randomUUID(), Instant.EPOCH,
				Instant.EPOCH, List.of(), review.technicalSpecification(), new ReviewOutcome.Completed(review)), ReportDetail.FULL);
		this.sources = report.sourceContext();
		this.existingRequirements = new ArrayList<>(sources.existingRequirements());
		this.facts = new ArrayList<>(sources.confirmedFacts());
		this.requirements = new ArrayList<>(report.generatedRequirements().businessRequirements());
		this.stories = new ArrayList<>(report.generatedRequirements().userStories());
		this.criteria = new ArrayList<>(report.generatedRequirements().acceptanceCriteria());
		this.scenarios = new ArrayList<>(report.testSpecification().testScenarios());
		this.blocked = new ArrayList<>(report.openItems().blockedCriteria());
		this.assumptions = new ArrayList<>(report.openItems().assumptions());
		this.review = report.qualityReview();
	}

	static ReportContents base() {
		return new ReportContents(QualityReviewFixtures.noIssues(TechnicalQaFixtures.technicalSpecification()));
	}

	/** Without blocked AC-003 and its pending TC-003: nothing to clarify, nothing to revise. */
	static ReportContents ready() {
		ReportContents contents = base();
		contents.criteria.removeIf(criterion -> criterion.id().equals("AC-003"));
		contents.scenarios.removeIf(scenario -> scenario.id().equals("TC-003"));
		contents.blocked.clear();
		return contents;
	}

	ReportContents with(Consumer<ReportContents> change) {
		change.accept(this);
		return this;
	}

	ReportContent content() {
		var open = report.openItems();
		return new ReportContent(
				new EngineeringReport.SourceContext(sources.project(), sources.sourcesGivenToAgents(),
						existingRequirements, sources.additionalSources(), facts),
				new EngineeringReport.GeneratedRequirements(requirements, stories, criteria,
						report.generatedRequirements().scopeBoundaries()),
				new EngineeringReport.TestSpecification(scenarios, report.testSpecification().edgeCases(),
						report.testSpecification().technicalRisks()),
				new EngineeringReport.OpenItems(open.clarificationQuestions(), open.technicalQuestions(), blocked,
						assumptions, open.knowledgeGaps(), open.unaddressedFactIds()),
				review);
	}

	static AcceptanceCriterion criterion(AcceptanceCriterion criterion, String id, String userStoryId) {
		return new AcceptanceCriterion(id, userStoryId, criterion.text(), criterion.given(), criterion.when(),
				criterion.then(), criterion.grounding(), criterion.testScenarioIds(), criterion.blockingQuestionIds());
	}

	static TestScenario scenario(TestScenario scenario, String id, String criterionId, List<String> pendingOn) {
		return new TestScenario(id, criterionId, scenario.type(), scenario.title(), scenario.given(), scenario.when(),
				scenario.then(), !pendingOn.isEmpty(), pendingOn);
	}

	static EngineeringReport.Review completedReview(List<QualityIssue> issues,
			List<ReviewQuestion> questions) {
		return new EngineeringReport.Review(EngineeringReport.ReviewStatus.COMPLETED, null, List.of(), issues,
				questions, new EngineeringReport.ReviewSummary(issues.size(), 0, 0, 0, 0, 0, List.of()));
	}

}
