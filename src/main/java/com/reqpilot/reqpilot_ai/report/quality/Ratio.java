package com.reqpilot.reqpilot_ai.report.quality;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.jspecify.annotations.Nullable;

/**
 * A reproducible share: {@code count} of {@code total}, and the percentage rounded half-up to one
 * decimal. With {@code total == 0} the share is not defined: {@code percent} is {@code null}
 * (never 0 % and never 100 %).
 */
public record Ratio(int count, int total, @Nullable BigDecimal percent) {

	public Ratio {
		if (count < 0 || total < 0 || count > total) {
			throw new IllegalArgumentException("count must be between 0 and total");
		}
		if (total == 0 && percent != null) {
			throw new IllegalArgumentException("a ratio with total 0 has no percent");
		}
	}

	public static Ratio of(long count, long total) {
		BigDecimal percent = total == 0 ? null
				: BigDecimal.valueOf(count * 100).divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP);
		return new Ratio(Math.toIntExact(count), Math.toIntExact(total), percent);
	}

}
