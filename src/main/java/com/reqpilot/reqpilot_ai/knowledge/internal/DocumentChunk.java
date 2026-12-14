package com.reqpilot.reqpilot_ai.knowledge.internal;

/**
 * One chunk of a Markdown document, produced by {@link MarkdownChunker}.
 *
 * @param chunkId stable id within the project: {@code <documentId>#<index>}
 * @param index position in the document, starting at 1
 * @param sectionTitle document title and heading path
 * @param text verbatim substring of the document body
 * @param tokenCount estimated tokens of {@code text}
 */
public record DocumentChunk(String chunkId, int index, String sectionTitle, String text, int tokenCount) {

	/** Text sent to the embedding model: the heading path gives the chunk its context. */
	public String embeddingInput() {
		return sectionTitle + "\n\n" + text;
	}

}
