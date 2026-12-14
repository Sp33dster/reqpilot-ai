package com.reqpilot.reqpilot_ai.knowledge.internal;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import com.reqpilot.reqpilot_ai.knowledge.DocumentType;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the knowledge module ({@code reqpilot.knowledge.*}), validated at startup.
 * The embedding model and the vector size are Spring AI settings
 * ({@code spring.ai.openai.embedding.model}, {@code spring.ai.vectorstore.pgvector.dimensions}).
 *
 * @param enabled {@code false} disables ingestion and makes retrieval return nothing (the "test" profile)
 * @param chunking chunk sizes in tokens
 * @param retrieval similarity search settings
 */
@Validated
@ConfigurationProperties("reqpilot.knowledge")
public record KnowledgeProperties(@DefaultValue("true") boolean enabled, @Valid @DefaultValue Chunking chunking,
		@Valid @DefaultValue Retrieval retrieval) {

	/**
	 * @param maxTokens upper bound per chunk
	 * @param overlapTokens upper bound of the text repeated from the previous chunk of the same section
	 */
	public record Chunking(@DefaultValue("400") @Min(50) @Max(2000) int maxTokens,
			@DefaultValue("50") @Min(0) int overlapTokens) {

		@AssertTrue(message = "overlap-tokens must be smaller than max-tokens")
		public boolean isOverlapSmallerThanChunk() {
			return overlapTokens < maxTokens;
		}

	}

	/**
	 * @param topK maximum number of chunks returned per query
	 * @param documentTypes document types searched; empty means all
	 */
	public record Retrieval(@DefaultValue("5") @Min(1) @Max(50) int topK, List<DocumentType> documentTypes) {

		public Retrieval {
			documentTypes = documentTypes == null ? List.of() : List.copyOf(documentTypes);
		}

	}

}
