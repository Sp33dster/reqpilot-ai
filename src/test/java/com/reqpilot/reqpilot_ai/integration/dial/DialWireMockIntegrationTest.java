package com.reqpilot.reqpilot_ai.integration.dial;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.reqpilot.reqpilot_ai.shared.llm.EmbeddingGateway;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGateway;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import com.reqpilot.reqpilot_ai.shared.llm.LlmResponseFormatException;
import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/**
 * Verifies the exact HTTP contract sent to DIAL (path, api-version, Api-Key header) and the
 * handling of successful and malformed responses, against a local WireMock server.
 */
@DialAdapterTest
// Models are pinned so that DIAL_CHAT_MODEL / DIAL_EMBEDDING_MODEL in the developer's shell cannot
// change the request paths expected by the stubs.
@TestPropertySource(properties = { "reqpilot.dial.api-key=test-key",
		"spring.ai.openai.chat.model=anthropic.claude-sonnet-5-5",
		"spring.ai.openai.embedding.model=text-embedding-3-small-1", "spring.ai.openai.embedding.max-retries=0",
		"spring.ai.openai.chat.timeout=1s" })
@ExtendWith(OutputCaptureExtension.class)
class DialWireMockIntegrationTest {

	private static final String CHAT_PATH = "/openai/deployments/anthropic.claude-sonnet-5-5/chat/completions";

	private static final String EMBEDDINGS_PATH = "/openai/deployments/text-embedding-3-small-1/embeddings";

	@RegisterExtension
	static WireMockExtension dial = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

	@DynamicPropertySource
	static void dialProperties(DynamicPropertyRegistry registry) {
		registry.add("reqpilot.dial.base-url", dial::baseUrl);
	}

	record Capital(String country, String city) {
	}

	@Autowired
	private LlmGateway llmGateway;

	@Autowired
	private EmbeddingGateway embeddingGateway;

	/** Guards every test: a failure must come from the stubbed response, not from a 404 on a wrong path. */
	@AfterEach
	void allRequestsMatchedAStub() {
		assertThat(dial.findAllUnmatchedRequests()).as("requests not matching any DIAL stub").isEmpty();
	}

	@Test
	void sendsChatCompletionToDeploymentPathWithApiKeyHeaderAndApiVersion() {
		dial.stubFor(post(urlPathEqualTo(CHAT_PATH)).willReturn(okJson(chatCompletion("pong"))));

		String answer = llmGateway.generateText(LlmPrompt.of("Be brief.", "ping"));

		assertThat(answer).isEqualTo("pong");
		dial.verify(postRequestedFor(urlPathEqualTo(CHAT_PATH))
			.withQueryParam("api-version", equalTo("2024-10-21"))
			.withHeader("Api-Key", equalTo("test-key"))
			.withHeader("Authorization", absent())
			.withRequestBody(matchingJsonPath("$.model", equalTo("anthropic.claude-sonnet-5-5")))
			.withRequestBody(matchingJsonPath("$.messages[0].role", equalTo("system")))
			.withRequestBody(matchingJsonPath("$.messages[1].role", equalTo("user")))
			.withRequestBody(matchingJsonPath("$.messages[1].content", equalTo("ping"))));
	}

	@Test
	void mapsStructuredJsonAnswerToRecord() {
		dial.stubFor(post(urlPathEqualTo(CHAT_PATH))
			.willReturn(okJson(chatCompletion("{\\\"country\\\":\\\"France\\\",\\\"city\\\":\\\"Paris\\\"}"))));

		Capital capital = llmGateway.generateStructured(LlmPrompt.of("Capital of France?"), Capital.class);

		assertThat(capital).isEqualTo(new Capital("France", "Paris"));
	}

	@Test
	void rejectsModelAnswerThatIsNotJsonForStructuredResponse() {
		dial.stubFor(post(urlPathEqualTo(CHAT_PATH)).willReturn(okJson(chatCompletion("Paris, obviously."))));

		assertThatThrownBy(() -> llmGateway.generateStructured(LlmPrompt.of("Capital of France?"), Capital.class))
			.isInstanceOf(LlmResponseFormatException.class);
	}

	@Test
	void failsOnMalformedHttpResponseBody() {
		dial.stubFor(post(urlPathEqualTo(CHAT_PATH))
			.willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody("{not json")));

		assertThatThrownBy(() -> llmGateway.generateText(LlmPrompt.of("ping")))
			.isInstanceOf(LlmGatewayException.class)
			.isNotInstanceOf(LlmResponseFormatException.class);
	}

	@Test
	void failsOnChatCompletionWithoutChoices() {
		dial.stubFor(post(urlPathEqualTo(CHAT_PATH)).willReturn(okJson("""
				{"id":"x","object":"chat.completion","created":1,"model":"m","choices":[]}""")));

		assertThatThrownBy(() -> llmGateway.generateText(LlmPrompt.of("ping")))
			.isInstanceOf(LlmGatewayException.class);
	}

	@Test
	void failsOnAuthenticationError() {
		dial.stubFor(post(urlPathEqualTo(CHAT_PATH)).willReturn(aResponse().withStatus(401)
			.withHeader("Content-Type", "application/json")
			.withBody("{\"error\":{\"message\":\"Unauthorized\",\"code\":\"401\"}}")));

		assertThatThrownBy(() -> llmGateway.generateText(LlmPrompt.of("ping")))
			.isInstanceOf(LlmGatewayException.class)
			.hasMessageContaining("HTTP 401")
			.hasMessageContaining("check DIAL_API_KEY")
			.hasMessageNotContaining("test-key")
			.hasMessageNotContaining("Unauthorized\"")
			.hasNoCause();
	}

	@Test
	void failsWhenResponseExceedsTimeout() {
		dial.stubFor(post(urlPathEqualTo(CHAT_PATH)).willReturn(okJson(chatCompletion("late")).withFixedDelay(5000)));
		long start = System.nanoTime();

		assertThatThrownBy(() -> llmGateway.generateText(LlmPrompt.of("ping")))
			.isInstanceOf(LlmGatewayException.class)
			.hasMessageContaining("to deployment anthropic.claude-sonnet-5-5 at " + dial.baseUrl())
			.hasMessageContaining("failed after")
			.hasMessageContaining("did not answer in time");
		assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(4));
	}

	@Test
	void namesTheCauseChainWhenTheConnectionBreaks(CapturedOutput output) {
		dial.stubFor(post(urlPathEqualTo(CHAT_PATH)).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

		assertThatThrownBy(() -> llmGateway.generateText(LlmPrompt.of("confidential ping")))
			.isInstanceOf(LlmGatewayException.class)
			.hasMessageContaining("OpenAIIoException caused by SocketException: Connection reset")
			.hasMessageContaining("[hint: the connection was reset")
			.hasMessageNotContaining("confidential")
			.hasNoCause();
		assertThat(output).contains("DIAL chat call started: deployment anthropic.claude-sonnet-5-5 at " + dial.baseUrl())
			.contains("DIAL chat call to deployment anthropic.claude-sonnet-5-5 at " + dial.baseUrl() + " failed after")
			.doesNotContain("confidential");
	}

	@Test
	void sendsEmbeddingRequestToDeploymentPathAndReturnsVector() {
		dial.stubFor(post(urlPathEqualTo(EMBEDDINGS_PATH)).willReturn(okJson("""
				{"object":"list","model":"text-embedding-3-small-1",
				 "data":[{"object":"embedding","index":0,"embedding":[0.1,0.2,0.3]}],
				 "usage":{"prompt_tokens":2,"total_tokens":2}}""")));

		float[] vector = embeddingGateway.embed("hello world");

		assertThat(vector).containsExactly(0.1f, 0.2f, 0.3f);
		dial.verify(postRequestedFor(urlPathEqualTo(EMBEDDINGS_PATH))
			.withQueryParam("api-version", equalTo("2024-10-21"))
			.withHeader("Api-Key", equalTo("test-key"))
			.withHeader("Authorization", absent())
			.withRequestBody(matchingJsonPath("$.input[0]", equalTo("hello world"))));
	}

	@Test
	void failsOnMalformedEmbeddingResponse() {
		dial.stubFor(post(urlPathEqualTo(EMBEDDINGS_PATH))
			.willReturn(okJson("{\"object\":\"list\",\"model\":\"text-embedding-3-small-1\"}")));

		assertThatThrownBy(() -> embeddingGateway.embed("hello world")).isInstanceOf(LlmGatewayException.class);
	}

	private static String chatCompletion(String content) {
		return """
				{"id":"chatcmpl-1","object":"chat.completion","created":1700000000,
				 "model":"anthropic.claude-sonnet-5-5",
				 "choices":[{"index":0,"finish_reason":"stop","logprobs":null,
				   "message":{"role":"assistant","content":"%s","refusal":null}}],
				 "usage":{"prompt_tokens":5,"completion_tokens":1,"total_tokens":6}}"""
			.formatted(content);
	}

}
