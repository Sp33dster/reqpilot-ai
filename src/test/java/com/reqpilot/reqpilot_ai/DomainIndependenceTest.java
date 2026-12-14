package com.reqpilot.reqpilot_ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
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

	/** Modules of the target architecture that have no code yet. */
	private static final Set<String> PLANNED_MODULES = Set.of();

	@ParameterizedTest
	@ValueSource(strings = { "requirement", "analysis", "agent", "report", "shared/provenance" })
	void hasNoProviderSpecificAiDependencies(String modulePath) {
		Path module = SOURCES.resolve(modulePath);
		if (PLANNED_MODULES.contains(modulePath)) {
			// Reported as skipped until the module has code; checked from then on.
			assumeTrue(Files.isDirectory(module), () -> modulePath + " has no sources yet");
		}
		// Existing modules must be found: a wrong working directory or a renamed module fails here.
		assertThat(module).isDirectory();

		List<String> violations = javaFiles(module).flatMap(file -> lines(file).stream()
			.filter(line -> FORBIDDEN_IMPORTS.stream().anyMatch(line.strip()::startsWith))
			.map(line -> SOURCES.relativize(file) + ": " + line.strip())).toList();

		assertThat(violations).isEmpty();
	}

	/**
	 * The knowledge module may use Spring AI's vector store and tokenizer (inside the module only),
	 * but embeds only through {@code shared.llm.EmbeddingGateway}: no embedding or chat model types,
	 * no provider SDK, no adapter.
	 */
	@Test
	void knowledgeModuleEmbedsOnlyThroughTheGateway() {
		Path module = SOURCES.resolve("knowledge");
		assertThat(module).isDirectory();
		List<String> forbidden = List.of("import org.springframework.ai.embedding.", "import org.springframework.ai.chat.",
				"import org.springframework.ai.model.", "import org.springframework.ai.openai.", "import com.openai.",
				"import com.reqpilot.reqpilot_ai.integration.");

		List<String> violations = javaFiles(module).flatMap(file -> lines(file).stream()
			.filter(line -> forbidden.stream().anyMatch(line.strip()::startsWith))
			.map(line -> SOURCES.relativize(file) + ": " + line.strip())).toList();

		assertThat(violations).isEmpty();
	}

	/** The public API of the knowledge module (root package) exposes no Spring AI types. */
	@Test
	void knowledgeApiHasNoSpringAiTypes() {
		List<String> violations = javaFiles(SOURCES.resolve("knowledge")).filter(
				file -> file.getParent().equals(SOURCES.resolve("knowledge")))
			.flatMap(file -> lines(file).stream()
				.filter(line -> line.strip().startsWith("import org.springframework.ai."))
				.map(line -> SOURCES.relativize(file) + ": " + line.strip()))
			.toList();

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
