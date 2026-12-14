package com.reqpilot.reqpilot_ai.knowledge;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A Markdown knowledge document with its metadata.
 *
 * <p>Source format: a front matter block of {@code key: value} lines between two {@code ---} lines
 * ({@code title}, {@code type}, {@code status}, {@code version}; all required, no other keys),
 * followed by the Markdown body. Line endings are normalised to LF.
 *
 * <pre>
 * ---
 * title: Business rules
 * type: BUSINESS_RULES
 * status: CONFIRMED
 * version: 2.3
 * ---
 * # Business rules
 * ...
 * </pre>
 *
 * @param documentId stable id, unique within a project: lowercase letters, digits and hyphens
 * @param title human-readable title
 * @param type kind of document
 * @param status agreement status; only {@code CONFIRMED} documents can support confirmed facts
 * @param version version declared by the authors, e.g. {@code 2.3}
 * @param body Markdown content without the front matter, LF line endings
 */
public record MarkdownDocument(String documentId, String title, DocumentType type, DocumentStatus status,
		String version, String body) {

	public static final Pattern DOCUMENT_ID = Pattern.compile("[a-z0-9][a-z0-9-]{0,63}");

	private static final Pattern FRONT_MATTER_LINE = Pattern.compile("([a-z]+):\\s*(.*?)\\s*");

	private static final List<String> KEYS = List.of("title", "type", "status", "version");

	private static final int MAX_TITLE_LENGTH = 200;

	private static final int MAX_VERSION_LENGTH = 32;

	public MarkdownDocument {
		requireText(documentId, "documentId");
		if (!DOCUMENT_ID.matcher(documentId).matches()) {
			throw new IllegalArgumentException("documentId must match " + DOCUMENT_ID.pattern());
		}
		requireText(title, "title");
		if (title.length() > MAX_TITLE_LENGTH) {
			throw new IllegalArgumentException("title must have at most " + MAX_TITLE_LENGTH + " characters");
		}
		Objects.requireNonNull(type, "type must not be null");
		Objects.requireNonNull(status, "status must not be null");
		requireText(version, "version");
		if (version.length() > MAX_VERSION_LENGTH) {
			throw new IllegalArgumentException("version must have at most " + MAX_VERSION_LENGTH + " characters");
		}
		requireText(body, "body");
		body = normalizeLineEndings(body);
	}

	/**
	 * Parses a document with front matter.
	 * @param documentId stable id, e.g. derived from the file name
	 * @param source complete Markdown source including the front matter
	 * @throws IllegalArgumentException if the front matter is missing or invalid; the message names
	 * the document and the key, never the content
	 */
	public static MarkdownDocument parse(String documentId, String source) {
		requireText(source, "source");
		List<String> lines = normalizeLineEndings(source).lines().toList();
		if (lines.isEmpty() || !lines.getFirst().strip().equals("---")) {
			throw invalid(documentId, "must start with a front matter block ('---')");
		}
		Map<String, String> values = new LinkedHashMap<>();
		int end = -1;
		for (int i = 1; i < lines.size(); i++) {
			String line = lines.get(i);
			if (line.strip().equals("---")) {
				end = i;
				break;
			}
			if (line.isBlank()) {
				continue;
			}
			Matcher matcher = FRONT_MATTER_LINE.matcher(line);
			if (!matcher.matches() || !KEYS.contains(matcher.group(1))) {
				throw invalid(documentId, "front matter line " + (i + 1) + " is not one of " + KEYS + " as 'key: value'");
			}
			if (values.put(matcher.group(1), matcher.group(2)) != null) {
				throw invalid(documentId, "front matter key '" + matcher.group(1) + "' is repeated");
			}
		}
		if (end < 0) {
			throw invalid(documentId, "front matter block is not closed ('---')");
		}
		for (String key : KEYS) {
			if (values.getOrDefault(key, "").isBlank()) {
				throw invalid(documentId, "front matter key '" + key + "' is missing");
			}
		}
		String body = String.join("\n", lines.subList(end + 1, lines.size()));
		return new MarkdownDocument(documentId, values.get("title"),
				enumValue(DocumentType.class, values.get("type"), documentId, "type"),
				enumValue(DocumentStatus.class, values.get("status"), documentId, "status"), values.get("version"),
				body);
	}

	/**
	 * SHA-256 (hex) over the metadata and the body. Any change of content or metadata, e.g. the
	 * status, produces a different hash, so re-ingestion detects it.
	 */
	public String contentHash() {
		String canonical = String.join("\n", documentId, title, type.name(), status.name(), version, body);
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is not available", ex);
		}
	}

	private static <E extends Enum<E>> E enumValue(Class<E> type, String value, String documentId, String key) {
		try {
			return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
		}
		catch (IllegalArgumentException ex) {
			throw invalid(documentId, "front matter key '" + key + "' must be one of "
					+ List.of(type.getEnumConstants()));
		}
	}

	private static IllegalArgumentException invalid(String documentId, String problem) {
		return new IllegalArgumentException("Knowledge document " + documentId + ": " + problem);
	}

	private static String normalizeLineEndings(String text) {
		return text.replace("\r\n", "\n").replace('\r', '\n');
	}

}
