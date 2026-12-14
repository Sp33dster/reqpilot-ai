package com.reqpilot.reqpilot_ai.knowledge.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.regex.Pattern;

import com.reqpilot.reqpilot_ai.knowledge.DocumentStatus;
import com.reqpilot.reqpilot_ai.knowledge.DocumentType;
import com.reqpilot.reqpilot_ai.knowledge.MarkdownDocument;
import com.reqpilot.reqpilot_ai.knowledge.internal.DocumentChunk;
import com.reqpilot.reqpilot_ai.knowledge.internal.MarkdownChunker;
import org.junit.jupiter.api.Test;

import org.springframework.ai.tokenizer.JTokkitTokenCountEstimator;

/**
 * Guards for the synthetic knowledge base: consistent with the SQL demo dataset and free of
 * loyalty rules the business has not decided (see docs/demo-dataset.md).
 */
class DemoKnowledgeBaseTest {

	/** Loyalty context; "points" in the plural, so "floating point" in the API conventions does not count. */
	private static final Pattern MENTIONS_POINTS = Pattern.compile("(?i)\\b(loyalty|points)\\b");

	private final List<MarkdownDocument> documents = DemoKnowledgeBase.documents();

	private final List<DocumentChunk> chunks = documents.stream()
		.flatMap(document -> new MarkdownChunker(new JTokkitTokenCountEstimator(), 400, 50).chunk(document).stream())
		.toList();

	@Test
	void containsTheFourConfirmedDocuments() {
		assertThat(documents).extracting(MarkdownDocument::documentId)
			.containsExactly("api-conventions", "business-rules", "definition-of-ready", "qa-standards");
		assertThat(documents).extracting(MarkdownDocument::type)
			.containsExactly(DocumentType.TECHNICAL_GUIDELINE, DocumentType.BUSINESS_RULES,
					DocumentType.PROCESS_GUIDELINE, DocumentType.QUALITY_STANDARD);
		assertThat(documents).extracting(MarkdownDocument::status).containsOnly(DocumentStatus.CONFIRMED);
	}

	@Test
	void chunksWithTheDefaultSettingsStayWithinFourHundredTokens() {
		assertThat(chunks).hasSizeGreaterThan(documents.size())
			.allSatisfy(chunk -> assertThat(chunk.tokenCount()).isBetween(1, 400));
		assertThat(chunks).extracting(DocumentChunk::sectionTitle).contains("Business rules › Loyalty programme");
	}

	@Test
	void statesTheConfirmedFactsOfTheSqlDataset() {
		assertThat(text("business-rules")).contains("Only one discount code can be applied per order",
				"an expired or unknown code is rejected",
				"Card data is handled only by the external payment service provider", "`PAID`", "`REFUNDED`",
				"`PARTIALLY_REFUNDED`", "to the original payment method", "Membership is free of charge",
				"Guests cannot join without creating an account",
				"A new member who has not collected any points yet sees a balance of zero points");
	}

	@Test
	void keepsTheLoyaltyGapsOpen() {
		assertThat(text("business-rules")).contains("the earning rate has not been decided yet",
				"how points convert into a discount is still to be defined with the finance team");

		// No chunk about loyalty or points defines a quantity (rate, threshold, period, amount) ...
		assertThat(chunks).filteredOn(chunk -> MENTIONS_POINTS.matcher(chunk.text()).find())
			.isNotEmpty()
			.allSatisfy(chunk -> assertThat(chunk.text()).as(chunk.chunkId()).doesNotContainPattern("\\d"));
		// ... nor any of the undecided rules listed in docs/demo-dataset.md.
		assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.text().toLowerCase())
			.as(chunk.chunkId())
			.doesNotContainPattern("points?\\W+(\\w+\\W+){0,8}(expire|expiry|are credited|are earned|are deducted)")
			.doesNotContainPattern("(expire|expiry)\\W+(\\w+\\W+){0,8}points?"));
	}

	/** Body with whitespace runs collapsed, so line wrapping in the file does not matter. */
	private String text(String documentId) {
		return documents.stream()
			.filter(document -> document.documentId().equals(documentId))
			.findFirst()
			.orElseThrow()
			.body()
			.replaceAll("\\s+", " ");
	}

}
