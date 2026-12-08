package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A generated test specification (not an executed test) for one acceptance criterion of the
 * {@link RequirementSpecification}, in Given/When/Then form.
 *
 * @param id report-scoped identifier, e.g. {@code TC-001}
 * @param acceptanceCriterionId the generated acceptance criterion it verifies, e.g. {@code AC-001}
 * @param given precondition, without "Given"
 * @param when action or event, without "When"
 * @param then expected, verifiable outcome, without "Then"; for a pending scenario only what is
 * decided, the rest is left to the open questions
 * @param pendingQuestionIds open questions (business {@code Q-n} or technical {@code TQ-n}) the
 * expected result depends on; non-empty means the expected result is not decided yet
 */
public record TestScenario(String id, String acceptanceCriterionId, TestScenarioType type, String title, String given,
		String when, String then, List<String> pendingQuestionIds) {

	public static final Pattern ID_FORMAT = Pattern.compile("TC-\\d{3}");

	public TestScenario {
		BusinessRequirement.requireId(id, ID_FORMAT);
		BusinessRequirement.requireId(acceptanceCriterionId, GeneratedAcceptanceCriterion.ID_FORMAT);
		Objects.requireNonNull(type, "type must not be null");
		requireText(title, "title");
		requireText(given, "given");
		requireText(when, "when");
		requireText(then, "then");
		pendingQuestionIds = List.copyOf(pendingQuestionIds);
	}

	/** True if the expected result depends on an undecided business or technical question. */
	public boolean isPending() {
		return !pendingQuestionIds.isEmpty();
	}

	public String text() {
		return "Given " + given + ", when " + when + ", then " + then + ".";
	}

}
