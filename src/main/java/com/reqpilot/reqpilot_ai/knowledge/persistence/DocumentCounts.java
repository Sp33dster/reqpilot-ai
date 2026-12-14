package com.reqpilot.reqpilot_ai.knowledge.persistence;

/**
 * Stored documents of one project: all of them, and those embedded by one particular model.
 *
 * @param total all documents of the project
 * @param withModel documents whose chunks were embedded by the requested model
 */
public record DocumentCounts(long total, long withModel) {
}
