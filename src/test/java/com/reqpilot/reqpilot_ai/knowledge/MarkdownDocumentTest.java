package com.reqpilot.reqpilot_ai.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MarkdownDocumentTest {

	private static final String SOURCE = """
			---
			title: Business rules
			type: business_rules
			status: CONFIRMED
			version: 2.3
			---
			# Business rules

			Only one discount code can be applied per order.
			""";

	@Test
	void parsesFrontMatterAndBody() {
		MarkdownDocument document = MarkdownDocument.parse("business-rules", SOURCE);

		assertThat(document.documentId()).isEqualTo("business-rules");
		assertThat(document.title()).isEqualTo("Business rules");
		assertThat(document.type()).isEqualTo(DocumentType.BUSINESS_RULES);
		assertThat(document.status()).isEqualTo(DocumentStatus.CONFIRMED);
		assertThat(document.version()).isEqualTo("2.3");
		assertThat(document.body()).isEqualTo("# Business rules\n\nOnly one discount code can be applied per order.");
	}

	@Test
	void contentHashIsStableAcrossLineEndingsAndChangesWithContentOrMetadata() {
		String hash = MarkdownDocument.parse("business-rules", SOURCE).contentHash();

		assertThat(hash).matches("[0-9a-f]{64}");
		assertThat(MarkdownDocument.parse("business-rules", SOURCE.replace("\n", "\r\n")).contentHash()).isEqualTo(hash);
		assertThat(MarkdownDocument.parse("business-rules", SOURCE.replace("one discount", "two discount")).contentHash())
			.isNotEqualTo(hash);
		assertThat(MarkdownDocument.parse("business-rules", SOURCE.replace("CONFIRMED", "DRAFT")).contentHash())
			.isNotEqualTo(hash);
		assertThat(MarkdownDocument.parse("other-rules", SOURCE).contentHash()).isNotEqualTo(hash);
	}

	@Test
	void rejectsMissingOrInvalidFrontMatterWithoutEchoingContent() {
		assertThatThrownBy(() -> MarkdownDocument.parse("doc", "# Title\n\nSECRET text"))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessage("Knowledge document doc: must start with a front matter block ('---')");
		assertThatThrownBy(() -> MarkdownDocument.parse("doc", SOURCE.replace("version: 2.3\n", "")))
			.hasMessage("Knowledge document doc: front matter key 'version' is missing");
		assertThatThrownBy(() -> MarkdownDocument.parse("doc", SOURCE.replace("status: CONFIRMED", "status: APPROVED")))
			.hasMessageStartingWith("Knowledge document doc: front matter key 'status' must be one of");
		assertThatThrownBy(() -> MarkdownDocument.parse("doc", SOURCE.replace("version: 2.3", "owner: SECRET")))
			.hasMessage("Knowledge document doc: front matter line 5 is not one of [title, type, status, version] as 'key: value'")
			.hasMessageNotContaining("SECRET");
		assertThatThrownBy(() -> MarkdownDocument.parse("doc", "---\ntitle: T\n# never closed"))
			.hasMessageContaining("front matter");
		assertThatThrownBy(() -> MarkdownDocument.parse("doc", SOURCE.replace("title: Business rules",
				"title: Business rules\ntitle: Again")))
			.hasMessage("Knowledge document doc: front matter key 'title' is repeated");
	}

	@Test
	void rejectsUnstableDocumentIdsAndEmptyBodies() {
		assertThatThrownBy(() -> MarkdownDocument.parse("Business Rules", SOURCE))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageStartingWith("documentId must match");
		assertThatThrownBy(() -> MarkdownDocument.parse("doc", SOURCE.substring(0, SOURCE.indexOf("# Business"))))
			.hasMessage("body must not be blank");
	}

}
