package com.reqpilot.reqpilot_ai.knowledge.demo;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import com.reqpilot.reqpilot_ai.knowledge.IngestionReport;
import com.reqpilot.reqpilot_ai.knowledge.KnowledgeIngestionService;
import com.reqpilot.reqpilot_ai.knowledge.MarkdownDocument;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * The synthetic knowledge base of the {@code ECOMMERCE} demo project ({@value #LOCATION}): one
 * Markdown document per file, document id = file name without {@code .md}. Demo data, kept out of
 * the migrations like the SQL demo dataset (see docs/demo-dataset.md).
 */
public final class DemoKnowledgeBase {

	/** Same project as the SQL demo dataset; the knowledge module does not depend on the requirement module. */
	public static final String PROJECT_KEY = "ECOMMERCE";

	static final String LOCATION = "classpath:demo/knowledge/*.md";

	private DemoKnowledgeBase() {
	}

	/** @return the documents, sorted by id */
	public static List<MarkdownDocument> documents() {
		try {
			Resource[] resources = new PathMatchingResourcePatternResolver().getResources(LOCATION);
			return Arrays.stream(resources)
				.map(DemoKnowledgeBase::parse)
				.sorted(Comparator.comparing(MarkdownDocument::documentId))
				.toList();
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Demo knowledge base " + LOCATION + " cannot be read", ex);
		}
	}

	/** Ingests the demo documents; unchanged documents are skipped (no embedding calls). */
	public static IngestionReport ingest(KnowledgeIngestionService ingestion) {
		return ingestion.ingest(PROJECT_KEY, documents());
	}

	private static MarkdownDocument parse(Resource resource) {
		String fileName = resource.getFilename();
		if (fileName == null || !fileName.endsWith(".md")) {
			throw new IllegalStateException("Unexpected demo knowledge resource " + resource.getDescription());
		}
		try {
			return MarkdownDocument.parse(fileName.substring(0, fileName.length() - ".md".length()),
					resource.getContentAsString(StandardCharsets.UTF_8));
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Demo knowledge document " + fileName + " cannot be read", ex);
		}
	}

}
