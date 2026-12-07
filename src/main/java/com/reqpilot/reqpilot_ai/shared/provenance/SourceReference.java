package com.reqpilot.reqpilot_ai.shared.provenance;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * Points to a confirmed source fact that a statement relies on. Used to keep AI-generated
 * content traceable to, and separate from, the facts it was derived from.
 *
 * @param type kind of source
 * @param sourceId stable business identifier of the source, e.g. {@code US-LOY-01},
 * {@code US-LOY-01-AC1} or a document chunk id
 * @param excerpt optional verbatim quote from the source supporting the statement
 */
public record SourceReference(SourceType type, String sourceId, @Nullable String excerpt) {

	public SourceReference {
		Objects.requireNonNull(type, "type must not be null");
		if (sourceId == null || sourceId.isBlank()) {
			throw new IllegalArgumentException("sourceId must not be blank");
		}
		if (excerpt != null && excerpt.isBlank()) {
			excerpt = null;
		}
	}

	public static SourceReference userStory(String storyKey) {
		return new SourceReference(SourceType.USER_STORY, storyKey, null);
	}

	public static SourceReference acceptanceCriterion(String criterionKey) {
		return new SourceReference(SourceType.ACCEPTANCE_CRITERION, criterionKey, null);
	}

	public enum SourceType {

		/** An existing user story of the project. */
		USER_STORY,

		/** An acceptance criterion of an existing user story. */
		ACCEPTANCE_CRITERION,

		/** A chunk of an ingested source document (knowledge module, planned). */
		DOCUMENT_CHUNK

	}

}
