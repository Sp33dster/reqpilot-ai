package com.reqpilot.reqpilot_ai.knowledge.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.reqpilot.reqpilot_ai.knowledge.MarkdownDocument;

import org.springframework.ai.tokenizer.TokenCountEstimator;

/**
 * Structure-aware chunking of Markdown documents. Deterministic: the same document and settings
 * always give the same chunks.
 *
 * <ol>
 * <li>The body is split into sections at headings ({@code #} to {@code ######}); headings inside
 * fenced code blocks are ignored. A chunk never spans two sections, and its title is the document
 * title plus the heading path below the top-level heading, e.g.
 * {@code Business rules › Orders and checkout › Order statuses}.</li>
 * <li>Each section is cut into units that must not be split: fenced code blocks, list items and
 * table rows (with their continuation lines) and sentences of paragraphs. A unit longer than the
 * token limit is split between words.</li>
 * <li>Units are packed greedily into chunks of at most {@code maxTokens} tokens. The next chunk of
 * the same section repeats the trailing whole units of the previous one, up to
 * {@code overlapTokens} tokens (no overlap if the last unit alone is longer).</li>
 * </ol>
 *
 * Chunk texts are verbatim substrings of the document, so quotes can be verified against them.
 * Token counts use the {@code cl100k_base} encoding of OpenAI embedding models (an estimate for
 * other models). Change {@link #VERSION} whenever the algorithm changes, so stored documents are
 * re-chunked on the next ingestion.
 */
public final class MarkdownChunker {

	public static final String VERSION = "markdown-sections-v1";

	static final String TITLE_SEPARATOR = " › ";

	private static final Pattern HEADING = Pattern.compile("^ {0,3}(#{1,6})[ \\t]+(.+?)(?:[ \\t]+#+)?[ \\t]*$");

	private static final Pattern FENCE = Pattern.compile("^ {0,3}(`{3,}|~{3,})");

	/** Start of a list item or table row: a new unit. */
	private static final Pattern ITEM_START = Pattern.compile("^\\s*(?:[-*+][ \\t]|\\d+[.)][ \\t]|\\|)");

	/** Whitespace after sentence-ending punctuation (optionally closed by a quote or bracket). */
	private static final Pattern SENTENCE_END = Pattern.compile("(?<=[.!?][\"')\\]]?)\\s+(?=\\S)");

	private static final Pattern WORD = Pattern.compile("\\S+");

	private final TokenCountEstimator tokens;

	private final int maxTokens;

	private final int overlapTokens;

	public MarkdownChunker(TokenCountEstimator tokens, int maxTokens, int overlapTokens) {
		if (maxTokens < 1 || overlapTokens < 0 || overlapTokens >= maxTokens) {
			throw new IllegalArgumentException("chunk sizes must satisfy 0 <= overlapTokens < maxTokens");
		}
		this.tokens = tokens;
		this.maxTokens = maxTokens;
		this.overlapTokens = overlapTokens;
	}

	public int maxTokens() {
		return maxTokens;
	}

	public int overlapTokens() {
		return overlapTokens;
	}

	/** @return the chunks in document order; ids {@code <documentId>#1}, {@code #2}, ... */
	public List<DocumentChunk> chunk(MarkdownDocument document) {
		List<DocumentChunk> chunks = new ArrayList<>();
		for (Section section : sections(document)) {
			for (String text : pack(section.text(), units(section.text()))) {
				int index = chunks.size() + 1;
				chunks.add(new DocumentChunk(document.documentId() + "#" + index, index, section.title(), text,
						tokens.estimate(text)));
			}
		}
		return chunks;
	}

	private record Section(String title, String text) {
	}

	/** A unit of a section text: {@code [start, end)}. */
	private record Unit(int start, int end) {
	}

	private static List<Section> sections(MarkdownDocument document) {
		List<Section> sections = new ArrayList<>();
		String[] headings = new String[6];
		String title = document.title();
		StringBuilder text = new StringBuilder();
		String fence = null;
		for (String line : document.body().split("\n", -1)) {
			Matcher fenceMatcher = FENCE.matcher(line);
			if (fenceMatcher.find()) {
				String marker = fenceMatcher.group(1);
				if (fence == null) {
					fence = marker;
				}
				else if (marker.charAt(0) == fence.charAt(0) && marker.length() >= fence.length()) {
					fence = null;
				}
			}
			else if (fence == null) {
				Matcher heading = HEADING.matcher(line);
				if (heading.matches()) {
					addSection(sections, title, text);
					int level = heading.group(1).length();
					headings[level - 1] = heading.group(2).strip();
					for (int deeper = level; deeper < headings.length; deeper++) {
						headings[deeper] = null;
					}
					title = title(document.title(), headings);
					text.setLength(0);
					continue;
				}
			}
			text.append(line).append('\n');
		}
		addSection(sections, title, text);
		return sections;
	}

	/** The top-level heading usually repeats the document title, so the path starts below it. */
	private static String title(String documentTitle, String[] headings) {
		StringBuilder title = new StringBuilder(documentTitle);
		for (int level = 1; level < headings.length; level++) {
			if (headings[level] != null) {
				title.append(TITLE_SEPARATOR).append(headings[level]);
			}
		}
		return title.toString();
	}

	private static void addSection(List<Section> sections, String title, StringBuilder text) {
		String content = text.toString().strip();
		if (!content.isEmpty()) {
			sections.add(new Section(title, content));
		}
	}

	private List<Unit> units(String text) {
		List<Unit> units = new ArrayList<>();
		int position = 0;
		int unitStart = -1;
		boolean inFence = false;
		boolean splittable = true;
		for (String line : text.split("\n", -1)) {
			int lineStart = position;
			int lineEnd = lineStart + line.length();
			position = lineEnd + 1;
			boolean fenceLine = FENCE.matcher(line).find();
			if (inFence) {
				if (fenceLine) {
					units.addAll(fit(text, new Unit(unitStart, lineEnd)));
					unitStart = -1;
					inFence = false;
				}
				continue;
			}
			boolean boundary = line.isBlank() || fenceLine || ITEM_START.matcher(line).find();
			if (boundary && unitStart >= 0) {
				units.addAll(split(text, new Unit(unitStart, trimEnd(text, lineStart)), splittable));
				unitStart = -1;
			}
			if (line.isBlank()) {
				continue;
			}
			if (unitStart < 0) {
				unitStart = lineStart + (line.length() - line.stripLeading().length());
				inFence = fenceLine;
				splittable = !fenceLine && !line.stripLeading().startsWith("|");
			}
		}
		if (unitStart >= 0) {
			units.addAll(split(text, new Unit(unitStart, trimEnd(text, text.length())), splittable && !inFence));
		}
		return units;
	}

	private static int trimEnd(String text, int end) {
		while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) {
			end--;
		}
		return end;
	}

	/** Paragraphs and list items are split into sentences; code and table rows are kept whole if they fit. */
	private List<Unit> split(String text, Unit block, boolean sentences) {
		if (!sentences) {
			return fit(text, block);
		}
		List<Unit> units = new ArrayList<>();
		Matcher matcher = SENTENCE_END.matcher(text).region(block.start(), block.end());
		int start = block.start();
		while (matcher.find()) {
			units.addAll(fit(text, new Unit(start, matcher.start())));
			start = matcher.end();
		}
		units.addAll(fit(text, new Unit(start, block.end())));
		return units;
	}

	/** Splits a unit longer than {@code maxTokens} between words (a single longer word is kept whole). */
	private List<Unit> fit(String text, Unit unit) {
		if (tokens(text, unit.start(), unit.end()) <= maxTokens) {
			return List.of(unit);
		}
		List<Unit> parts = new ArrayList<>();
		Matcher word = WORD.matcher(text).region(unit.start(), unit.end());
		int partStart = -1;
		int partEnd = -1;
		while (word.find()) {
			if (partStart >= 0 && tokens(text, partStart, word.end()) > maxTokens) {
				parts.add(new Unit(partStart, partEnd));
				partStart = -1;
			}
			if (partStart < 0) {
				partStart = word.start();
			}
			partEnd = word.end();
		}
		if (partStart >= 0) {
			parts.add(new Unit(partStart, partEnd));
		}
		return parts;
	}

	private List<String> pack(String text, List<Unit> units) {
		List<String> chunks = new ArrayList<>();
		int first = 0;
		while (first < units.size()) {
			int last = first;
			while (last + 1 < units.size() && tokens(text, units.get(first).start(), units.get(last + 1).end()) <= maxTokens) {
				last++;
			}
			chunks.add(text.substring(units.get(first).start(), units.get(last).end()));
			if (last + 1 >= units.size()) {
				break;
			}
			first = nextFirst(text, units, first, last);
		}
		return chunks;
	}

	/**
	 * Start of the next chunk: the earliest unit after {@code first} such that the units up to
	 * {@code last} fit into the overlap, provided the next chunk still fits a new unit.
	 */
	private int nextFirst(String text, List<Unit> units, int first, int last) {
		int next = last + 1;
		int end = units.get(last).end();
		for (int candidate = last; candidate > first; candidate--) {
			if (tokens(text, units.get(candidate).start(), end) > overlapTokens) {
				break;
			}
			next = candidate;
		}
		if (next <= last && tokens(text, units.get(next).start(), units.get(last + 1).end()) > maxTokens) {
			return last + 1;
		}
		return next;
	}

	private int tokens(String text, int start, int end) {
		return tokens.estimate(text.substring(start, end));
	}

}
