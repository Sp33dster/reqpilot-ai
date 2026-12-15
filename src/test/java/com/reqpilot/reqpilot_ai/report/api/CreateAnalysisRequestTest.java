package com.reqpilot.reqpilot_ai.report.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.Test;

class CreateAnalysisRequestTest {

	@Test
	void mapsToTheDomainRequest() {
		var request = new CreateAnalysisRequest("ECOMMERCE", "LOYALTY", "Points for purchases.").toAnalysisRequest();

		assertThat(request.projectKey()).isEqualTo("ECOMMERCE");
		assertThat(request.featureAreaCode()).isEqualTo("LOYALTY");
		assertThat(request.featureDescription()).isEqualTo("Points for purchases.");
	}

	@Test
	void reportsDomainRejectionsWithApiFieldNames() {
		// Bypasses Bean Validation on purpose: the safety net for values only the domain rejects.
		assertThatThrownBy(() -> new CreateAnalysisRequest("ECOMMERCE", "LOYALTY", " ").toAnalysisRequest())
			.isInstanceOf(InvalidAnalysisRequestException.class)
			.hasMessage("featureBrief must not be blank");
		assertThatThrownBy(() -> new CreateAnalysisRequest(" ", "LOYALTY", "Brief").toAnalysisRequest())
			.hasMessage("projectId must not be blank");
	}

	@Test
	void rejectsANulCharacterWhichTheDatabaseCannotStore() {
		try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
			Validator validator = factory.getValidator();

			assertThat(validator.validate(new CreateAnalysisRequest("ECOMMERCE", "LOYALTY", "Points" + (char) 0)))
				.extracting(violation -> violation.getPropertyPath().toString())
				.containsExactly("featureBrief");
			assertThat(validator.validate(new CreateAnalysisRequest("ECOMMERCE", "LOYALTY", "Points\nfor\tpurchases.")))
				.isEmpty();
		}
	}

}
