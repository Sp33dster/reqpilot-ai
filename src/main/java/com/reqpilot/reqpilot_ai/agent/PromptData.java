package com.reqpilot.reqpilot_ai.agent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;

/**
 * JSON-ready views of agent contracts for prompts. Shared by all agents so that a source looks the
 * same to every agent.
 *
 * <p>The output is part of the versioned prompts (e.g. {@code context-discovery/v1}): any change of
 * keys, order or null handling requires new prompt versions. Project descriptions are always
 * written ({@code null} when empty); optional source fields are left out when empty.
 */
public final class PromptData {

	private PromptData() {
	}

	public static Map<String, Object> project(ProjectContext project) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("projectKey", project.projectKey());
		json.put("projectName", project.projectName());
		json.put("projectDescription", project.projectDescription());
		json.put("featureAreaCode", project.featureAreaCode());
		json.put("featureAreaName", project.featureAreaName());
		json.put("featureAreaDescription", project.featureAreaDescription());
		return json;
	}

	public static Map<String, Object> source(ContextSource source) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("id", source.id());
		json.put("type", source.reference().type().name());
		json.put("status", source.confirmed() ? "CONFIRMED" : "DRAFT");
		putIfPresent(json, "partOf", source.parentId());
		putIfPresent(json, "featureArea", source.featureAreaCode());
		putIfPresent(json, "title", source.title());
		json.put("text", source.text());
		return json;
	}

	public static List<Map<String, Object>> sources(List<ContextSource> sources) {
		return sources.stream().map(PromptData::source).toList();
	}

	public static List<String> sourceIds(List<SourceReference> references) {
		return references.stream().map(SourceReference::sourceId).toList();
	}

	private static void putIfPresent(Map<String, Object> json, String key, Object value) {
		if (value != null) {
			json.put(key, value);
		}
	}

}
