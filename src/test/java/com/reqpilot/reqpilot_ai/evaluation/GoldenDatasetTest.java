package com.reqpilot.reqpilot_ai.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.evaluation.GoldenDataset.Category;
import com.reqpilot.reqpilot_ai.evaluation.GoldenDataset.Expectation;
import com.reqpilot.reqpilot_ai.evaluation.GoldenDataset.GoldenCase;
import org.junit.jupiter.api.Test;

/**
 * Guards the golden dataset against the demo sources it relies on: required sources exist, expected
 * facts are really present in a source, forbidden claims are really absent from every source.
 */
class GoldenDatasetTest {

	private static final Path DEMO = Path.of("src", "main", "resources", "demo");

	private final GoldenDataset dataset = GoldenDataset.load();

	@Test
	void coversEveryRequiredCategoryWithAtLeastSixCases() {
		assertThat(dataset.cases()).hasSizeGreaterThanOrEqualTo(6);
		assertThat(dataset.cases().stream().map(GoldenCase::category)).containsAll(EnumSet.allOf(Category.class));
		assertThat(dataset.cases().stream().map(GoldenCase::id)).doesNotHaveDuplicates();
		assertThat(allExpectations().map(Expectation::id)).doesNotHaveDuplicates();
	}

	@Test
	void definesConsistentOutcomesAndValidRequests() {
		assertThat(dataset.cases()).allSatisfy(goldenCase -> {
			assertThatCode(() -> goldenCase.request().toAnalysisRequest()).doesNotThrowAnyException();
			assertThat(goldenCase.statusRationale()).isNotBlank();
			if (goldenCase.expectedExecution() == ExecutionStatus.FAILED) {
				assertThat(goldenCase.expectedFailureType()).isNotBlank();
				assertThat(goldenCase.acceptableReportStatuses()).isEmpty();
			}
			else {
				assertThat(goldenCase.expectedExecution()).isEqualTo(ExecutionStatus.COMPLETED);
				assertThat(goldenCase.expectedFailureType()).isNull();
			}
		});
	}

	@Test
	void usesKeywordGroupsInsteadOfExpectedWording() {
		assertThat(allExpectations().toList()).allSatisfy(expectation -> {
			assertThat(expectation.description()).isNotBlank();
			assertThat(expectation.keywords()).isNotEmpty()
				.allSatisfy(keyword -> assertThat(keyword).isNotBlank().isEqualTo(keyword.toLowerCase(Locale.ROOT)));
		});
	}

	/**
	 * A keyword that occurs in the brief would match any text that merely repeats the request, so the
	 * item would count as detected or found without the model raising it.
	 */
	@Test
	void neverUsesWordsOfTheBriefAsAmbiguityOrFactKeywords() {
		assertThat(dataset.cases()).allSatisfy(goldenCase -> {
			String brief = goldenCase.request().featureBrief().toLowerCase(Locale.ROOT);
			assertThat(Stream.concat(goldenCase.knownAmbiguities().stream(), goldenCase.expectedFacts().stream())
				.flatMap(expectation -> expectation.keywords().stream())
				.toList()).as(goldenCase.id()).noneSatisfy(keyword -> assertThat(brief).contains(keyword));
		});
	}

	@Test
	void requiresOnlySourcesThatExistInTheDemoData() throws IOException {
		String sql = Files.readString(DEMO.resolve("ecommerce-demo-dataset.sql"), StandardCharsets.UTF_8);
		assertThat(dataset.cases().stream().flatMap(goldenCase -> goldenCase.requiredSources().stream()).toList())
			.allSatisfy(source -> {
				if (source.endsWith("#")) {
					assertThat(DEMO.resolve("knowledge").resolve(source.substring(0, source.length() - 1) + ".md")).exists();
				}
				else {
					assertThat(sql).contains("'" + source + "'");
				}
			});
	}

	@Test
	void expectsOnlyFactsThatADemoSourceConfirms() throws IOException {
		String sources = demoSources();
		assertThat(dataset.cases().stream().flatMap(goldenCase -> goldenCase.expectedFacts().stream()).toList())
			.allSatisfy(fact -> assertThat(fact.foundIn(sources)).as(fact.id()).isTrue());
	}

	@Test
	void forbidsOnlyClaimsThatNoDemoSourceConfirms() throws IOException {
		String sources = demoSources();
		assertThat(dataset.cases().stream().flatMap(goldenCase -> goldenCase.forbiddenConfirmedClaims().stream()).toList())
			.allSatisfy(claim -> assertThat(claim.foundIn(sources)).as(claim.id()).isFalse());
	}

	private Stream<Expectation> allExpectations() {
		return dataset.cases()
			.stream()
			.flatMap(goldenCase -> Stream.of(goldenCase.expectedFacts(), goldenCase.knownAmbiguities(),
					goldenCase.forbiddenConfirmedClaims()))
			.flatMap(List::stream);
	}

	private static String demoSources() throws IOException {
		StringBuilder all = new StringBuilder(Files.readString(DEMO.resolve("ecommerce-demo-dataset.sql")));
		try (Stream<Path> documents = Files.list(DEMO.resolve("knowledge"))) {
			for (Path document : documents.toList()) {
				all.append('\n').append(Files.readString(document, StandardCharsets.UTF_8));
			}
		}
		return all.toString();
	}

}
