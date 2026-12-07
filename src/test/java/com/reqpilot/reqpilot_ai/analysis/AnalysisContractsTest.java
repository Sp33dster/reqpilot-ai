package com.reqpilot.reqpilot_ai.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;

import com.reqpilot.reqpilot_ai.agent.Assumption;
import com.reqpilot.reqpilot_ai.agent.ClarificationQuestion;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import org.junit.jupiter.api.Test;

class AnalysisContractsTest {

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

}
