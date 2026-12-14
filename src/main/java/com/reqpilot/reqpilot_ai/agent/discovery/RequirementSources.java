package com.reqpilot.reqpilot_ai.agent.discovery;

import java.util.ArrayList;
import java.util.List;

import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.requirement.AcceptanceCriterion;
import com.reqpilot.reqpilot_ai.requirement.ProjectRequirements;
import com.reqpilot.reqpilot_ai.requirement.UserStory;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference.SourceType;

/**
 * Deterministic selection of the existing requirements given to the agent; document chunks are
 * added separately by {@link KnowledgeContextProvider}.
 *
 * <ul>
 * <li>Only the requested project (other projects are never read).</li>
 * <li>All stories of the focus feature area, confirmed and draft, with their criteria.</li>
 * <li>Confirmed stories of the other feature areas: cross-cutting rules (orders, payments,
 * refunds, discounts) the feature interacts with.</li>
 * <li>Excluded: draft stories of other feature areas (unagreed proposals for other features)
 * and stories beyond {@link #MAX_STORIES} (focus area first).</li>
 * </ul>
 */
final class RequirementSources {

	static final int MAX_STORIES = 60;

	private RequirementSources() {
	}

	static List<ContextSource> select(ProjectRequirements requirements) {
		List<UserStory> selected = new ArrayList<>(requirements.focusAreaStories());
		requirements.otherStories().stream().filter(UserStory::isConfirmed).forEach(selected::add);

		List<ContextSource> sources = new ArrayList<>();
		for (UserStory story : selected.subList(0, Math.min(selected.size(), MAX_STORIES))) {
			sources.add(new ContextSource(story.sourceReference(), null, story.featureAreaCode(), story.isConfirmed(),
					story.title(), story.description()));
			for (AcceptanceCriterion criterion : story.acceptanceCriteria()) {
				sources.add(new ContextSource(criterion.sourceReference(), story.key(), story.featureAreaCode(),
						story.isConfirmed(), criterion.description()));
			}
		}
		return sources;
	}

	/**
	 * @param selected the result of {@link #select} for {@code requirements}, before any
	 * additional sources are added
	 * @return number of the project's stories that {@link #select} left out
	 */
	static int excludedStories(ProjectRequirements requirements, List<ContextSource> selected) {
		int total = requirements.focusAreaStories().size() + requirements.otherStories().size();
		long included = selected.stream()
			.filter(source -> source.reference().type() == SourceType.USER_STORY)
			.count();
		return total - (int) included;
	}

}
