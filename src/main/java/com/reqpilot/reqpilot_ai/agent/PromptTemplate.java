package com.reqpilot.reqpilot_ai.agent;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.core.io.ClassPathResource;

/**
 * A version-controlled agent prompt: {@code prompts/<agent>/<version>/system.md} and
 * {@code user.md} on the classpath.
 *
 * <p>Values are inserted as JSON, and {@code <} is escaped as a JSON unicode escape (backslash,
 * {@code u003c}): data can neither break the JSON structure nor close an {@code <untrusted_data>}
 * block. {@code {{name}}} placeholders are replaced in one pass, so placeholder-like text inside the
 * data is never expanded. Line endings are normalised to LF, whatever the checkout produced.
 */
public final class PromptTemplate {

	private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{(\\w+)}}");

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final String version;

	private final String systemTemplate;

	private final String userTemplate;

	private PromptTemplate(String version, String systemTemplate, String userTemplate) {
		this.version = version;
		this.systemTemplate = systemTemplate;
		this.userTemplate = userTemplate;
	}

	/**
	 * @param version agent and version, e.g. {@code business-analyst/v1}
	 */
	public static PromptTemplate load(String version) {
		return new PromptTemplate(version, read("prompts/" + version + "/system.md"),
				read("prompts/" + version + "/user.md"));
	}

	public String version() {
		return version;
	}

	/**
	 * @param values placeholder name to value; each value is serialised as JSON
	 * @throws IllegalStateException if the user template has a placeholder without a value
	 */
	public LlmPrompt render(Map<String, ?> values) {
		Matcher matcher = PLACEHOLDER.matcher(userTemplate);
		StringBuilder result = new StringBuilder();
		while (matcher.find()) {
			String name = matcher.group(1);
			if (!values.containsKey(name)) {
				throw new IllegalStateException("Prompt " + version + " has no value for " + matcher.group());
			}
			matcher.appendReplacement(result, Matcher.quoteReplacement(json(values.get(name))));
		}
		matcher.appendTail(result);
		return LlmPrompt.of(systemTemplate, result.toString());
	}

	private static String json(Object value) {
		return JSON.writeValueAsString(value).replace("<", "\\u003c");
	}

	private static String read(String path) {
		try {
			return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8).replace("\r\n", "\n");
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Prompt template " + path + " cannot be read", ex);
		}
	}

}
