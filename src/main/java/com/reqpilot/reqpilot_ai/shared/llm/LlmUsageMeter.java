package com.reqpilot.reqpilot_ai.shared.llm;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Collects {@link LlmUsage} of the calls made on the current thread while a {@link Scope} is open.
 * The workflow is synchronous, so the stage that opens a scope sees exactly the calls of its agent.
 * Gateway adapters report every completed call; without an open scope reports are ignored.
 *
 * <pre>
 * try (LlmUsageMeter.Scope scope = LlmUsageMeter.open()) {
 *     agent.execute(input);
 *     usage = scope.usage();
 * }
 * </pre>
 */
public final class LlmUsageMeter {

	private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();

	private LlmUsageMeter() {
	}

	/** Opens a scope on the current thread; an enclosing scope is restored on close. */
	public static Scope open() {
		Scope scope = new Scope(CURRENT.get());
		CURRENT.set(scope);
		return scope;
	}

	/**
	 * Reports a completed chat call. Token counts may be {@code null} when the provider sent none.
	 */
	public static void recordChatCall(String model, @Nullable Integer promptTokens, @Nullable Integer completionTokens,
			@Nullable Integer totalTokens) {
		Scope scope = CURRENT.get();
		if (scope != null) {
			scope.chatCall(model, promptTokens, completionTokens, totalTokens);
		}
	}

	/** Reports a completed embedding call (model id only; its tokens are not counted). */
	public static void recordEmbeddingCall(String model) {
		Scope scope = CURRENT.get();
		if (scope != null) {
			scope.model(model);
		}
	}

	public static final class Scope implements AutoCloseable {

		private final @Nullable Scope enclosing;

		private final List<String> models = new ArrayList<>();

		private int chatCalls;

		private boolean promptKnown = true;

		private boolean completionKnown = true;

		private boolean totalKnown = true;

		private long promptTokens;

		private long completionTokens;

		private long totalTokens;

		private Scope(@Nullable Scope enclosing) {
			this.enclosing = enclosing;
		}

		public LlmUsage usage() {
			boolean calls = chatCalls > 0;
			return new LlmUsage(chatCalls, models, calls && promptKnown ? promptTokens : null,
					calls && completionKnown ? completionTokens : null, calls && totalKnown ? totalTokens : null);
		}

		private void chatCall(String model, @Nullable Integer prompt, @Nullable Integer completion,
				@Nullable Integer total) {
			model(model);
			chatCalls++;
			Integer effectiveTotal = total != null ? total
					: prompt != null && completion != null ? Integer.valueOf(prompt + completion) : null;
			promptKnown &= prompt != null;
			completionKnown &= completion != null;
			totalKnown &= effectiveTotal != null;
			promptTokens += prompt == null ? 0 : prompt;
			completionTokens += completion == null ? 0 : completion;
			totalTokens += effectiveTotal == null ? 0 : effectiveTotal;
		}

		private void model(String model) {
			if (model != null && !model.isBlank() && !models.contains(model)) {
				models.add(model);
			}
		}

		@Override
		public void close() {
			if (enclosing == null) {
				CURRENT.remove();
			}
			else {
				CURRENT.set(enclosing);
			}
		}

	}

}
