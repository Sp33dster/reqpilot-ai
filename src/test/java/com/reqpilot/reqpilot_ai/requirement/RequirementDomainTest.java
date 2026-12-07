package com.reqpilot.reqpilot_ai.requirement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;

import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference.SourceType;
import org.junit.jupiter.api.Test;

class RequirementDomainTest {

	private static final Project PROJECT = new Project(1, "ECOMMERCE", "Shop", null);

	private static final FeatureArea LOYALTY = new FeatureArea(10, 1, "LOYALTY", "Loyalty", null);

	@Test
	void derivesCriterionKeyAndSourceReference() {
		var criterion = new AcceptanceCriterion(5, 7, "US-LOY-01", 2, "Given, when, then.");

		assertThat(criterion.key()).isEqualTo("US-LOY-01-AC2");
		assertThat(criterion.sourceReference())
			.isEqualTo(new SourceReference(SourceType.ACCEPTANCE_CRITERION, "US-LOY-01-AC2", null));
	}

	@Test
	void rejectsNonPositiveCriterionPosition() {
		assertThatThrownBy(() -> new AcceptanceCriterion(5, 7, "US-LOY-01", 0, "Given, when, then."))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void copiesCriteriaDefensively() {
		var criteria = new ArrayList<>(List.of(new AcceptanceCriterion(5, 7, "US-LOY-01", 1, "Given, when, then.")));
		UserStory story = story("US-LOY-01", "LOYALTY", criteria);

		criteria.clear();

		assertThat(story.acceptanceCriteria()).hasSize(1);
		assertThatThrownBy(() -> story.acceptanceCriteria().add(null)).isInstanceOf(UnsupportedOperationException.class);
	}

	@Test
	void rejectsCriterionOfAnotherStory() {
		var foreign = new AcceptanceCriterion(5, 8, "US-LOY-02", 1, "Given, when, then.");

		assertThatThrownBy(() -> story("US-LOY-01", "LOYALTY", List.of(foreign)))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("US-LOY-02-AC1");
	}

	@Test
	void rejectsBlankStoryTitle() {
		assertThatThrownBy(() -> new UserStory(1, 1, "US-1", "LOYALTY", " ", "Description", UserStoryStatus.DRAFT,
				List.of()))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("title");
	}

	@Test
	void projectRequirementsRejectsStoriesInTheWrongGroup() {
		UserStory checkout = story("US-CHK-01", "CHECKOUT", List.of());
		UserStory loyalty = story("US-LOY-01", "LOYALTY", List.of());

		assertThat(new ProjectRequirements(PROJECT, LOYALTY, List.of(loyalty), List.of(checkout)).focusAreaStories())
			.containsExactly(loyalty);
		assertThatThrownBy(() -> new ProjectRequirements(PROJECT, LOYALTY, List.of(checkout), List.of()))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new ProjectRequirements(PROJECT, LOYALTY, List.of(), List.of(loyalty)))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void projectRequirementsRejectsFeatureAreaOfAnotherProject() {
		var foreignArea = new FeatureArea(11, 2, "LOYALTY", "Loyalty", null);

		assertThatThrownBy(() -> new ProjectRequirements(PROJECT, foreignArea, List.of(), List.of()))
			.isInstanceOf(IllegalArgumentException.class);
	}

	private static UserStory story(String key, String area, List<AcceptanceCriterion> criteria) {
		return new UserStory(1, 1, key, area, "Title", "As a customer, I want something.", UserStoryStatus.CONFIRMED,
				criteria);
	}

}
