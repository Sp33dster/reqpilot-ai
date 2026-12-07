package com.reqpilot.reqpilot_ai.requirement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import com.reqpilot.reqpilot_ai.TestcontainersConfiguration;
import com.reqpilot.reqpilot_ai.requirement.demo.DemoDatasetLoader;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Repository queries through the module's public API, against the demo dataset.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class RequirementCatalogIntegrationTest {

	@Autowired
	private DemoDatasetLoader loader;

	@Autowired
	private RequirementCatalog catalog;

	@BeforeEach
	void loadDataset() {
		loader.load();
	}

	@Test
	void findsProjectByKey() {
		assertThat(catalog.findProject("ECOMMERCE")).hasValueSatisfying(project -> {
			assertThat(project.key()).isEqualTo("ECOMMERCE");
			assertThat(project.name()).isEqualTo("Demo e-commerce platform");
		});
	}

	@Test
	void returnsEmptyResultsForUnknownProject() {
		assertThat(catalog.findProject("UNKNOWN")).isEmpty();
		assertThat(catalog.findUserStories("UNKNOWN")).isEmpty();
		assertThat(catalog.findAcceptanceCriteria("UNKNOWN")).isEmpty();
	}

	@Test
	void findsAllStoriesOfProjectWithTheirCriteriaInKeyOrder() {
		List<UserStory> stories = catalog.findUserStories("ECOMMERCE");

		assertThat(stories).extracting(UserStory::key).isSorted().hasSize(12);
		UserStory cart = stories.getFirst();
		assertThat(cart.key()).isEqualTo("US-CHK-01");
		assertThat(cart.featureAreaCode()).isEqualTo("CHECKOUT");
		assertThat(cart.status()).isEqualTo(UserStoryStatus.CONFIRMED);
		assertThat(cart.acceptanceCriteria()).extracting(AcceptanceCriterion::key)
			.containsExactly("US-CHK-01-AC1", "US-CHK-01-AC2");
	}

	@Test
	void findsStoriesByFeatureArea() {
		assertThat(catalog.findUserStories("ECOMMERCE", "LOYALTY")).extracting(UserStory::key)
			.containsExactly("US-LOY-01", "US-LOY-02", "US-LOY-03", "US-LOY-04");
		assertThat(catalog.findUserStories("ECOMMERCE", "PAYMENT")).extracting(UserStory::key)
			.containsExactly("US-PAY-01", "US-PAY-02", "US-PAY-03", "US-PAY-04");
		assertThat(catalog.findUserStories("ECOMMERCE", "UNKNOWN")).isEmpty();
	}

	@Test
	void keepsStoriesWithoutCriteriaAndOrdersCriteriaByPosition() {
		UserStory refund = catalog.findUserStories("ECOMMERCE", "PAYMENT")
			.stream()
			.filter(story -> story.key().equals("US-PAY-03"))
			.findFirst()
			.orElseThrow();

		assertThat(refund.acceptanceCriteria()).extracting(AcceptanceCriterion::position).containsExactly(1, 2);
		assertThat(refund.acceptanceCriteria()).allSatisfy(criterion -> {
			assertThat(criterion.userStoryId()).isEqualTo(refund.id());
			assertThat(criterion.userStoryKey()).isEqualTo("US-PAY-03");
		});
	}

	@Test
	void returnsAcceptanceCriteriaWithTheirUserStoryRelationship() {
		List<AcceptanceCriterion> criteria = catalog.findAcceptanceCriteria("ECOMMERCE");
		List<UserStory> stories = catalog.findUserStories("ECOMMERCE");

		assertThat(criteria).hasSize(18);
		assertThat(criteria).extracting(AcceptanceCriterion::key).doesNotHaveDuplicates();
		assertThat(criteria).allSatisfy(criterion -> assertThat(stories)
			.anySatisfy(story -> {
				assertThat(story.id()).isEqualTo(criterion.userStoryId());
				assertThat(story.key()).isEqualTo(criterion.userStoryKey());
				assertThat(story.acceptanceCriteria()).contains(criterion);
			}));
	}

	@Test
	void loadsProjectRequirementsSplitIntoFocusAreaAndOtherStories() {
		ProjectRequirements context = catalog.loadProjectRequirements("ECOMMERCE", "LOYALTY");

		assertThat(context.project().key()).isEqualTo("ECOMMERCE");
		assertThat(context.focusArea().code()).isEqualTo("LOYALTY");
		assertThat(context.focusAreaStories()).extracting(UserStory::key)
			.containsExactly("US-LOY-01", "US-LOY-02", "US-LOY-03", "US-LOY-04");
		assertThat(context.otherStories()).hasSize(8)
			.extracting(UserStory::sourceReference)
			.contains(SourceReference.userStory("US-PAY-03"), SourceReference.userStory("US-CHK-02"));
	}

	@Test
	void rejectsContextForUnknownProjectOrFeatureArea() {
		assertThatThrownBy(() -> catalog.loadProjectRequirements("UNKNOWN", "LOYALTY"))
			.isInstanceOf(RequirementNotFoundException.class)
			.hasMessageContaining("UNKNOWN");
		assertThatThrownBy(() -> catalog.loadProjectRequirements("ECOMMERCE", "SHIPPING"))
			.isInstanceOf(RequirementNotFoundException.class)
			.hasMessageContaining("SHIPPING");
	}

}
