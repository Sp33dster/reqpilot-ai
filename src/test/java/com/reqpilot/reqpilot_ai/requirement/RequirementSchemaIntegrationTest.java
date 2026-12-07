package com.reqpilot.reqpilot_ai.requirement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.reqpilot.reqpilot_ai.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/**
 * Verifies that the database itself rejects invalid requirement data (V3-V5).
 * Each test runs in a transaction that is rolled back; a constraint violation is always the
 * last statement, because PostgreSQL aborts the transaction after an error.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RequirementSchemaIntegrationTest {

	@Autowired
	private JdbcClient jdbc;

	@Test
	void acceptsConsistentProjectFeatureAreaStoryAndCriterion() {
		long project = insertProject("SHOP");
		long area = insertFeatureArea(project, "CHECKOUT");
		long story = insertStory(project, area, "US-1");
		insertCriterion(story, 1, "Given a cart, when checking out, then a summary is shown.");

		Integer criteria = jdbc.sql("SELECT count(*) FROM acceptance_criteria WHERE user_story_id = :id")
			.param("id", story)
			.query(Integer.class)
			.single();
		assertThat(criteria).isEqualTo(1);
	}

	@Test
	void rejectsStoryWhoseFeatureAreaBelongsToAnotherProject() {
		long shop = insertProject("SHOP");
		long other = insertProject("OTHER");
		long otherArea = insertFeatureArea(other, "PAYMENT");

		assertThatThrownBy(() -> insertStory(shop, otherArea, "US-1"))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("fk_user_stories_feature_area");
	}

	@Test
	void rejectsStoryOfUnknownProject() {
		long project = insertProject("SHOP");
		long area = insertFeatureArea(project, "CHECKOUT");

		assertThatThrownBy(() -> insertStory(project + 1000, area, "US-1"))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsFeatureAreaOfUnknownProject() {
		assertThatThrownBy(() -> insertFeatureArea(-1, "CHECKOUT")).isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("fk_feature_areas_project");
	}

	@Test
	void rejectsCriterionOfUnknownStory() {
		assertThatThrownBy(() -> insertCriterion(-1, 1, "Given, when, then."))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("fk_acceptance_criteria_user_story");
	}

	@Test
	void rejectsDuplicateProjectKey() {
		insertProject("SHOP");

		assertThatThrownBy(() -> insertProject("SHOP")).isInstanceOf(DuplicateKeyException.class);
	}

	@Test
	void rejectsDuplicateFeatureAreaCodeWithinProject() {
		long project = insertProject("SHOP");
		insertFeatureArea(project, "CHECKOUT");

		assertThatThrownBy(() -> insertFeatureArea(project, "CHECKOUT")).isInstanceOf(DuplicateKeyException.class);
	}

	@Test
	void rejectsDuplicateStoryKeyWithinProject() {
		long project = insertProject("SHOP");
		long area = insertFeatureArea(project, "CHECKOUT");
		insertStory(project, area, "US-1");

		assertThatThrownBy(() -> insertStory(project, area, "US-1")).isInstanceOf(DuplicateKeyException.class);
	}

	@Test
	void allowsSameStoryKeyInDifferentProjects() {
		long shop = insertProject("SHOP");
		long other = insertProject("OTHER");
		insertStory(shop, insertFeatureArea(shop, "CHECKOUT"), "US-1");
		insertStory(other, insertFeatureArea(other, "CHECKOUT"), "US-1");

		Integer stories = jdbc.sql("SELECT count(*) FROM user_stories WHERE story_key = 'US-1'")
			.query(Integer.class)
			.single();
		assertThat(stories).isEqualTo(2);
	}

	@Test
	void rejectsDuplicateCriterionPositionWithinStory() {
		long project = insertProject("SHOP");
		long story = insertStory(project, insertFeatureArea(project, "CHECKOUT"), "US-1");
		insertCriterion(story, 1, "First.");

		assertThatThrownBy(() -> insertCriterion(story, 1, "Second.")).isInstanceOf(DuplicateKeyException.class);
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, -1 })
	void rejectsNonPositiveCriterionPosition(int position) {
		long project = insertProject("SHOP");
		long story = insertStory(project, insertFeatureArea(project, "CHECKOUT"), "US-1");

		assertThatThrownBy(() -> insertCriterion(story, position, "Given, when, then."))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("ck_acceptance_criteria_position_positive");
	}

	@Test
	void rejectsBlankCriterionDescription() {
		long project = insertProject("SHOP");
		long story = insertStory(project, insertFeatureArea(project, "CHECKOUT"), "US-1");

		assertThatThrownBy(() -> insertCriterion(story, 1, "   ")).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void rejectsUnknownStoryStatus() {
		long project = insertProject("SHOP");
		long area = insertFeatureArea(project, "CHECKOUT");

		assertThatThrownBy(() -> jdbc.sql("""
				INSERT INTO user_stories (project_id, feature_area_id, story_key, title, description, status)
				VALUES (:project, :area, 'US-1', 'Title', 'Description', 'APPROVED')""")
			.param("project", project)
			.param("area", area)
			.update()).isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ck_user_stories_status");
	}

	@ParameterizedTest
	@ValueSource(strings = { "us-1", "US1-", "1-US", "US 1" })
	void rejectsMalformedStoryKey(String storyKey) {
		long project = insertProject("SHOP");
		long area = insertFeatureArea(project, "CHECKOUT");

		assertThatThrownBy(() -> insertStory(project, area, storyKey))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("ck_user_stories_key_format");
	}

	@ParameterizedTest
	@ValueSource(strings = { "US-LOY-01-AC1", "US-AC12" })
	void rejectsStoryKeyThatLooksLikeAnAcceptanceCriterionId(String storyKey) {
		long project = insertProject("SHOP");
		long area = insertFeatureArea(project, "CHECKOUT");

		assertThatThrownBy(() -> insertStory(project, area, storyKey))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("ck_user_stories_key_not_criterion_id");
	}

	@Test
	void rejectsDeletingProjectThatStillHasStories() {
		long project = insertProject("SHOP");
		insertStory(project, insertFeatureArea(project, "CHECKOUT"), "US-1");

		assertThatThrownBy(() -> jdbc.sql("DELETE FROM projects WHERE id = :id").param("id", project).update())
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void deletingStoryDeletesItsCriteria() {
		long project = insertProject("SHOP");
		long story = insertStory(project, insertFeatureArea(project, "CHECKOUT"), "US-1");
		insertCriterion(story, 1, "First.");
		insertCriterion(story, 2, "Second.");

		jdbc.sql("DELETE FROM user_stories WHERE id = :id").param("id", story).update();

		Integer criteria = jdbc.sql("SELECT count(*) FROM acceptance_criteria WHERE user_story_id = :id")
			.param("id", story)
			.query(Integer.class)
			.single();
		assertThat(criteria).isZero();
	}

	private long insertProject(String key) {
		return jdbc.sql("INSERT INTO projects (project_key, name) VALUES (:key, :name) RETURNING id")
			.param("key", key)
			.param("name", key + " project")
			.query(Long.class)
			.single();
	}

	private long insertFeatureArea(long projectId, String code) {
		return jdbc.sql("INSERT INTO feature_areas (project_id, code, name) VALUES (:project, :code, :code) RETURNING id")
			.param("project", projectId)
			.param("code", code)
			.query(Long.class)
			.single();
	}

	private long insertStory(long projectId, long featureAreaId, String key) {
		return jdbc.sql("""
				INSERT INTO user_stories (project_id, feature_area_id, story_key, title, description, status)
				VALUES (:project, :area, :key, 'Title', 'As a customer, I want something.', 'CONFIRMED')
				RETURNING id""")
			.param("project", projectId)
			.param("area", featureAreaId)
			.param("key", key)
			.query(Long.class)
			.single();
	}

	private void insertCriterion(long storyId, int position, String description) {
		jdbc.sql("INSERT INTO acceptance_criteria (user_story_id, position, description) VALUES (:story, :position, :description)")
			.param("story", storyId)
			.param("position", position)
			.param("description", description)
			.update();
	}

}
