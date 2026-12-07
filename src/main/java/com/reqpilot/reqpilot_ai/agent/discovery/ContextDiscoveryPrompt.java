package com.reqpilot.reqpilot_ai.agent.discovery;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.agent.ProjectContext;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.core.io.ClassPathResource;

/**
 * Renders the version-controlled prompt templates under {@code prompts/context-discovery/<version>}.
 *
 * <p>All database and user content is inserted as JSON values, and {@code <} is escaped as
 * a JSON unicode escape (backslash, {@code u003c}): data can neither break the JSON structure nor close the
 * {@code <untrusted_data>} block. Placeholders are replaced in one pass, so placeholder-like text
 * inside the data is never expanded.
 */
final class ContextDiscoveryPrompt {

	static final String VERSION = "context-discovery/v1";

	private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{(\\w+)}}");

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final String systemTemplate;

	private final String userTemplate;

	ContextDiscoveryPrompt() {
		this.systemTemplate = load("prompts/" + VERSION + "/system.md");
		this.userTemplate = load("prompts/" + VERSION + "/user.md");
	}

	LlmPrompt render(AnalysisRequest request, ProjectContext project, List<ContextSource> sources) {
		Map<String, Object> projectJson = new LinkedHashMap<>();
		projectJson.put("projectKey", project.projectKey());
		projectJson.put("projectName", project.projectName());
		projectJson.put("projectDescription", project.projectDescription());
		projectJson.put("featureAreaCode", project.featureAreaCode());
		projectJson.put("featureAreaName", project.featureAreaName());
		projectJson.put("featureAreaDescription", project.featureAreaDescription());

		List<Map<String, Object>> sourcesJson = sources.stream().map(ContextDiscoveryPrompt::toJson).toList();

		Map<String, String> values = Map.of("project", json(projectJson), "featureBrief",
				json(request.featureDescription()), "sources", json(sourcesJson));
		return LlmPrompt.of(systemTemplate, fill(userTemplate, values));
	}

	private static Map<String, Object> toJson(ContextSource source) {
		Map<String, Object> json = new LinkedHashMap<>();
		json.put("id", source.id());
		json.put("type", source.reference().type().name());
		json.put("status", source.confirmed() ? "CONFIRMED" : "DRAFT");
		if (source.parentId() != null) {
			json.put("partOf", source.parentId());
		}
		if (source.featureAreaCode() != null) {
			json.put("featureArea", source.featureAreaCode());
		}
		if (source.title() != null) {
			json.put("title", source.title());
		}
		json.put("text", source.text());
		return json;
	}

	private static String json(Object value) {
		return JSON.writeValueAsString(value).replace("<", "\\u003c");
	}

	private static String fill(String template, Map<String, String> values) {
		Matcher matcher = PLACEHOLDER.matcher(template);
		StringBuilder result = new StringBuilder();
		while (matcher.find()) {
			String value = values.get(matcher.group(1));
			if (value == null) {
				throw new IllegalStateException("Prompt " + VERSION + " has no value for " + matcher.group());
			}
			matcher.appendReplacement(result, Matcher.quoteReplacement(value));
		}
		matcher.appendTail(result);
		return result.toString();
	}

	private static String load(String path) {
		try {
			// Same prompt on every OS, whatever line endings the checkout produced (core.autocrlf).
			return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8)
				.replace("\r\n", "\n");
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Prompt template " + path + " cannot be read", ex);
		}
	}

}
