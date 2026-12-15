package com.reqpilot.reqpilot_ai.report.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** PostgreSQL rejects the NUL escape in jsonb; model output must not fail the completion. */
class JsonbSanitizingTest {

	private final JsonMapper json = JsonMapper.builder().build();

	@Test
	void replacesTheNulEscapeWrittenByJackson() {
		String written = json.writeValueAsString(Map.of("statement", "Points" + (char) 0 + "earned"));

		String stored = AnalysisRunRepository.jsonb(written);

		assertThat(stored).doesNotContain("\\u0000");
		assertThat(json.readTree(stored).get("statement").asString()).isEqualTo("Points�earned");
	}

	@Test
	void keepsTextThatOnlyLooksLikeTheEscape() {
		// the text "backslash, u, four zeros" is written with an escaped backslash and is not a NUL character
		String written = json.writeValueAsString(Map.of("statement", "literal \\u0000 and \\" + (char) 0));

		String stored = AnalysisRunRepository.jsonb(written);

		assertThat(json.readTree(stored).get("statement").asString()).isEqualTo("literal \\u0000 and \\�");
	}

}
