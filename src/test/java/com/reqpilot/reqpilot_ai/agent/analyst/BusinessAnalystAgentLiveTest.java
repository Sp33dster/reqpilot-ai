package com.reqpilot.reqpilot_ai.agent.analyst;

import static org.assertj.core.api.Assertions.assertThat;

import com.reqpilot.reqpilot_ai.TestcontainersConfiguration;
import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.RequirementBasis;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.agent.discovery.ContextDiscoveryAgent;
import com.reqpilot.reqpilot_ai.requirement.demo.DemoDatasetLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Runs Context Discovery and Business Analyst on the primary demo scenario with real DIAL calls.
 * Disabled unless {@code DIAL_LIVE_TESTS=true}; needs {@code DIAL_BASE_URL}, {@code DIAL_API_KEY}
 * and Docker. Asserts structural guarantees only and logs counts, never content.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "spring.ai.model.chat=openai")
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DIAL_LIVE_TESTS", matches = "true")
class BusinessAnalystAgentLiveTest {

	private static final Logger log = LoggerFactory.getLogger(BusinessAnalystAgentLiveTest.class);

	@Autowired
	private ContextDiscoveryAgent contextDiscovery;

	@Autowired
	private BusinessAnalystAgent businessAnalyst;

	@Autowired
	private DemoDatasetLoader loader;

	@Test
	void specifiesThePrimaryDemoScenario() {
		loader.load();
		RequirementContext context = contextDiscovery.execute(new AnalysisRequest("ECOMMERCE", "LOYALTY",
				"Customers should be able to collect loyalty points for purchases and exchange them for discounts."));

		RequirementSpecification spec = businessAnalyst.execute(context);

		log.info("Live business analysis: {} business requirements, {} stories, {} criteria, {} proposed stories, "
				+ "{} unaddressed facts", spec.businessRequirements().size(), spec.userStories().size(),
				spec.acceptanceCriteria().size(),
				spec.userStories().stream().filter(story -> story.grounding().basis() == RequirementBasis.PROPOSED).count(),
				spec.unaddressedFactIds().size());
		assertThat(spec.context()).isSameAs(context);
		assertThat(spec.userStories()).isNotEmpty()
			.allSatisfy(story -> assertThat(spec.criteriaOf(story.id())).isNotEmpty());
		assertThat(spec.clarificationQuestions()).containsAll(context.clarificationQuestions());
	}

}
