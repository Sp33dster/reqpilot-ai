package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;

/**
 * A finding of the Quality Reviewer about the generated specification: an AI assessment, never a
 * change of the specification. It refers to existing items by their unchanged ids.
 *
 * @param id report-scoped identifier, e.g. {@code QI-001}
 * @param kind whether the generated content is wrong ({@link Kind#ARTIFACT_DEFECT}) or the business
 * has to decide something first ({@link Kind#BUSINESS_CLARIFICATION})
 * @param affectedArtifactIds ids of the generated items concerned (e.g. {@code AC-002},
 * {@code TC-003}, {@code F-1}); never ids of existing requirements, which are sources
 * @param supportingSources sources (existing requirements, document chunks) the finding is based
 * on, e.g. the confirmed story a criterion contradicts; without excerpt
 * @param questionIds open questions the finding depends on or raises (business {@code Q-n},
 * technical {@code TQ-nnn}, reviewer {@code RQ-nnn})
 * @param explanation why this is an issue
 * @param recommendedAction what a person should do about it; a recommendation, not a decision
 */
public record QualityIssue(String id, QualityDimension dimension, Severity severity, Kind kind,
		List<String> affectedArtifactIds, List<SourceReference> supportingSources, List<String> questionIds,
		String explanation, String recommendedAction) {

	public static final Pattern ID_FORMAT = Pattern.compile("QI-\\d{3}");

	public QualityIssue {
		BusinessRequirement.requireId(id, ID_FORMAT);
		Objects.requireNonNull(dimension, "dimension must not be null");
		Objects.requireNonNull(severity, "severity must not be null");
		Objects.requireNonNull(kind, "kind must not be null");
		affectedArtifactIds = List.copyOf(affectedArtifactIds);
		supportingSources = List.copyOf(supportingSources);
		questionIds = List.copyOf(questionIds);
		requireText(explanation, "explanation");
		requireText(recommendedAction, "recommendedAction");
		if (kind == Kind.ARTIFACT_DEFECT && affectedArtifactIds.isEmpty()) {
			throw new IllegalArgumentException(id + " is an artifact defect without affected artifact");
		}
		if (kind == Kind.BUSINESS_CLARIFICATION && questionIds.isEmpty()) {
			throw new IllegalArgumentException(id + " needs a business clarification but names no question");
		}
	}

	/**
	 * Severity of an issue for the reviewing people.
	 */
	public enum Severity {

		/**
		 * The specification states something wrong as decided: it contradicts a confirmed source or
		 * presents an unsupported business rule as confirmed.
		 */
		CRITICAL,

		/** Prevents implementing or verifying an item: contradictory, untestable, ambiguous, missing. */
		MAJOR,

		/** Lowers quality without blocking: wording, redundancy, a missing optional link. */
		MINOR

	}

	public enum Kind {

		/** The generated content is defective and has to be corrected. */
		ARTIFACT_DEFECT,

		/** The content cannot be correct until the business answers a question. */
		BUSINESS_CLARIFICATION

	}

}
