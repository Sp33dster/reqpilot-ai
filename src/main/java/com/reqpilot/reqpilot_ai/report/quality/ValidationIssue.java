package com.reqpilot.reqpilot_ai.report.quality;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.List;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One finding of the report quality gate, deterministic or taken from the semantic review. The
 * message names ids, fields and fixed text only, never model output (the reviewer's own text stays
 * in the review section of the report).
 *
 * @param artifactIds ids of the items concerned, in report order; may be empty (e.g. no criteria)
 */
// category is derived from the code: written for clients, ignored when a stored report is read
@JsonIgnoreProperties(value = "category", allowGetters = true)
public record ValidationIssue(Code code, Origin origin, List<String> artifactIds, String message) {

	public ValidationIssue {
		Objects.requireNonNull(code, "code must not be null");
		Objects.requireNonNull(origin, "origin must not be null");
		artifactIds = List.copyOf(artifactIds);
		requireText(message, "message");
	}

	static ValidationIssue deterministic(Code code, List<String> artifactIds, String message) {
		return new ValidationIssue(code, Origin.DETERMINISTIC, artifactIds, message);
	}

	/** Derived from the code; serialized so that clients need no code-to-category table. */
	@JsonProperty("category")
	public Category category() {
		return code.category();
	}

	/** What an issue means for the report status; see {@link ReportStatusResolver}. */
	public enum Category {

		/** The report is not structurally usable: the execution fails. */
		STRUCTURE,

		/** A correctable defect of the generated artifacts: revision required. */
		ARTIFACT_QUALITY,

		/** An unresolved business decision blocks part of the specification: clarification needed. */
		BUSINESS_DECISION,

		/**
		 * The semantic review is missing (reviewer call failed or its output was rejected). Not a
		 * defect of the artifacts, so no revision; but the report cannot be ready for review either:
		 * clarification needed (run the analysis again).
		 */
		REVIEW_MISSING,

		/** Worth reading, no effect on the status. */
		ADVISORY

	}

	/** Who found the issue. */
	public enum Origin {

		/** Java checks of structure, relationships, references and coverage. */
		DETERMINISTIC,

		/** A Quality Reviewer finding (an AI assessment) or the missing review. */
		SEMANTIC_REVIEW

	}

	public enum Code {

		REQUIRED_FIELD_MISSING(Category.STRUCTURE),
		DUPLICATE_ID(Category.STRUCTURE),
		NO_ACCEPTANCE_CRITERIA(Category.ARTIFACT_QUALITY),
		UNKNOWN_PARENT(Category.ARTIFACT_QUALITY),
		REQUIREMENT_WITHOUT_STORY(Category.ARTIFACT_QUALITY),
		STORY_WITHOUT_CRITERION(Category.ARTIFACT_QUALITY),
		UNKNOWN_REFERENCE(Category.ARTIFACT_QUALITY),
		UNKNOWN_SOURCE(Category.ARTIFACT_QUALITY),
		UNSUPPORTED_CONFIRMED_FACT(Category.ARTIFACT_QUALITY),
		GROUNDED_WITHOUT_EVIDENCE(Category.ARTIFACT_QUALITY),
		MISSING_TEST_COVERAGE(Category.ARTIFACT_QUALITY),
		UNDECIDED_RESULT_NOT_PENDING(Category.ARTIFACT_QUALITY),
		INVALID_REVIEW_REFERENCE(Category.ARTIFACT_QUALITY),
		REVIEW_UNAVAILABLE(Category.REVIEW_MISSING),
		REVIEW_ARTIFACT_DEFECT(Category.ARTIFACT_QUALITY),
		BLOCKED_CRITERION(Category.BUSINESS_DECISION),
		REVIEW_BUSINESS_CLARIFICATION(Category.BUSINESS_DECISION),
		REVIEW_MINOR_FINDING(Category.ADVISORY);

		private final Category category;

		Code(Category category) {
			this.category = category;
		}

		public Category category() {
			return category;
		}

	}

}
