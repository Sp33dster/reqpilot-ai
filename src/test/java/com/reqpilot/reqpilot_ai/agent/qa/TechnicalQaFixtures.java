package com.reqpilot.reqpilot_ai.agent.qa;

import java.util.ArrayList;
import java.util.List;

import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.Assumption;
import com.reqpilot.reqpilot_ai.agent.BusinessRequirement;
import com.reqpilot.reqpilot_ai.agent.ClarificationQuestion;
import com.reqpilot.reqpilot_ai.agent.ConfirmedFact;
import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.agent.GeneratedAcceptanceCriterion;
import com.reqpilot.reqpilot_ai.agent.GeneratedUserStory;
import com.reqpilot.reqpilot_ai.agent.Grounding;
import com.reqpilot.reqpilot_ai.agent.ProjectContext;
import com.reqpilot.reqpilot_ai.agent.RequirementBasis;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.agent.ScopeBoundary;
import com.reqpilot.reqpilot_ai.agent.BlockedCriterion;
import com.reqpilot.reqpilot_ai.agent.EdgeCase;
import com.reqpilot.reqpilot_ai.agent.TechnicalQuestion;
import com.reqpilot.reqpilot_ai.agent.TechnicalRisk;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.agent.TestScenario;
import com.reqpilot.reqpilot_ai.agent.TestScenarioType;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaResponse.EdgeCaseItem;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaResponse.Question;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaResponse.Risk;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaResponse.Scenario;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference.SourceType;

/**
 * A small Business Analyst result for the loyalty demo scenario and a valid Technical &amp; QA
 * answer for it. AC-001 and AC-002 are testable; AC-003 depends on the open question Q-2.
 */
public final class TechnicalQaFixtures {

	static final ContextSource JOIN = new ContextSource(SourceReference.userStory("US-LOY-01"), null, "LOYALTY", true,
			"Join the loyalty programme", "Membership is free of charge. Guests cannot join without creating an account.");

	static final ConfirmedFact GUESTS_EXCLUDED = new ConfirmedFact("F-1", "Guests cannot join the loyalty programme.",
			List.of(new SourceReference(SourceType.USER_STORY, "US-LOY-01",
					"Guests cannot join without creating an account")));

	static final Assumption CREDIT_AFTER_PAYMENT = new Assumption("A-1", "Points are credited after payment.",
			"No source defines when points are credited.", List.of());

	static final ClarificationQuestion REFUND_EFFECT = new ClarificationQuestion("Q-2",
			"What happens to points when an order is refunded?", "No source defines the effect of refunds on points.",
			List.of());

	public static final RequirementContext CONTEXT = new RequirementContext(
			new AnalysisRequest("ECOMMERCE", "LOYALTY",
					"Customers should be able to collect loyalty points for purchases and exchange them for discounts."),
			new ProjectContext("ECOMMERCE", "Demo e-commerce platform", null, "LOYALTY", "Loyalty programme", null),
			List.of(JOIN), List.of(GUESTS_EXCLUDED), List.of(), List.of(CREDIT_AFTER_PAYMENT), List.of(REFUND_EFFECT),
			"context-discovery/v1");

	static final Grounding FROM_F1 = new Grounding(RequirementBasis.SOURCE_GROUNDED, List.of("F-1"), List.of(),
			List.of(), List.of());

	static final Grounding ON_A1 = new Grounding(RequirementBasis.PROPOSED, List.of(), List.of(), List.of("A-1"),
			List.of());

	static final Grounding ON_Q2 = new Grounding(RequirementBasis.PROPOSED, List.of(), List.of(), List.of(),
			List.of("Q-2"));

	public static final RequirementSpecification SPECIFICATION = new RequirementSpecification(CONTEXT,
			List.of(new BusinessRequirement("BR-001", "Only registered customers can be loyalty members.", FROM_F1),
					new BusinessRequirement("BR-002", "Members collect points for paid orders.", ON_A1)),
			List.of(new GeneratedUserStory("US-001", "BR-001", "a guest", "to be told that I need an account",
					"I understand how to join", FROM_F1),
					new GeneratedUserStory("US-002", "BR-002", "a member", "to collect points for my purchases",
							"I am rewarded", ON_A1)),
			List.of(new GeneratedAcceptanceCriterion("AC-001", "US-001", "a guest", "they open the loyalty section",
					"they are asked to create an account", FROM_F1),
					new GeneratedAcceptanceCriterion("AC-002", "US-002", "a member with a paid order",
							"the payment is confirmed", "points are credited to the member account", ON_A1),
					new GeneratedAcceptanceCriterion("AC-003", "US-002", "a member with credited points",
							"the order is refunded", "the points are handled as decided by the business", ON_Q2)),
			List.of(new ScopeBoundary(ScopeBoundary.Kind.OUT_OF_SCOPE, "Loyalty membership for guests.", FROM_F1)),
			List.of(CREDIT_AFTER_PAYMENT), List.of(REFUND_EFFECT), List.of(), "business-analyst/v1");

	private TechnicalQaFixtures() {
	}

	/**
	 * A valid result for {@link #SPECIFICATION}: AC-001 and AC-002 covered, AC-003 blocked by Q-2,
	 * one risk, one edge case, one technical question.
	 */
	public static TechnicalSpecification technicalSpecification() {
		return new TechnicalSpecification(SPECIFICATION,
				List.of(new TestScenario("TC-001", "AC-001", TestScenarioType.HAPPY_PATH, "Guest is asked to register",
						"a guest", "they open the loyalty section", "they are asked to create an account", List.of()),
						new TestScenario("TC-002", "AC-002", TestScenarioType.IDEMPOTENCY, "Duplicate confirmation",
								"a member whose payment confirmation arrives twice", "the second one is processed",
								"points are credited only once", List.of()),
						new TestScenario("TC-003", "AC-003", TestScenarioType.EDGE_CASE, "Refund",
								"a member with credited points", "the order is refunded",
								"the effect on points is pending Q-2", List.of("Q-2"))),
				List.of(new BlockedCriterion("AC-003", List.of("Q-2"), "Refund effect on points is undecided.")),
				List.of(new TechnicalRisk("TR-001", "Duplicate payment events may credit points twice.",
						TechnicalRisk.Severity.HIGH, "Consider deduplicating payment events.", List.of("AC-002"),
						List.of("TQ-001"))),
				List.of(new EdgeCase("EC-001", "Confirmation delivered twice.", List.of("AC-002"), List.of("TC-002"))),
				List.of(new TechnicalQuestion("TQ-001", "Which payment event triggers the credit?",
						"Only assumed (A-1).", List.of("AC-002"))),
				"technical-qa/v1");
	}

	/** Mutable lists, so tests can break single items. */
	static TechnicalQaResponse validAnswer() {
		return new TechnicalQaResponse(
				new ArrayList<>(List.of(
						new Scenario("TC-001", "AC-001", "HAPPY_PATH", "Guest is asked to register",
								"Given a guest on the loyalty page", "When they choose to join",
								"Then they are asked to create an account.", List.of()),
						new Scenario("TC-002", "AC-001", "security", "Guest cannot join through the API",
								"a guest without a session", "they call the join endpoint directly",
								"the request is rejected and no membership is created", null),
						new Scenario("TC-003", "AC-002", "HAPPY_PATH", "Points credited after payment",
								"a member with a paid order", "the payment is confirmed",
								"points are credited to the member account", List.of()),
						new Scenario("TC-004", "AC-002", "IDEMPOTENCY", "Duplicate payment confirmation",
								"a member whose payment confirmation is delivered twice",
								"the second confirmation is processed",
								"points are credited only once", List.of()),
						new Scenario("TC-005", "AC-003", "EDGE_CASE", "Refund of an order with credited points",
								"a member with points credited for an order", "the order is refunded in full",
								"the refund succeeds; the effect on points is pending Q-2", List.of("Q-2")))),
				new ArrayList<>(),
				new ArrayList<>(List.of(new Risk("TR-001", "Duplicate payment events may credit points twice.",
						"high", "Consider deduplicating payment events by event id.", List.of("AC-002"),
						List.of("TQ-001")))),
				new ArrayList<>(List.of(new EdgeCaseItem("EC-001", "Payment confirmation delivered more than once.",
						List.of("AC-002"), List.of("TC-004")))),
				new ArrayList<>(List.of(new Question("TQ-001", "Which payment event triggers the credit of points?",
						"The point in time of crediting is only assumed (A-1).", List.of("AC-002")))));
	}

}
