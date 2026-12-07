package com.reqpilot.reqpilot_ai.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import org.junit.jupiter.api.Test;

/**
 * {@link PromptData} output is part of the versioned prompts: these keys, their order and the null
 * handling are what {@code context-discovery/v1} was released with.
 */
class PromptDataTest {

	@Test
	void writesAllProjectFieldsIncludingEmptyDescriptions() {
		var project = new ProjectContext("SHOP", "Shop", null, "LOYALTY", "Loyalty", null);

		assertThat(PromptData.project(project)).containsExactly(
				org.assertj.core.api.Assertions.entry("projectKey", "SHOP"),
				org.assertj.core.api.Assertions.entry("projectName", "Shop"),
				org.assertj.core.api.Assertions.entry("projectDescription", null),
				org.assertj.core.api.Assertions.entry("featureAreaCode", "LOYALTY"),
				org.assertj.core.api.Assertions.entry("featureAreaName", "Loyalty"),
				org.assertj.core.api.Assertions.entry("featureAreaDescription", null));
	}

	@Test
	void leavesOutEmptyOptionalSourceFields() {
		var criterion = new ContextSource(SourceReference.acceptanceCriterion("US-1-AC1"), "US-1", null, false, "Text.");

		assertThat(PromptData.source(criterion)).containsExactly(
				org.assertj.core.api.Assertions.entry("id", "US-1-AC1"),
				org.assertj.core.api.Assertions.entry("type", "ACCEPTANCE_CRITERION"),
				org.assertj.core.api.Assertions.entry("status", "DRAFT"),
				org.assertj.core.api.Assertions.entry("partOf", "US-1"),
				org.assertj.core.api.Assertions.entry("text", "Text."));
	}

}
