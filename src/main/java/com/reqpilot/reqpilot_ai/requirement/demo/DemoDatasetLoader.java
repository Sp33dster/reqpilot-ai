package com.reqpilot.reqpilot_ai.requirement.demo;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.annotation.Transactional;

/**
 * Loads the synthetic {@code ECOMMERCE} demo dataset ({@value #SCRIPT}).
 *
 * <p>Demo data is kept out of the Flyway migrations, so production databases never receive it.
 * The script is idempotent: every call replaces the demo project with identical content inside
 * one transaction, so the dataset can be reloaded reproducibly.
 */
public class DemoDatasetLoader {

	static final String SCRIPT = "demo/ecommerce-demo-dataset.sql";

	public static final String PROJECT_KEY = "ECOMMERCE";

	private static final Logger log = LoggerFactory.getLogger(DemoDatasetLoader.class);

	private final DataSource dataSource;

	DemoDatasetLoader(DataSource dataSource) {
		this.dataSource = dataSource;
	}

	@Transactional
	public void load() {
		var populator = new ResourceDatabasePopulator(new ClassPathResource(SCRIPT));
		populator.setSqlScriptEncoding("UTF-8");
		// Uses the transaction-bound connection (DataSourceUtils), so the whole script is atomic.
		populator.execute(dataSource);
		log.info("Demo dataset {} loaded from {}", PROJECT_KEY, SCRIPT);
	}

}
