package com.reqpilot.reqpilot_ai.agent.analyst;

import java.util.ArrayList;
import java.util.List;

import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.Assumption;
import com.reqpilot.reqpilot_ai.agent.ClarificationQuestion;
import com.reqpilot.reqpilot_ai.agent.ConfirmedFact;
import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.agent.KnowledgeGap;
import com.reqpilot.reqpilot_ai.agent.ProjectContext;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystResponse.Criterion;
import com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystResponse.NewAssumption;
import com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystResponse.NewQuestion;
import com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystResponse.Requirement;
import com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystResponse.Scope;
import com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystResponse.Story;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference.SourceType;

/**
 * A small Context Discovery result for the loyalty demo scenario and a valid model answer for it.
 */
final class BusinessAnalystFixtures {

	static final AnalysisRequest REQUEST = new AnalysisRequest("ECOMMERCE", "LOYALTY",
			"Customers should be able to collect loyalty points for purchases and exchange them for discounts.");

	static final ContextSource JOIN = new ContextSource(SourceReference.userStory("US-LOY-01"), null, "LOYALTY", true,
			"Join the loyalty programme", "Membership is free of charge. Guests cannot join without creating an account.");

	static final ContextSource EARN_DRAFT = new ContextSource(SourceReference.userStory("US-LOY-03"), null, "LOYALTY",
			false, "Collect points for purchases", "Open question: the earning rate has not been decided yet.");

	static final ContextSource REFUND = new ContextSource(SourceReference.userStory("US-PAY-03"), null, "PAYMENT", true,
			"Refund a cancelled order", "I want to refund the full amount of a cancelled order.");

	static final ConfirmedFact GUESTS_EXCLUDED = new ConfirmedFact("F-1", "Guests cannot join the loyalty programme.",
			List.of(new SourceReference(SourceType.USER_STORY, "US-LOY-01",
					"Guests cannot join without creating an account")));

	static final ConfirmedFact FULL_REFUND = new ConfirmedFact("F-2", "Cancelled orders are refunded in full.",
			List.of(new SourceReference(SourceType.USER_STORY, "US-PAY-03", "refund the full amount")));

	static final Assumption CREDIT_AFTER_PAYMENT = new Assumption("A-1", "Points are credited after payment.",
			"No source defines when points are credited.", List.of());

	static final ClarificationQuestion EARNING_RATE = new ClarificationQuestion("Q-1",
			"How many points does a member earn per currency unit?", "US-LOY-03 records the rate as open.",
			List.of(EARN_DRAFT.reference()));

	static final ClarificationQuestion REFUND_EFFECT = new ClarificationQuestion("Q-2",
			"What happens to points when an order is refunded?", "US-PAY-03 defines refunds but not points.",
			List.of(REFUND.reference()));

	static final RequirementContext CONTEXT = new RequirementContext(REQUEST,
			new ProjectContext("ECOMMERCE", "Demo e-commerce platform", null, "LOYALTY", "Loyalty programme", null),
			List.of(JOIN, EARN_DRAFT, REFUND), List.of(GUESTS_EXCLUDED, FULL_REFUND),
			List.of(new KnowledgeGap("G-1", "The earning rate is not defined.", List.of(EARN_DRAFT.reference()))),
			List.of(CREDIT_AFTER_PAYMENT), List.of(EARNING_RATE, REFUND_EFFECT), "context-discovery/v1");

	private BusinessAnalystFixtures() {
	}

	/** Mutable lists, so tests can break single items. */
	static BusinessAnalystResponse validAnswer() {
		return new BusinessAnalystResponse(
				new ArrayList<>(List.of(
						new Requirement("BR-001", "Only registered customers can be loyalty members.", "SOURCE_GROUNDED",
								List.of("F-1"), List.of(), List.of(), null),
						new Requirement("BR-002", "Members collect points for paid orders at the business-defined rate.",
								"PROPOSED", List.of(), List.of("US-LOY-03"), List.of("A-1"), null))),
				new ArrayList<>(List.of(
						new Story("US-001", "BR-001", "As a guest", "I want to be told that I need an account",
								"so that I understand how to join.", "SOURCE_GROUNDED", List.of("F-1"), List.of(),
								List.of(), null),
						new Story("US-002", "BR-002", "a loyalty member", "to collect points for my purchases",
								"I am rewarded", "SOURCE_GROUNDED", List.of(), List.of("US-LOY-03"), List.of("A-1"), null))),
				new ArrayList<>(List.of(
						new Criterion("AC-001", "US-001", "Given a guest at checkout", "they open the loyalty section",
								"Then they are asked to create an account.", "SOURCE_GROUNDED", List.of("F-1"),
								List.of(), List.of(), null),
						new Criterion("AC-002", "US-002", "a member with a paid order", "the payment is authorised",
								"points are credited at the rate defined by the business (Q-1)", "PROPOSED", List.of(),
								List.of(), List.of("A-1"), List.of("Q-1")),
						new Criterion("AC-003", "US-002", "a member", "the order is cancelled and refunded in full",
								"the points are handled as decided by the business (Q-2)", "PROPOSED", List.of("F-2"),
								List.of(), List.of(), List.of("Q-2")))),
				new ArrayList<>(List.of(
						new Scope("IN_SCOPE", "Collecting points for orders of members.", "PROPOSED", List.of(),
								List.of(), List.of(), null),
						new Scope("out_of_scope", "Loyalty membership for guests.", "SOURCE_GROUNDED", List.of("F-1"),
								List.of(), List.of(), null))),
				new ArrayList<>(List.of(new NewAssumption("A-2", "Points are whole numbers.", "Simplest model.",
						List.of()))),
				new ArrayList<>(List.of(new NewQuestion("Q-3", "Can points be combined with a discount code?",
						"Only one discount code per order is allowed today.", List.of()))));
	}

}
