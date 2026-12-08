package com.reqpilot.reqpilot_ai.report;

import java.util.Locale;

/**
 * How much source context the report contains. Generated content, open items and coverage are
 * always complete.
 */
public enum ReportDetail {

	/** Only the existing requirements and other sources that the analysis cites. */
	SUMMARY,

	/** Every source given to the agents. */
	FULL;

	/**
	 * Case-insensitive, e.g. {@code summary}.
	 * @throws IllegalArgumentException for any other value
	 */
	public static ReportDetail parse(String value) {
		for (ReportDetail detail : values()) {
			if (detail.name().equals(value.strip().toUpperCase(Locale.ROOT))) {
				return detail;
			}
		}
		throw new IllegalArgumentException("detail must be one of summary, full");
	}

}
