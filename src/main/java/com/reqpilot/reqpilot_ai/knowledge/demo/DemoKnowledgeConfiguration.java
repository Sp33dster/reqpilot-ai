package com.reqpilot.reqpilot_ai.knowledge.demo;

import com.reqpilot.reqpilot_ai.knowledge.KnowledgeIngestionService;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Ingests the demo knowledge base at startup only when explicitly requested with
 * {@code reqpilot.knowledge.demo.ingest-on-startup=true}. Off by default and not set by the
 * {@code demo} profile: a standard startup never calls the embedding model. Repeated runs skip
 * unchanged documents, so only new or changed documents are embedded.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "reqpilot.knowledge.demo.ingest-on-startup", havingValue = "true")
class DemoKnowledgeConfiguration {

	@Bean
	ApplicationRunner demoKnowledgeBaseIngestion(KnowledgeIngestionService ingestion) {
		return arguments -> DemoKnowledgeBase.ingest(ingestion);
	}

}
