package com.reqpilot.reqpilot_ai.agent.discovery;

import java.util.List;

import com.reqpilot.reqpilot_ai.agent.AdditionalContextProvider;
import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.knowledge.KnowledgeQuery;
import com.reqpilot.reqpilot_ai.knowledge.KnowledgeRetrievalPort;
import com.reqpilot.reqpilot_ai.knowledge.RetrievedChunk;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference.SourceType;

import org.springframework.stereotype.Component;

/**
 * RAG context for the Context Discovery Agent: the document chunks of the request's project that
 * are most similar to the feature brief ({@link KnowledgeRetrievalPort}).
 *
 * <p>Each chunk becomes a {@link ContextSource} of type {@code DOCUMENT_CHUNK} with its stable chunk
 * id, the document's agreement status, a title naming document, version and section, and the chunk
 * text verbatim (untrusted data). It carries no {@code parentId}: the document itself is not a
 * source the model could cite.
 */
@Component
class KnowledgeContextProvider implements AdditionalContextProvider {

	private final KnowledgeRetrievalPort retrieval;

	KnowledgeContextProvider(KnowledgeRetrievalPort retrieval) {
		this.retrieval = retrieval;
	}

	@Override
	public List<ContextSource> retrieve(AnalysisRequest request) {
		return retrieval.retrieve(new KnowledgeQuery(request.projectKey(), request.featureDescription()))
			.stream()
			.map(KnowledgeContextProvider::source)
			.toList();
	}

	static ContextSource source(RetrievedChunk chunk) {
		return new ContextSource(new SourceReference(SourceType.DOCUMENT_CHUNK, chunk.chunkId(), null), null, null,
				chunk.confirmed(), chunk.sectionTitle() + " (" + chunk.documentId() + " v" + chunk.documentVersion() + ")",
				chunk.text());
	}

}
