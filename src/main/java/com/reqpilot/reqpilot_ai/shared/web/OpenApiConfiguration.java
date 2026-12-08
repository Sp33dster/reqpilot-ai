package com.reqpilot.reqpilot_ai.shared.web;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI metadata for springdoc: the spec is served at {@code /v3/api-docs}, Swagger UI at
 * {@code /swagger-ui.html}.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

	@Bean
	OpenAPI reqpilotOpenApi() {
		return new OpenAPI().info(new Info().title("ReqPilot AI API")
			.version("v1")
			.description("Proof of Concept of a multi-agent requirements engineering assistant. Analyses "
					+ "incomplete feature briefs against existing requirements. Results are AI-generated "
					+ "and preliminary until the Quality Reviewer is implemented."));
	}

}
