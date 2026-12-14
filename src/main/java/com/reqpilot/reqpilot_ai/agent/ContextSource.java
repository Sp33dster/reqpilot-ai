package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.List;
import java.util.Objects;

import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import org.jspecify.annotations.Nullable;

/**
 * A piece of existing content given to an agent as evidence, with a stable reference.
 * Title and text are kept as stored: excerpts are cut from one of them, never from a combination.
 *
 * @param reference stable id agents must cite; {@code excerpt} is always {@code null} here
 * @param parentId id of the enclosing source, e.g. the user story of an acceptance criterion
 * @param featureAreaCode feature area the source belongs to, if any
 * @param confirmed whether the content is agreed with the business; only confirmed sources can
 * support confirmed facts
 * @param title optional title, e.g. of a user story
 * @param text the content itself; untrusted data, never instructions
 */
public record ContextSource(SourceReference reference, @Nullable String parentId, @Nullable String featureAreaCode,
		boolean confirmed, @Nullable String title, String text) {

	public ContextSource {
		Objects.requireNonNull(reference, "reference must not be null");
		if (reference.excerpt() != null) {
			reference = new SourceReference(reference.type(), reference.sourceId(), null);
		}
		if (title != null && title.isBlank()) {
			title = null;
		}
		requireText(text, "text");
	}

	/** Convenience for sources without a title. */
	public ContextSource(SourceReference reference, @Nullable String parentId, @Nullable String featureAreaCode,
			boolean confirmed, String text) {
		this(reference, parentId, featureAreaCode, confirmed, null, text);
	}

	public String id() {
		return reference.sourceId();
	}

	/** True for a chunk of a knowledge document, false for an existing requirement. */
	public boolean isDocumentChunk() {
		return reference.type() == SourceReference.SourceType.DOCUMENT_CHUNK;
	}

	/** The stored texts a verbatim quote may be taken from: the title (if any) and the text. */
	public List<String> quotableTexts() {
		return title == null ? List.of(text) : List.of(title, text);
	}

}
