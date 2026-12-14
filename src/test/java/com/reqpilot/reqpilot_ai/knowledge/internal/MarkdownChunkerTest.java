package com.reqpilot.reqpilot_ai.knowledge.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.reqpilot.reqpilot_ai.knowledge.DocumentStatus;
import com.reqpilot.reqpilot_ai.knowledge.DocumentType;
import com.reqpilot.reqpilot_ai.knowledge.MarkdownDocument;
import org.junit.jupiter.api.Test;

import org.springframework.ai.tokenizer.JTokkitTokenCountEstimator;
import org.springframework.ai.tokenizer.TokenCountEstimator;

class MarkdownChunkerTest {

	private static final TokenCountEstimator TOKENS = new JTokkitTokenCountEstimator();

	private static final String STRUCTURED = """
			# Business rules

			Introduction to the rules.

			## Orders

			An order is confirmed after payment.

			### Order statuses

			- `PAID`: the payment is authorised.
			- `SHIPPED`: the parcel has been handed over
			  to the carrier.

			| Status | Meaning |
			|---|---|
			| PAID | authorised |

			## Examples

			```markdown
			# Not a heading inside a code block

			Code stays together.
			```

			Text after the code.
			""";

	@Test
	void splitsAtHeadingsAndKeepsTheHeadingPathAsTitle() {
		List<DocumentChunk> chunks = chunker(400, 50).chunk(document(STRUCTURED));

		assertThat(chunks).extracting(DocumentChunk::sectionTitle)
			.containsExactly("Business rules", "Business rules › Orders", "Business rules › Orders › Order statuses",
					"Business rules › Examples");
		assertThat(chunks).extracting(DocumentChunk::chunkId)
			.containsExactly("rules#1", "rules#2", "rules#3", "rules#4");
		assertThat(chunks).extracting(DocumentChunk::index).containsExactly(1, 2, 3, 4);
		assertThat(chunks.get(2).text()).startsWith("- `PAID`").endsWith("| PAID | authorised |");
		assertThat(chunks.get(3).text()).contains("# Not a heading inside a code block\n\nCode stays together.")
			.endsWith("Text after the code.");
		assertThat(chunks.get(0).embeddingInput()).isEqualTo("Business rules\n\nIntroduction to the rules.");
	}

	@Test
	void chunkTextsAreVerbatimPartsOfTheDocument() {
		MarkdownDocument document = document(STRUCTURED + "\n" + sentences(80));

		List<DocumentChunk> chunks = chunker(60, 15).chunk(document);

		assertThat(chunks).hasSizeGreaterThan(4)
			.allSatisfy(chunk -> assertThat(document.body()).contains(chunk.text()));
	}

	@Test
	void splitsLongSectionsWithinTheTokenLimitAndOverlapsWholeSentences() {
		MarkdownDocument document = document("## Long section\n\n" + sentences(60));

		List<DocumentChunk> chunks = chunker(100, 20).chunk(document);

		assertThat(chunks).hasSizeGreaterThan(3)
			.allSatisfy(chunk -> assertThat(chunk.tokenCount()).isLessThanOrEqualTo(100)
				.isEqualTo(TOKENS.estimate(chunk.text())));
		for (int i = 1; i < chunks.size(); i++) {
			String previous = chunks.get(i - 1).text();
			String overlap = longestOverlap(previous, chunks.get(i).text());
			assertThat(overlap).as("chunk %d repeats the end of chunk %d", i + 1, i).isNotEmpty().startsWith("Rule ");
			assertThat(TOKENS.estimate(overlap)).isLessThanOrEqualTo(20);
		}
		// nothing lost: every sentence is in some chunk
		IntStream.rangeClosed(1, 60)
			.forEach(n -> assertThat(chunks).anySatisfy(chunk -> assertThat(chunk.text()).contains("Rule " + n + " ")));
	}

	@Test
	void doesNotOverlapWhenSettingsSayZero() {
		List<DocumentChunk> chunks = chunker(100, 0).chunk(document(sentences(40)));

		String joined = chunks.stream().map(DocumentChunk::text).collect(Collectors.joining(" "));
		assertThat(joined).isEqualTo(sentences(40));
	}

	@Test
	void splitsAnOversizedSentenceBetweenWords() {
		String longSentence = "word ".repeat(300).strip() + ".";

		List<DocumentChunk> chunks = chunker(100, 10).chunk(document(longSentence));

		assertThat(chunks).hasSizeGreaterThan(2).allSatisfy(chunk -> {
			assertThat(chunk.tokenCount()).isLessThanOrEqualTo(100);
			assertThat(chunk.text()).doesNotStartWith(" ").doesNotEndWith(" ").matches("(word ?)+\\.?");
		});
	}

	@Test
	void isDeterministic() {
		MarkdownDocument document = document(STRUCTURED + "\n" + sentences(50));

		assertThat(chunker(80, 20).chunk(document)).isEqualTo(chunker(80, 20).chunk(document));
	}

	@Test
	void rejectsInconsistentSizes() {
		assertThatThrownBy(() -> chunker(50, 50)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> chunker(0, 0)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> chunker(50, -1)).isInstanceOf(IllegalArgumentException.class);
	}

	private static MarkdownChunker chunker(int maxTokens, int overlapTokens) {
		return new MarkdownChunker(TOKENS, maxTokens, overlapTokens);
	}

	private static MarkdownDocument document(String body) {
		return new MarkdownDocument("rules", "Business rules", DocumentType.BUSINESS_RULES, DocumentStatus.CONFIRMED,
				"1", body);
	}

	private static String sentences(int count) {
		return IntStream.rangeClosed(1, count)
			.mapToObj(n -> "Rule " + n + " describes how the shop handles case " + n + " of an order.")
			.collect(Collectors.joining(" "));
	}

	/** Longest suffix of {@code previous} that is a prefix of {@code next}. */
	private static String longestOverlap(String previous, String next) {
		for (int start = 0; start < previous.length(); start++) {
			if (next.startsWith(previous.substring(start))) {
				return previous.substring(start);
			}
		}
		return "";
	}

}
