package com.reqpilot.reqpilot_ai.integration.dial;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;

import javax.net.ssl.SSLHandshakeException;

import com.openai.errors.OpenAIIoException;
import org.junit.jupiter.api.Test;

class ProviderFailuresTest {

	@Test
	void namesTheWholeCauseChainWithNetworkMessagesAndAHint() {
		var failure = new OpenAIIoException("Request failed",
				new IOException("wrapper", new ConnectException("Connection refused")));

		assertThat(ProviderFailures.describe(failure)).isEqualTo("OpenAIIoException caused by IOException caused by "
				+ "ConnectException: Connection refused [hint: no connection to the DIAL host; check host and port "
				+ "in DIAL_BASE_URL, VPN, firewall or proxy]");
	}

	@Test
	void explainsDnsTimeoutAndTlsFailures() {
		assertThat(ProviderFailures.describe(new OpenAIIoException("x", new UnknownHostException("dial.example.com"))))
			.contains("UnknownHostException: dial.example.com", "cannot be resolved");
		assertThat(ProviderFailures
			.describe(new OpenAIIoException("x", new HttpConnectTimeoutException("HTTP connect timed out"))))
			.contains("HttpConnectTimeoutException: HTTP connect timed out", "did not answer in time");
		assertThat(ProviderFailures.describe(new OpenAIIoException("x",
				new SSLHandshakeException("PKIX path building failed"))))
			.contains("SSLHandshakeException: PKIX path building failed", "TLS handshake failed");
	}

	@Test
	void keepsMessagesOfOtherExceptionsOut() {
		var failure = new OpenAIIoException("body with the confidential prompt",
				new IllegalStateException("model output: confidential"));

		assertThat(ProviderFailures.describe(failure)).isEqualTo("OpenAIIoException caused by IllegalStateException")
			.doesNotContain("confidential");
	}

}
