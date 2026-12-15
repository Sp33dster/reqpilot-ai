package com.reqpilot.reqpilot_ai.report.quality;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.math.BigDecimal;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RatioTest {

	@ParameterizedTest(name = "{0} of {1} = {2}")
	@CsvSource(nullValues = "null", value = { "0,0,null", "0,3,0.0", "1,3,33.3", "2,3,66.7", "3,3,100.0", "1,8,12.5",
			"1,16,6.3" })
	void roundsHalfUpToOneDecimalAndHasNoPercentWithoutDenominator(int count, int total, String percent) {
		assertThat(Ratio.of(count, total))
			.isEqualTo(new Ratio(count, total, percent == null ? null : new BigDecimal(percent)));
	}

	@ParameterizedTest
	@CsvSource({ "-1,1", "2,1", "1,-1" })
	void rejectsImpossibleCounts(int count, int total) {
		assertThatIllegalArgumentException().isThrownBy(() -> Ratio.of(count, total));
	}

}
