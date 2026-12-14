package com.reqpilot.reqpilot_ai.agent.discovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.util.List;

import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.knowledge.DocumentStatus;
import com.reqpilot.reqpilot_ai.knowledge.DocumentType;
import com.reqpilot.reqpilot_ai.knowledge.KnowledgeQuery;
import com.reqpilot.reqpilot_ai.knowledge.KnowledgeRetrievalPort;
import com.reqpilot.reqpilot_ai.knowledge.RetrievedChunk;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference.SourceType;
import org.junit.jupiter.api.Test;

class KnowledgeContextProviderTest {

	private static final AnalysisRequest REQUEST = new AnalysisRequest("ECOMMERCE", "LOYALTY", "Collect points.");

	private final KnowledgeRetrievalPort retrieval = mock(KnowledgeRetrievalPort.class);

	private final KnowledgeContextProvider provider = new KnowledgeContextProvider(retrieval);

	@Test
	void searchesTheRequestProjectWithTheBriefAndMapsChunksToTraceableSources() {
		given(retrieval.retrieve(new KnowledgeQuery("ECOMMERCE", "Collect points."))).willReturn(List.of(
				chunk("business-rules#9", DocumentStatus.CONFIRMED, "Membership is free of charge."),
				chunk("loyalty-proposal#1", DocumentStatus.DRAFT, "Points expire after one year.")));

		List<ContextSource> sources = provider.retrieve(REQUEST);

		assertThat(sources).hasSize(2);
		ContextSource confirmed = sources.getFirst();
		assertThat(confirmed.reference())
			.isEqualTo(new SourceReference(SourceType.DOCUMENT_CHUNK, "business-rules#9", null));
		assertThat(confirmed.isDocumentChunk()).isTrue();
		assertThat(confirmed.confirmed()).isTrue();
		assertThat(confirmed.parentId()).as("documents are not citable sources").isNull();
		assertThat(confirmed.featureAreaCode()).isNull();
		assertThat(confirmed.title()).isEqualTo("Business rules › Loyalty programme (business-rules v2.3)");
		assertThat(confirmed.text()).isEqualTo("Membership is free of charge.");
		assertThat(sources.get(1).confirmed()).as("draft documents never ground facts").isFalse();
	}

	@Test
	void returnsNothingWhenNothingIsRetrieved() {
		given(retrieval.retrieve(new KnowledgeQuery("ECOMMERCE", "Collect points."))).willReturn(List.of());

		assertThat(provider.retrieve(REQUEST)).isEmpty();
	}

	private static RetrievedChunk chunk(String chunkId, DocumentStatus status, String text) {
		return new RetrievedChunk(chunkId, chunkId.substring(0, chunkId.indexOf('#')), "Business rules",
				DocumentType.BUSINESS_RULES, status, "2.3", "a".repeat(64), "Business rules › Loyalty programme", text,
				0.8);
	}

}
