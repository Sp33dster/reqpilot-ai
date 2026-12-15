package com.reqpilot.reqpilot_ai.report.api;

import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.reqpilot.reqpilot_ai.TestcontainersConfiguration;
import com.reqpilot.reqpilot_ai.requirement.demo.DemoDatasetLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The demo request through {@code POST /api/v1/analyses} with four real DIAL calls. Disabled
 * unless {@code DIAL_LIVE_TESTS=true}; needs {@code DIAL_BASE_URL}, {@code DIAL_API_KEY} and
 * Docker. Asserts the structure only and logs the response size, never content.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "spring.ai.model.chat=openai")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DIAL_LIVE_TESTS", matches = "true")
class AnalysisApiLiveTest {

	private static final Logger log = LoggerFactory.getLogger(AnalysisApiLiveTest.class);

	@Autowired
	private MockMvc mvc;

	@Autowired
	private DemoDatasetLoader loader;

	@Test
	void analysesTheDemoRequestWithRealModelCalls() throws Exception {
		loader.load();

		MvcResult result = mvc
			.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON)
				.content(AnalysisController.DEMO_REQUEST))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.executionStatus").value("COMPLETED"))
			.andExpect(jsonPath("$.status").value(anyOf(is("READY_FOR_REVIEW"), is("NEEDS_CLARIFICATION"),
					is("REVISION_REQUIRED"))))
			.andExpect(jsonPath("$.traceability.metrics.acceptanceCriteria").isNumber())
			// the review is advisory: three stages if it failed, four if it completed
			.andExpect(jsonPath("$.qualityReview.status").exists())
			.andExpect(jsonPath("$.stages.length()").value(anyOf(is(3), is(4))))
			.andExpect(jsonPath("$.generatedRequirements.acceptanceCriteria").isNotEmpty())
			.andExpect(jsonPath("$.coverage.uncoveredCriterionIds").isEmpty())
			.andReturn();

		String body = result.getResponse().getContentAsString();
		log.info("Live analysis {}: report of {} characters, quality review {}",
				result.getResponse().getHeader("X-Analysis-Id"), body.length(),
				body.contains("\"status\":\"UNAVAILABLE\"") ? "unavailable" : "completed");
	}

}
