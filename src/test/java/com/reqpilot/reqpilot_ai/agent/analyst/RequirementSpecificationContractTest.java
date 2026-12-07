package com.reqpilot.reqpilot_ai.agent.analyst;

import static com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystFixtures.CONTEXT;
import static com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystFixtures.CREDIT_AFTER_PAYMENT;
import static com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystFixtures.EARNING_RATE;
import static com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystFixtures.EARN_DRAFT;
import static com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystFixtures.REFUND_EFFECT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import com.reqpilot.reqpilot_ai.agent.Assumption;
import com.reqpilot.reqpilot_ai.agent.BusinessRequirement;
import com.reqpilot.reqpilot_ai.agent.ClarificationQuestion;
import com.reqpilot.reqpilot_ai.agent.GeneratedAcceptanceCriterion;
import com.reqpilot.reqpilot_ai.agent.GeneratedUserStory;
import com.reqpilot.reqpilot_ai.agent.Grounding;
import com.reqpilot.reqpilot_ai.agent.RequirementBasis;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import org.junit.jupiter.api.Test;

/**
 * Invariants enforced by {@link RequirementSpecification} itself, independent of the mapper.
 */
class RequirementSpecificationContractTest {

	private static final Grounding GROUNDED = new Grounding(RequirementBasis.SOURCE_GROUNDED, List.of("F-1"), List.of(),
			List.of(), List.of());

	private static final Grounding PROPOSED = new Grounding(RequirementBasis.PROPOSED, List.of(), List.of(),
			List.of("A-1"), List.of());

	private static final BusinessRequirement BR = new BusinessRequirement("BR-001", "Statement.", GROUNDED);

	private static final GeneratedUserStory US = new GeneratedUserStory("US-001", "BR-001", "a member", "x", "y",
			GROUNDED);

	private static final GeneratedAcceptanceCriterion AC = new GeneratedAcceptanceCriterion("AC-001", "US-001", "g",
			"w", "t", PROPOSED);

	private static final List<Assumption> ASSUMPTIONS = List.of(CREDIT_AFTER_PAYMENT);

	private static final List<ClarificationQuestion> QUESTIONS = List.of(EARNING_RATE, REFUND_EFFECT);

	@Test
	void acceptsAConsistentSpecification() {
		RequirementSpecification spec = spec(List.of(BR), List.of(US), List.of(AC), ASSUMPTIONS, QUESTIONS);

		assertThat(spec.criteriaOf("US-001")).containsExactly(AC);
	}

	@Test
	void rejectsDuplicateIdsAndBrokenRelationships() {
		assertThatThrownBy(() -> spec(List.of(BR, BR), List.of(US), List.of(AC), ASSUMPTIONS, QUESTIONS))
			.hasMessage("duplicate id BR-001");
		var orphan = new GeneratedUserStory("US-002", "BR-002", "a member", "x", "y", GROUNDED);
		assertThatThrownBy(() -> spec(List.of(BR), List.of(US, orphan), List.of(AC), ASSUMPTIONS, QUESTIONS))
			.hasMessage("US-002 refers to unknown BR-002");
		assertThatThrownBy(() -> spec(List.of(BR), List.of(US), List.of(), ASSUMPTIONS, QUESTIONS))
			.hasMessage("US-001 has no acceptance criterion");
	}

	@Test
	void rejectsDroppedContextAssumptionsOrQuestions() {
		assertThatThrownBy(() -> spec(List.of(BR), List.of(US), List.of(AC), List.of(), QUESTIONS))
			.hasMessageContaining("assumptions of the context");
		assertThatThrownBy(() -> spec(List.of(BR), List.of(US), List.of(AC), ASSUMPTIONS, List.of(EARNING_RATE)))
			.hasMessageContaining("clarification questions of the context");
	}

	@Test
	void rejectsSourceGroundedItemsWithoutConfirmedSupportOrWithAssumptions() {
		var draftOnly = new Grounding(RequirementBasis.SOURCE_GROUNDED, List.of(), List.of(EARN_DRAFT.reference()),
				List.of(), List.of());
		var br = new BusinessRequirement("BR-001", "Statement.", draftOnly);
		assertThatThrownBy(() -> spec(List.of(br), List.of(US), List.of(AC), ASSUMPTIONS, QUESTIONS))
			.hasMessage("BR-001 is source-grounded but cites a DRAFT source");
		assertThatThrownBy(() -> new Grounding(RequirementBasis.SOURCE_GROUNDED, List.of("F-1"), List.of(),
				List.of("A-1"), List.of()))
			.hasMessageContaining("must not rely on assumptions");
	}

	@Test
	void rejectsUnknownCitations() {
		var unknownFact = new BusinessRequirement("BR-001", "Statement.",
				new Grounding(RequirementBasis.PROPOSED, List.of("F-9"), List.of(), List.of(), List.of()));
		assertThatThrownBy(() -> spec(List.of(unknownFact), List.of(US), List.of(AC), ASSUMPTIONS, QUESTIONS))
			.hasMessage("BR-001 cites unknown fact F-9");
	}

	@Test
	void rejectsMalformedIds() {
		assertThatThrownBy(() -> new BusinessRequirement("BR-1", "Statement.", GROUNDED))
			.hasMessageContaining("BR-\\d{3}");
	}

	private static RequirementSpecification spec(List<BusinessRequirement> requirements,
			List<GeneratedUserStory> stories, List<GeneratedAcceptanceCriterion> criteria, List<Assumption> assumptions,
			List<ClarificationQuestion> questions) {
		return new RequirementSpecification(CONTEXT, requirements, stories, criteria, List.of(), assumptions, questions,
				List.of(), "business-analyst/v1");
	}

}
