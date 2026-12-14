package com.reqpilot.reqpilot_ai.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.reqpilot.reqpilot_ai.shared.llm.EmbeddingGateway;

import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Test embeddings without a model: a normalised bag of words, each word (three or more letters or
 * digits, lowercased) hashed into one of {@code dimensions} components. Texts sharing words get a
 * positive cosine similarity, so rankings are meaningful and fully deterministic
 * ({@link String#hashCode()} is specified). Counts calls and records whether a transaction was open.
 */
public class DeterministicEmbeddingGateway implements EmbeddingGateway {

	public static final String MODEL_ID = "deterministic-test-embedding";

	private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]{3,}");

	private final int dimensions;

	private final AtomicInteger embeddedTexts = new AtomicInteger();

	private final AtomicBoolean calledInTransaction = new AtomicBoolean();

	public DeterministicEmbeddingGateway(int dimensions) {
		this.dimensions = dimensions;
	}

	@Override
	public float[] embed(String text) {
		return embedAll(List.of(text)).getFirst();
	}

	@Override
	public List<float[]> embedAll(List<String> texts) {
		if (TransactionSynchronizationManager.isActualTransactionActive()) {
			calledInTransaction.set(true);
		}
		embeddedTexts.addAndGet(texts.size());
		List<float[]> vectors = new ArrayList<>(texts.size());
		for (String text : texts) {
			vectors.add(vector(text, dimensions));
		}
		return vectors;
	}

	@Override
	public String modelId() {
		return MODEL_ID;
	}

	public int embeddedTexts() {
		return embeddedTexts.get();
	}

	public boolean calledInTransaction() {
		return calledInTransaction.get();
	}

	public void reset() {
		embeddedTexts.set(0);
		calledInTransaction.set(false);
	}

	public static float[] vector(String text, int dimensions) {
		float[] vector = new float[dimensions];
		Matcher word = WORD.matcher(text.toLowerCase(Locale.ROOT));
		while (word.find()) {
			vector[Math.floorMod(word.group().hashCode(), dimensions)] += 1f;
		}
		double norm = 0;
		for (float value : vector) {
			norm += value * value;
		}
		if (norm == 0) {
			vector[0] = 1f;
			return vector;
		}
		float length = (float) Math.sqrt(norm);
		for (int i = 0; i < vector.length; i++) {
			vector[i] /= length;
		}
		return vector;
	}

}
