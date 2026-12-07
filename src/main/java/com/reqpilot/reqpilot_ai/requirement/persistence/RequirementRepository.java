package com.reqpilot.reqpilot_ai.requirement.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.reqpilot.reqpilot_ai.requirement.AcceptanceCriterion;
import com.reqpilot.reqpilot_ai.requirement.FeatureArea;
import com.reqpilot.reqpilot_ai.requirement.Project;
import com.reqpilot.reqpilot_ai.requirement.UserStory;
import com.reqpilot.reqpilot_ai.requirement.UserStoryStatus;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Read access to projects, feature areas, user stories and acceptance criteria.
 *
 * <p>Every method issues exactly one SQL statement. Stories are loaded together with their
 * criteria through a single {@code LEFT JOIN} and folded in memory, so there is no N+1 query
 * pattern. Internal to the requirement module: other modules use
 * {@link com.reqpilot.reqpilot_ai.requirement.RequirementCatalog}.
 */
@Repository
public class RequirementRepository {

	private static final String STORIES_WITH_CRITERIA = """
			SELECT s.id AS story_id, s.project_id, s.story_key, fa.code AS feature_area_code,
			       s.title, s.description, s.status,
			       ac.id AS criterion_id, ac.position AS criterion_position, ac.description AS criterion_description
			FROM user_stories s
			JOIN projects p ON p.id = s.project_id
			JOIN feature_areas fa ON fa.id = s.feature_area_id
			LEFT JOIN acceptance_criteria ac ON ac.user_story_id = s.id
			WHERE p.project_key = :projectKey
			""";

	private static final String STORIES_ORDER = " ORDER BY s.story_key, ac.position";

	private final JdbcClient jdbcClient;

	public RequirementRepository(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	public Optional<Project> findProject(String projectKey) {
		return jdbcClient.sql("SELECT id, project_key, name, description FROM projects WHERE project_key = :projectKey")
			.param("projectKey", projectKey)
			.query((rs, rowNum) -> new Project(rs.getLong("id"), rs.getString("project_key"), rs.getString("name"),
					rs.getString("description")))
			.optional();
	}

	public List<FeatureArea> findFeatureAreas(String projectKey) {
		return jdbcClient.sql("""
				SELECT fa.id, fa.project_id, fa.code, fa.name, fa.description
				FROM feature_areas fa JOIN projects p ON p.id = fa.project_id
				WHERE p.project_key = :projectKey
				ORDER BY fa.code
				""").param("projectKey", projectKey).query(RequirementRepository::mapFeatureArea).list();
	}

	public Optional<FeatureArea> findFeatureArea(String projectKey, String featureAreaCode) {
		return jdbcClient.sql("""
				SELECT fa.id, fa.project_id, fa.code, fa.name, fa.description
				FROM feature_areas fa JOIN projects p ON p.id = fa.project_id
				WHERE p.project_key = :projectKey AND fa.code = :featureAreaCode
				""")
			.param("projectKey", projectKey)
			.param("featureAreaCode", featureAreaCode)
			.query(RequirementRepository::mapFeatureArea)
			.optional();
	}

	/** All user stories of the project with their acceptance criteria, ordered by story key. */
	public List<UserStory> findUserStoriesByProject(String projectKey) {
		var folder = new StoryFolder();
		jdbcClient.sql(STORIES_WITH_CRITERIA + STORIES_ORDER).param("projectKey", projectKey).query(folder::add);
		return folder.stories();
	}

	/** User stories of one feature area with their acceptance criteria, ordered by story key. */
	public List<UserStory> findUserStoriesByFeatureArea(String projectKey, String featureAreaCode) {
		var folder = new StoryFolder();
		jdbcClient.sql(STORIES_WITH_CRITERIA + " AND fa.code = :featureAreaCode" + STORIES_ORDER)
			.param("projectKey", projectKey)
			.param("featureAreaCode", featureAreaCode)
			.query(folder::add);
		return folder.stories();
	}

	/** All acceptance criteria of the project, each carrying its story id and key. */
	public List<AcceptanceCriterion> findAcceptanceCriteriaByProject(String projectKey) {
		return jdbcClient.sql("""
				SELECT ac.id, ac.user_story_id, s.story_key, ac.position, ac.description
				FROM acceptance_criteria ac
				JOIN user_stories s ON s.id = ac.user_story_id
				JOIN projects p ON p.id = s.project_id
				WHERE p.project_key = :projectKey
				ORDER BY s.story_key, ac.position
				""")
			.param("projectKey", projectKey)
			.query((rs, rowNum) -> new AcceptanceCriterion(rs.getLong("id"), rs.getLong("user_story_id"),
					rs.getString("story_key"), rs.getInt("position"), rs.getString("description")))
			.list();
	}

	private static FeatureArea mapFeatureArea(ResultSet rs, int rowNum) throws SQLException {
		return new FeatureArea(rs.getLong("id"), rs.getLong("project_id"), rs.getString("code"), rs.getString("name"),
				rs.getString("description"));
	}

	/** Folds the rows of {@link #STORIES_WITH_CRITERIA} (one row per criterion) into stories. */
	private static final class StoryFolder {

		private final Map<Long, StoryRow> rows = new LinkedHashMap<>();

		void add(ResultSet rs) throws SQLException {
			long storyId = rs.getLong("story_id");
			StoryRow story = rows.get(storyId);
			if (story == null) {
				story = new StoryRow(storyId, rs.getLong("project_id"), rs.getString("story_key"),
						rs.getString("feature_area_code"), rs.getString("title"), rs.getString("description"),
						UserStoryStatus.valueOf(rs.getString("status")), new ArrayList<>());
				rows.put(storyId, story);
			}
			long criterionId = rs.getLong("criterion_id");
			if (!rs.wasNull()) {
				story.criteria().add(new AcceptanceCriterion(criterionId, storyId, story.key(),
						rs.getInt("criterion_position"), rs.getString("criterion_description")));
			}
		}

		List<UserStory> stories() {
			return rows.values().stream().map(StoryRow::toUserStory).toList();
		}

	}

	private record StoryRow(long id, long projectId, String key, String featureAreaCode, String title,
			String description, UserStoryStatus status, List<AcceptanceCriterion> criteria) {

		UserStory toUserStory() {
			return new UserStory(id, projectId, key, featureAreaCode, title, description, status, criteria);
		}

	}

}
