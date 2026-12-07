package com.reqpilot.reqpilot_ai.requirement;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import com.reqpilot.reqpilot_ai.requirement.persistence.RequirementRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Public read API of the requirement module. Other modules use this class, never the
 * repository or the tables directly.
 */
@Service
@Transactional(readOnly = true)
public class RequirementCatalog {

	private final RequirementRepository repository;

	public RequirementCatalog(RequirementRepository repository) {
		this.repository = repository;
	}

	public Optional<Project> findProject(String projectKey) {
		return repository.findProject(projectKey);
	}

	public List<FeatureArea> findFeatureAreas(String projectKey) {
		return repository.findFeatureAreas(projectKey);
	}

	public List<UserStory> findUserStories(String projectKey) {
		return repository.findUserStoriesByProject(projectKey);
	}

	public List<UserStory> findUserStories(String projectKey, String featureAreaCode) {
		return repository.findUserStoriesByFeatureArea(projectKey, featureAreaCode);
	}

	public List<AcceptanceCriterion> findAcceptanceCriteria(String projectKey) {
		return repository.findAcceptanceCriteriaByProject(projectKey);
	}

	/**
	 * Loads the existing requirements for analysing a feature in {@code featureAreaCode}:
	 * three queries in one read-only transaction (project, feature area, all stories).
	 * @throws RequirementNotFoundException if the project or the feature area does not exist
	 */
	public ProjectRequirements loadProjectRequirements(String projectKey, String featureAreaCode) {
		Project project = repository.findProject(projectKey)
			.orElseThrow(() -> new RequirementNotFoundException("Project " + projectKey + " does not exist"));
		FeatureArea focusArea = repository.findFeatureArea(projectKey, featureAreaCode)
			.orElseThrow(() -> new RequirementNotFoundException(
					"Feature area " + featureAreaCode + " does not exist in project " + projectKey));
		Map<Boolean, List<UserStory>> byFocus = repository.findUserStoriesByProject(projectKey)
			.stream()
			.collect(Collectors.partitioningBy(story -> story.featureAreaCode().equals(featureAreaCode)));
		return new ProjectRequirements(project, focusArea, byFocus.get(true), byFocus.get(false));
	}

}
