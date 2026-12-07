package com.reqpilot.reqpilot_ai.agent.discovery;

import static org.assertj.core.api.Assertions.assertThat;

import com.reqpilot.reqpilot_ai.TestcontainersConfiguration;
import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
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
 * Runs the agent on the primary demo scenario with a real DIAL call. Disabled unless
 * {@code DIAL_LIVE_TESTS=true}; needs {@code DIAL_BASE_URL}, {@code DIAL_API_KEY} and Docker.
 * Asserts structural guarantees only (model wording varies) and logs counts, never content.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "spring.ai.model.chat=openai")
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DIAL_LIVE_TESTS", matches = "true")
class ContextDiscoveryAgentLiveTest {

	private static final Logger log = LoggerFactory.getLogger(ContextDiscoveryAgentLiveTest.class);

	@Autowired
	private ContextDiscoveryAgent agent;

	@Autowired
	private DemoDatasetLoader loader;

	@Test
	void analysesThePrimaryDemoScenario() {
		loader.load();
		var request = new AnalysisRequest("ECOMMERCE", "LOYALTY",
				"Customers should be able to collect loyalty points for purchases and exchange them for discounts.");

		RequirementContext context = agent.execute(request);

		log.info("Live context discovery: {} facts, {} gaps, {} assumptions, {} questions", context.confirmedFacts()
			.size(), context.knowledgeGaps().size(), context.assumptions().size(),
				context.clarificationQuestions().size());
		assertThat(context.request()).isEqualTo(request);
		assertThat(context.knowledgeGaps()).as("missing loyalty rules are identified").isNotEmpty();
		assertThat(context.clarificationQuestions()).isNotEmpty();
		assertThat(context.confirmedFacts()).allSatisfy(fact -> assertThat(fact.sources())
			.anySatisfy(reference -> {
				ContextSource source = context.sources()
					.stream()
					.filter(candidate -> candidate.id().equals(reference.sourceId()))
					.findFirst()
					.orElseThrow();
				assertThat(source.confirmed()).isTrue();
				assertThat(reference.excerpt()).isNotBlank();
			}));
	}

}
