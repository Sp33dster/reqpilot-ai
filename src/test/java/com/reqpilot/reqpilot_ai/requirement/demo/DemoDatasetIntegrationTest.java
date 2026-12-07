package com.reqpilot.reqpilot_ai.requirement.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.reqpilot.reqpilot_ai.TestcontainersConfiguration;
import com.reqpilot.reqpilot_ai.requirement.RequirementCatalog;
import com.reqpilot.reqpilot_ai.requirement.UserStory;
import com.reqpilot.reqpilot_ai.requirement.UserStoryStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;


@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class DemoDatasetIntegrationTest {

	/**
	 * Concrete loyalty rules (rates, thresholds, periods, amounts) must stay undefined in the
	 * dataset: any digit in loyalty requirements would indicate an invented rule.
	 */
	private static final Pattern DIGIT = Pattern.compile("\\d");

	@Autowired
	private DemoDatasetLoader loader;

	@Autowired
	private RequirementCatalog catalog;

	@Autowired
	private JdbcClient jdbc;

	@BeforeEach
	void loadDataset() {
		loader.load();
	}

	@Test
	void containsOneProjectWithThreeFeatureAreasTwelveStoriesAndEighteenCriteria() {
		assertThat(catalog.findProject("ECOMMERCE")).isPresent();
		assertThat(catalog.findFeatureAreas("ECOMMERCE")).extracting(area -> area.code())
			.containsExactly("CHECKOUT", "LOYALTY", "PAYMENT");
		assertThat(catalog.findUserStories("ECOMMERCE")).hasSize(12);
		assertThat(catalog.findAcceptanceCriteria("ECOMMERCE")).hasSize(18);
	}

	@Test
	void distributesStoriesAndCriteriaEvenlyOverFeatureAreas() {
		Map<String, List<UserStory>> byArea = catalog.findUserStories("ECOMMERCE")
			.stream()
			.collect(Collectors.groupingBy(UserStory::featureAreaCode));

		assertThat(byArea).containsOnlyKeys("CHECKOUT", "PAYMENT", "LOYALTY");
		byArea.forEach((area, stories) -> {
			assertThat(stories).as(area).hasSize(4);
			assertThat(stories.stream().mapToInt(story -> story.acceptanceCriteria().size()).sum()).as(area)
				.isEqualTo(6);
		});
	}

	@Test
	void loadsWithinOneTransactionSoAFailedLoadLeavesNoPartialDataset() {
		assertThat(AopUtils.isAopProxy(loader)).as("@Transactional proxy around DemoDatasetLoader").isTrue();
	}

	@Test
	void reloadingProducesIdenticalContentWithoutDuplicates() {
		String before = snapshot();

		loader.load();
		loader.load();

		assertThat(snapshot()).isEqualTo(before);
		assertThat(countRows("projects WHERE project_key = 'ECOMMERCE'")).isEqualTo(1);
	}

	@Test
	void keepsLoyaltyEarningAndRedemptionRulesUnresolved() {
		List<UserStory> loyalty = catalog.findUserStories("ECOMMERCE", "LOYALTY");

		assertThat(loyalty).filteredOn(story -> story.key().equals("US-LOY-03") || story.key().equals("US-LOY-04"))
			.as("earning and redemption stories are drafts with recorded open questions")
			.allSatisfy(story -> {
				assertThat(story.status()).isEqualTo(UserStoryStatus.DRAFT);
				assertThat(story.description()).contains("Open question");
			});
		assertThat(loyalty).allSatisfy(story -> {
			assertThat(story.description()).as(story.key()).doesNotContainPattern(DIGIT);
			assertThat(story.acceptanceCriteria())
				.allSatisfy(criterion -> assertThat(criterion.description()).as(criterion.key())
					.doesNotContainPattern(DIGIT));
		});
	}

	@Test
	void doesNotDefineLoyaltyBehaviourInOtherFeatureAreas() {
		assertThat(catalog.findUserStories("ECOMMERCE"))
			.filteredOn(story -> !story.featureAreaCode().equals("LOYALTY"))
			.allSatisfy(story -> {
				assertThat(story.description()).as(story.key()).doesNotContainIgnoringCase("point");
				assertThat(story.acceptanceCriteria())
					.allSatisfy(criterion -> assertThat(criterion.description()).as(criterion.key())
						.doesNotContainIgnoringCase("point"));
			});
	}

	/** Business content only (keys, texts, statuses), independent of generated ids. */
	private String snapshot() {
		return jdbc.sql("""
				SELECT string_agg(concat_ws('|', fa.code, s.story_key, s.title, s.description, s.status,
				                            ac.position, ac.description), E'\\n'
				                  ORDER BY s.story_key, ac.position)
				FROM user_stories s
				JOIN projects p ON p.id = s.project_id
				JOIN feature_areas fa ON fa.id = s.feature_area_id
				LEFT JOIN acceptance_criteria ac ON ac.user_story_id = s.id
				WHERE p.project_key = 'ECOMMERCE'
				""").query(String.class).single();
	}

	private int countRows(String tableAndCondition) {
		return jdbc.sql("SELECT count(*) FROM " + tableAndCondition).query(Integer.class).single();
	}

}
