package com.reqpilot.reqpilot_ai.agent.discovery;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.reqpilot.reqpilot_ai.agent.Assumption;
import com.reqpilot.reqpilot_ai.agent.ClarificationQuestion;
import com.reqpilot.reqpilot_ai.agent.ConfirmedFact;
import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.agent.KnowledgeGap;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import org.jspecify.annotations.Nullable;

/**
 * Validates the raw model answer and maps it onto the typed contract. Deterministic rules:
 *
 * <ul>
 * <li>All four lists must be present; every item needs its text fields; a fact needs at least
 * one source id and a quote. Violations fail the whole answer.</li>
 * <li>Every source id must be one of the sources given to the model. Unknown ids fail the answer.</li>
 * <li>A fact is kept as confirmed only if its quote (at least {@link #MIN_QUOTE_LENGTH}
 * characters, on word boundaries) occurs verbatim, case and whitespace ignored, in the title or
 * the text of at least one cited CONFIRMED source. The quote is accepted as decoded text or as
 * copied from the JSON-encoded prompt. The fact's sources are then exactly those sources, each
 * with the matching passage cut from the stored text as excerpt (never the model's wording).
 * Otherwise the fact is demoted to an {@link Assumption} with the reason.</li>
 * </ul>
 *
 * <p>Limit: this proves that the quoted passage exists in a confirmed source, not that the
 * statement means the same as the quote (e.g. a quote lifted out of a negated sentence). The
 * excerpt is kept so the statement can be checked against it; semantic consistency is the job of
 * the Quality Reviewer Agent (planned).
 *
 * Violation messages name fields and indexes only, never model output.
 */
final class ContextDiscoveryOutputMapper {

	static final int MAX_ITEMS_PER_LIST = 30;

	/** Shorter quotes ("the order") would match almost any source. */
	static final int MIN_QUOTE_LENGTH = 12;

	record Result(List<ConfirmedFact> confirmedFacts, List<KnowledgeGap> knowledgeGaps, List<Assumption> assumptions,
			List<ClarificationQuestion> clarificationQuestions, int demotedFacts) {
	}

	private final Map<String, ContextSource> sourcesById;

	private final List<String> violations = new ArrayList<>();

	private ContextDiscoveryOutputMapper(List<ContextSource> sources) {
		this.sourcesById = sources.stream().collect(Collectors.toMap(ContextSource::id, Function.identity()));
	}

	/**
	 * @return the validated content, or the list of violations
	 */
	static Mapping map(ContextDiscoveryResponse response, List<ContextSource> sources) {
		return new ContextDiscoveryOutputMapper(sources).mapResponse(response);
	}

	sealed interface Mapping {

	}

	record Valid(Result result) implements Mapping {
	}

	record Invalid(List<String> violations) implements Mapping {
	}

	private Mapping mapResponse(ContextDiscoveryResponse response) {
		List<ContextDiscoveryResponse.Fact> facts = requireList(response.confirmedFacts(), "confirmedFacts");
		List<ContextDiscoveryResponse.Gap> gaps = requireList(response.knowledgeGaps(), "knowledgeGaps");
		List<ContextDiscoveryResponse.AssumptionItem> assumptionItems = requireList(response.assumptions(),
				"assumptions");
		List<ContextDiscoveryResponse.Question> questions = requireList(response.clarificationQuestions(),
				"clarificationQuestions");

		List<ConfirmedFact> confirmedFacts = new ArrayList<>();
		List<Assumption> assumptions = new ArrayList<>();
		List<Assumption> demoted = new ArrayList<>();
		List<KnowledgeGap> knowledgeGaps = new ArrayList<>();
		List<ClarificationQuestion> clarificationQuestions = new ArrayList<>();

		for (int i = 0; i < facts.size(); i++) {
			mapFact(facts.get(i), "confirmedFacts[" + i + "]", confirmedFacts, demoted);
		}
		for (int i = 0; i < gaps.size(); i++) {
			String path = "knowledgeGaps[" + i + "]";
			ContextDiscoveryResponse.Gap gap = gaps.get(i);
			if (requireItem(gap, path)) {
				String description = requireText(gap.description(), path + ".description");
				List<SourceReference> related = references(gap.relatedSourceIds(), path + ".relatedSourceIds");
				if (description != null) {
					knowledgeGaps.add(new KnowledgeGap("G-" + (knowledgeGaps.size() + 1), description, related));
				}
			}
		}
		for (int i = 0; i < assumptionItems.size(); i++) {
			String path = "assumptions[" + i + "]";
			ContextDiscoveryResponse.AssumptionItem item = assumptionItems.get(i);
			if (requireItem(item, path)) {
				String statement = requireText(item.statement(), path + ".statement");
				String rationale = requireText(item.rationale(), path + ".rationale");
				List<SourceReference> basedOn = references(item.basedOnSourceIds(), path + ".basedOnSourceIds");
				if (statement != null && rationale != null) {
					assumptions.add(new Assumption("A-" + (assumptions.size() + 1), statement, rationale, basedOn));
				}
			}
		}
		for (int i = 0; i < questions.size(); i++) {
			String path = "clarificationQuestions[" + i + "]";
			ContextDiscoveryResponse.Question item = questions.get(i);
			if (requireItem(item, path)) {
				String question = requireText(item.question(), path + ".question");
				String rationale = requireText(item.rationale(), path + ".rationale");
				List<SourceReference> related = references(item.relatedSourceIds(), path + ".relatedSourceIds");
				if (question != null && rationale != null) {
					clarificationQuestions.add(new ClarificationQuestion("Q-" + (clarificationQuestions.size() + 1),
							question, rationale, related));
				}
			}
		}

		if (!violations.isEmpty()) {
			return new Invalid(violations);
		}
		for (Assumption assumption : demoted) {
			assumptions.add(new Assumption("A-" + (assumptions.size() + 1), assumption.statement(),
					assumption.rationale(), assumption.basedOn()));
		}
		return new Valid(new Result(confirmedFacts, knowledgeGaps, assumptions, clarificationQuestions,
				demoted.size()));
	}

	private void mapFact(ContextDiscoveryResponse.@Nullable Fact fact, String path, List<ConfirmedFact> confirmed,
			List<Assumption> demoted) {
		if (!requireItem(fact, path)) {
			return;
		}
		int violationsBefore = violations.size();
		String statement = requireText(fact.statement(), path + ".statement");
		String quote = requireText(fact.quote(), path + ".quote");
		if (fact.sourceIds() == null || fact.sourceIds().isEmpty()) {
			violations.add(path + ".sourceIds is missing");
			return;
		}
		List<SourceReference> cited = references(fact.sourceIds(), path + ".sourceIds");
		if (violations.size() > violationsBefore) {
			return;
		}

		// The model sees sources JSON-encoded; accept the quote as decoded text or copied encoded.
		List<String> quoteCandidates = Stream.of(quote, decodeJsonEscapes(quote))
			.map(ContextDiscoveryOutputMapper::normalizeQuote)
			.distinct()
			.toList();
		String normalizedQuote = quoteCandidates.getFirst();
		List<ContextSource> citedConfirmed = cited.stream()
			.map(reference -> sourcesById.get(reference.sourceId()))
			.filter(ContextSource::confirmed)
			.toList();
		String rationale = null;
		List<SourceReference> sources = new ArrayList<>();
		if (citedConfirmed.isEmpty()) {
			rationale = "Proposed as a confirmed fact, but all cited sources are drafts that are not agreed with the business.";
		}
		else if (normalizedQuote.length() < MIN_QUOTE_LENGTH) {
			rationale = "Proposed as a confirmed fact, but the supporting quote is too short to be verified.";
		}
		else {
			for (ContextSource source : citedConfirmed) {
				String excerpt = findExcerpt(source, quoteCandidates);
				if (excerpt != null) {
					sources.add(new SourceReference(source.reference().type(), source.id(), excerpt));
				}
			}
			if (sources.isEmpty()) {
				rationale = "Proposed as a confirmed fact, but the quoted text does not occur in the cited confirmed sources.";
			}
		}
		if (rationale != null) {
			demoted.add(new Assumption("pending", statement, rationale, cited));
			return;
		}
		// Only sources that contain the quote back the fact; other citations (e.g. drafts) are dropped.
		confirmed.add(new ConfirmedFact("F-" + (confirmed.size() + 1), statement, sources));
	}

	private <T> List<T> requireList(@Nullable List<T> list, String field) {
		if (list == null) {
			violations.add(field + " is missing");
			return List.of();
		}
		if (list.size() > MAX_ITEMS_PER_LIST) {
			violations.add(field + " has " + list.size() + " items, at most " + MAX_ITEMS_PER_LIST + " are allowed");
			return List.of();
		}
		return list;
	}

	private boolean requireItem(@Nullable Object item, String path) {
		if (item == null) {
			violations.add(path + " is missing");
			return false;
		}
		return true;
	}

	private @Nullable String requireText(@Nullable String value, String path) {
		if (value == null || value.isBlank()) {
			violations.add(path + " is missing");
			return null;
		}
		return value.strip();
	}

	/** Resolves ids to references with the type of the known source; records unknown ids. */
	private List<SourceReference> references(@Nullable List<String> ids, String path) {
		if (ids == null) {
			return List.of();
		}
		List<SourceReference> references = new ArrayList<>();
		Set<String> seen = new LinkedHashSet<>();
		for (int i = 0; i < ids.size(); i++) {
			String id = ids.get(i) == null ? null : ids.get(i).strip();
			ContextSource source = id == null ? null : sourcesById.get(id);
			if (source == null) {
				violations.add(path + "[" + i + "] is not the id of a provided source");
			}
			else if (seen.add(id)) {
				references.add(source.reference());
			}
		}
		return references;
	}

	/**
	 * Lowercase, whitespace runs collapsed, surrounding quote marks and trailing dots removed.
	 */
	private static String normalizeQuote(String quote) {
		return Normalized.of(quote).text().replaceAll("^[\"'“”‘’]+|[\"'“”‘’.]+$", "").strip();
	}

	/**
	 * Decodes JSON string escapes ({@code \"}, {@code \\}, {@code \n}, {@code \}{@code uXXXX}, ...),
	 * for quotes copied from the JSON-encoded prompt. Malformed escapes are kept as they are.
	 */
	static String decodeJsonEscapes(String text) {
		if (text.indexOf('\\') < 0) {
			return text;
		}
		StringBuilder decoded = new StringBuilder(text.length());
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c != '\\' || i + 1 >= text.length()) {
				decoded.append(c);
				continue;
			}
			char next = text.charAt(i + 1);
			String simple = switch (next) {
				case '"' -> "\"";
				case '\\' -> "\\";
				case '/' -> "/";
				case 'b' -> "\b";
				case 'f' -> "\f";
				case 'n' -> "\n";
				case 'r' -> "\r";
				case 't' -> "\t";
				default -> null;
			};
			if (simple != null) {
				decoded.append(simple);
				i++;
			}
			else if (next == 'u' && i + 5 < text.length() && text.substring(i + 2, i + 6).matches("[0-9a-fA-F]{4}")) {
				decoded.append((char) Integer.parseInt(text.substring(i + 2, i + 6), 16));
				i += 5;
			}
			else {
				decoded.append(c);
			}
		}
		return decoded.toString();
	}

	/**
	 * @return the passage of the source's title or text that matches one of the normalised quote
	 * candidates, cut from the stored text (original case and punctuation), or {@code null}
	 */
	private static @Nullable String findExcerpt(ContextSource source, List<String> quoteCandidates) {
		for (String text : source.quotableTexts()) {
			for (String candidate : quoteCandidates) {
				String excerpt = findVerbatim(text, candidate);
				if (excerpt != null) {
					return excerpt;
				}
			}
		}
		return null;
	}

	/**
	 * Finds the quote on word boundaries: a quote must not start or end in the middle of a word
	 * ("ints for purchases" does not match "points for purchases").
	 */
	private static @Nullable String findVerbatim(String sourceText, String normalizedQuote) {
		if (normalizedQuote.isEmpty()) {
			return null;
		}
		Normalized source = Normalized.of(sourceText);
		String text = source.text();
		for (int start = text.indexOf(normalizedQuote); start >= 0; start = text.indexOf(normalizedQuote, start + 1)) {
			int end = start + normalizedQuote.length() - 1;
			if (isBoundary(text, start - 1, start) && isBoundary(text, end + 1, end)) {
				return sourceText.substring(source.originalIndex()[start], source.originalIndex()[end] + 1);
			}
		}
		return null;
	}

	/** True if the match edge at {@code edge} does not split a word with the neighbour at {@code outside}. */
	private static boolean isBoundary(String text, int outside, int edge) {
		return outside < 0 || outside >= text.length() || !Character.isLetterOrDigit(text.charAt(outside))
				|| !Character.isLetterOrDigit(text.charAt(edge));
	}

	/** Java whitespace plus Unicode space separators such as the no-break space (U+00A0). */
	private static boolean isSpace(char c) {
		return Character.isWhitespace(c) || Character.isSpaceChar(c);
	}

	/**
	 * Text lowercased per character with whitespace runs collapsed to one space and trimmed;
	 * {@code originalIndex[i]} is the position of normalised character {@code i} in the original.
	 */
	private record Normalized(String text, int[] originalIndex) {

		static Normalized of(String original) {
			StringBuilder text = new StringBuilder(original.length());
			int[] index = new int[original.length()];
			boolean pendingSpace = false;
			for (int i = 0; i < original.length(); i++) {
				char c = original.charAt(i);
				if (isSpace(c)) {
					pendingSpace = !text.isEmpty();
					continue;
				}
				if (pendingSpace) {
					index[text.length()] = i - 1;
					text.append(' ');
					pendingSpace = false;
				}
				index[text.length()] = i;
				text.append(Character.toLowerCase(c));
			}
			return new Normalized(text.toString(), Arrays.copyOf(index, text.length()));
		}
	}

}
