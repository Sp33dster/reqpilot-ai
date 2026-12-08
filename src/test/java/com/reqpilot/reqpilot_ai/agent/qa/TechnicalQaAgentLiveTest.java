package com.reqpilot.reqpilot_ai.agent.qa;

import static org.assertj.core.api.Assertions.assertThat;

import com.reqpilot.reqpilot_ai.TestcontainersConfiguration;
import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystAgent;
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
 * Runs Context Discovery, Business Analyst and Technical &amp; QA on the primary demo scenario
 * with real DIAL calls. Disabled unless {@code DIAL_LIVE_TESTS=true}; needs {@code DIAL_BASE_URL},
 * {@code DIAL_API_KEY} and Docker. Asserts structural guarantees only and logs counts, never
 * content.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "spring.ai.model.chat=openai")
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DIAL_LIVE_TESTS", matches = "true")
class TechnicalQaAgentLiveTest {

	private static final Logger log = LoggerFactory.getLogger(TechnicalQaAgentLiveTest.class);

	@Autowired
	private ContextDiscoveryAgent contextDiscovery;

	@Autowired
	private BusinessAnalystAgent businessAnalyst;

	@Autowired
	private TechnicalQaAgent technicalQa;

	@Autowired
	private DemoDatasetLoader loader;

	@Test
	void specifiesTestsForThePrimaryDemoScenario() {
		loader.load();
		RequirementSpecification specification = businessAnalyst
			.execute(contextDiscovery.execute(new AnalysisRequest("ECOMMERCE", "LOYALTY",
					"Customers should be able to collect loyalty points for purchases and exchange them for discounts.")));

		TechnicalSpecification spec = technicalQa.execute(specification);

		log.info("Live technical QA: {} scenarios ({} pending), {} blocked criteria, {} risks, {} edge cases, "
				+ "{} technical questions", spec.testScenarios().size(),
				spec.testScenarios().stream().filter(scenario -> scenario.isPending()).count(),
				spec.blockedCriteria().size(), spec.risks().size(), spec.edgeCases().size(),
				spec.technicalQuestions().size());
		assertThat(spec.specification()).isSameAs(specification);
		assertThat(specification.acceptanceCriteria()).allSatisfy(criterion -> assertThat(
				!spec.scenariosFor(criterion.id()).isEmpty() || spec.isBlocked(criterion.id()))
			.isTrue());
	}

}
