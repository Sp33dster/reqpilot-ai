package com.reqpilot.reqpilot_ai.requirement.demo;

import javax.sql.DataSource;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The loader is always available (e.g. for tests); it runs at startup only when
 * {@code reqpilot.demo.load-on-startup=true}, which the {@code demo} profile sets.
 */
@Configuration(proxyBeanMethods = false)
class DemoDatasetConfiguration {

	@Bean
	DemoDatasetLoader demoDatasetLoader(DataSource dataSource) {
		return new DemoDatasetLoader(dataSource);
	}

	@Bean
	@ConditionalOnProperty(name = "reqpilot.demo.load-on-startup", havingValue = "true")
	ApplicationRunner demoDatasetStartupLoader(DemoDatasetLoader loader) {
		return arguments -> loader.load();
	}

}
