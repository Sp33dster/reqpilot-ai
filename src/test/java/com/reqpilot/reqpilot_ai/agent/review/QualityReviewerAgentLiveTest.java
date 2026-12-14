package com.reqpilot.reqpilot_ai.agent.review;

import static org.assertj.core.api.Assertions.assertThat;

import com.reqpilot.reqpilot_ai.TestcontainersConfiguration;
import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.QualityIssue;
import com.reqpilot.reqpilot_ai.agent.QualityReview;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystAgent;
import com.reqpilot.reqpilot_ai.agent.discovery.ContextDiscoveryAgent;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaAgent;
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
 * Runs all four agents on the primary demo scenario with real DIAL calls. Disabled unless
 * {@code DIAL_LIVE_TESTS=true}; needs {@code DIAL_BASE_URL}, {@code DIAL_API_KEY} and Docker.
 * Asserts structural guarantees only and logs counts, never content.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "spring.ai.model.chat=openai")
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DIAL_LIVE_TESTS", matches = "true")
class QualityReviewerAgentLiveTest {

	private static final Logger log = LoggerFactory.getLogger(QualityReviewerAgentLiveTest.class);

	@Autowired
	private ContextDiscoveryAgent contextDiscovery;

	@Autowired
	private BusinessAnalystAgent businessAnalyst;

	@Autowired
	private TechnicalQaAgent technicalQa;

	@Autowired
	private QualityReviewerAgent qualityReviewer;

	@Autowired
	private DemoDatasetLoader loader;

	@Test
	void reviewsThePrimaryDemoScenario() {
		loader.load();
		TechnicalSpecification technical = technicalQa.execute(businessAnalyst
			.execute(contextDiscovery.execute(new AnalysisRequest("ECOMMERCE", "LOYALTY",
					"Customers should be able to collect loyalty points for purchases and exchange them for discounts."))));
		var idsBefore = QualityReview.artifactIds(technical);

		QualityReview review = qualityReviewer.execute(technical);

		log.info("Live quality review: {} issues ({} critical, {} major, {} minor; {} business clarifications), "
				+ "{} unresolved questions", review.issues().size(), review.count(QualityIssue.Severity.CRITICAL),
				review.count(QualityIssue.Severity.MAJOR), review.count(QualityIssue.Severity.MINOR),
				review.count(QualityIssue.Kind.BUSINESS_CLARIFICATION), review.unresolvedQuestions().size());
		assertThat(review.technicalSpecification()).isSameAs(technical);
		assertThat(QualityReview.artifactIds(review.technicalSpecification())).containsExactlyElementsOf(idsBefore);
		assertThat(review.issues()).allSatisfy(issue -> assertThat(idsBefore).containsAll(issue.affectedArtifactIds()));
	}

}
