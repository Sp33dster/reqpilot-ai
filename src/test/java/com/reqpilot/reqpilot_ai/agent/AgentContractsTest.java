package com.reqpilot.reqpilot_ai.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;

import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import org.junit.jupiter.api.Test;

class AgentContractsTest {

	private static final ContextSource JOIN = new ContextSource(SourceReference.userStory("US-LOY-01"), null,
			"LOYALTY", true, "Join the loyalty programme. Membership is free of charge.");

	private static final ContextSource EARN_DRAFT = new ContextSource(SourceReference.userStory("US-LOY-03"), null,
			"LOYALTY", false, "Collect points for purchases.");

	private static final AnalysisRequest REQUEST = new AnalysisRequest("ECOMMERCE", "LOYALTY", "Loyalty points.");

	private static final String DEMO_SCENARIO = "Customers should be able to collect loyalty points for purchases and exchange them for discounts.";

	@Test
	void acceptsPrimaryDemoScenario() {
		var request = new AnalysisRequest("ECOMMERCE", "LOYALTY", DEMO_SCENARIO);

		assertThat(request.featureDescription()).isEqualTo(DEMO_SCENARIO);
	}

	@Test
	void rejectsBlankOrOversizedFeatureDescription() {
		assertThatThrownBy(() -> new AnalysisRequest("ECOMMERCE", "LOYALTY", " "))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new AnalysisRequest("ECOMMERCE", "LOYALTY",
				"x".repeat(AnalysisRequest.MAX_FEATURE_DESCRIPTION_LENGTH + 1)))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void clarificationQuestionKeepsImmutableSourceReferences() {
		var sources = new ArrayList<>(List.of(SourceReference.userStory("US-LOY-03")));
		var question = new ClarificationQuestion("Q-1", "How many points are earned per currency unit spent?",
				"US-LOY-03 records the earning rate as undecided.", sources);

		sources.clear();

		assertThat(question.relatedSources()).containsExactly(SourceReference.userStory("US-LOY-03"));
		assertThatThrownBy(() -> question.relatedSources().clear()).isInstanceOf(UnsupportedOperationException.class);
	}

	@Test
	void assumptionRequiresStatementAndRationale() {
		assertThatThrownBy(() -> new Assumption("A-1", "", "No source defines it.", List.of()))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(new Assumption("A-1", "Points are earned only by registered members.", "Guests cannot join.",
				List.of(SourceReference.acceptanceCriterion("US-LOY-01-AC2"))).basedOn())
			.hasSize(1);
	}

	@Test
	void sourceReferenceRequiresIdentifierAndNormalisesBlankExcerpt() {
		assertThatThrownBy(() -> SourceReference.userStory(" ")).isInstanceOf(IllegalArgumentException.class);
		assertThat(new SourceReference(SourceReference.SourceType.USER_STORY, "US-1", "  ").excerpt()).isNull();
	}

	@Test
	void requirementContextKeepsTheRequestAndAcceptsReferencesToProvidedSources() {
		var fact = new ConfirmedFact("F-1", "Membership is free.", List.of(JOIN.reference()));
		var gap = new KnowledgeGap("G-1", "The earning rate is not defined.", List.of(EARN_DRAFT.reference()));

		RequirementContext context = context(List.of(fact), List.of(gap));

		assertThat(context.request()).isEqualTo(REQUEST);
		assertThat(context.confirmedFacts()).containsExactly(fact);
	}

	@Test
	void requirementContextRejectsUnknownSourceReferences() {
		var unknownId = new KnowledgeGap("G-1", "Gap", List.of(SourceReference.userStory("US-LOY-99")));
		var wrongType = new KnowledgeGap("G-1", "Gap", List.of(SourceReference.acceptanceCriterion("US-LOY-01")));

		assertThatThrownBy(() -> context(List.of(), List.of(unknownId))).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("US-LOY-99");
		assertThatThrownBy(() -> context(List.of(), List.of(wrongType))).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void requirementContextRejectsConfirmedFactsWithoutConfirmedSource() {
		var draftOnly = new ConfirmedFact("F-1", "Points are earned on purchases.", List.of(EARN_DRAFT.reference()));

		assertThatThrownBy(() -> context(List.of(draftOnly), List.of())).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("no confirmed source");
		assertThatThrownBy(() -> new ConfirmedFact("F-1", "Statement", List.of()))
			.isInstanceOf(IllegalArgumentException.class);
	}

	private static RequirementContext context(List<ConfirmedFact> facts, List<KnowledgeGap> gaps) {
		var project = new ProjectContext("ECOMMERCE", "Shop", null, "LOYALTY", "Loyalty", null);
		return new RequirementContext(REQUEST, project, List.of(JOIN, EARN_DRAFT), facts, gaps, List.of(), List.of(),
				"context-discovery/v1");
	}

}
