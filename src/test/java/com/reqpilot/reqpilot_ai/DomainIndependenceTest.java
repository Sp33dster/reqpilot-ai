package com.reqpilot.reqpilot_ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Domain and contract packages must not depend on AI providers or their SDKs: they talk to
 * LLMs only through the ports in {@code shared.llm}. Checked on the import statements of the
 * production sources (no architecture-testing library needed yet, see roadmap P1.1).
 */
class DomainIndependenceTest {

	private static final Path SOURCES = Path.of("src/main/java/com/reqpilot/reqpilot_ai");

	private static final List<String> FORBIDDEN_IMPORTS = List.of("import org.springframework.ai.", "import com.openai.",
			"import com.reqpilot.reqpilot_ai.integration.");

	@ParameterizedTest
	@ValueSource(strings = { "requirement", "analysis", "agent", "shared/provenance" })
	void hasNoProviderSpecificAiDependencies(String modulePath) {
		Path module = SOURCES.resolve(modulePath);
		assertThat(module).isDirectory();

		List<String> violations = javaFiles(module).flatMap(file -> lines(file).stream()
			.filter(line -> FORBIDDEN_IMPORTS.stream().anyMatch(line.strip()::startsWith))
			.map(line -> SOURCES.relativize(file) + ": " + line.strip())).toList();

		assertThat(violations).isEmpty();
	}

	private static Stream<Path> javaFiles(Path directory) {
		try (Stream<Path> files = Files.walk(directory)) {
			return files.filter(file -> file.toString().endsWith(".java")).toList().stream();
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	private static List<String> lines(Path file) {
		try {
			return Files.readAllLines(file);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

}
