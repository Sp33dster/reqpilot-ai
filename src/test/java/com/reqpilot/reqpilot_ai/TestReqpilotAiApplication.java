package com.reqpilot.reqpilot_ai;

import java.util.stream.Stream;

import org.springframework.boot.SpringApplication;

/**
 * Runs the application against a Testcontainers database. Docker Compose support is
 * disabled because the database is provided by {@link TestcontainersConfiguration}, so
 * no {@code .env} file is required.
 */
public class TestReqpilotAiApplication {

	private static final String DISABLE_DOCKER_COMPOSE = "--spring.docker.compose.enabled=false";

	public static void main(String[] args) {
		String[] arguments = Stream.concat(Stream.of(DISABLE_DOCKER_COMPOSE), Stream.of(args)).toArray(String[]::new);
		SpringApplication.from(ReqpilotAiApplication::main).with(TestcontainersConfiguration.class).run(arguments);
	}

}
