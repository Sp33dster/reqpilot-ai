package com.reqpilot.reqpilot_ai.integration.dial;

import java.io.EOFException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.TimeoutException;

import javax.net.ssl.SSLException;

import com.openai.errors.OpenAIInvalidDataException;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIServiceException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException.Reason;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.TokenStreamLocation;

/**
 * Builds safe descriptions of provider and parsing failures.
 *
 * <p>Raw exceptions are deliberately not chained as causes: OpenAI SDK exceptions carry the HTTP
 * response body and Jackson exceptions may quote the model's answer, and any later
 * {@code log.error(..., ex)} would print them. Kept are: the exception types of the whole cause
 * chain, the HTTP status, the messages of JDK network exceptions (host names, "Connection refused",
 * "timed out"; they never contain request or response content), the parse position and a hint.
 */
final class ProviderFailures {

	private static final int MAX_MESSAGE_LENGTH = 200;

	private ProviderFailures() {
	}

	/**
	 * E.g. {@code "UnauthorizedException, HTTP 401"} or
	 * {@code "OpenAIIoException caused by ConnectException: Connection refused [hint: ...]"}.
	 */
	static String describe(Throwable failure) {
		StringBuilder description = new StringBuilder(failure.getClass().getSimpleName());
		Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		@Nullable String hint = null;
		for (Throwable current = failure; current != null && seen.add(current); current = current.getCause()) {
			if (current != failure) {
				description.append(" caused by ").append(current.getClass().getSimpleName());
				String message = networkMessage(current);
				if (message != null) {
					description.append(": ").append(message);
				}
			}
			if (current instanceof OpenAIServiceException serviceException) {
				description.append(", HTTP ").append(serviceException.statusCode());
				hint = httpHint(serviceException.statusCode());
				break;
			}
			if (hint == null) {
				hint = networkHint(current);
			}
		}
		if (hint != null) {
			description.append(" [hint: ").append(hint).append(']');
		}
		return description.toString();
	}

	/**
	 * Classifies a provider failure: the first HTTP status or known network, timeout or parsing
	 * exception in the cause chain decides.
	 */
	static Reason reasonOf(Throwable failure) {
		Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Throwable current = failure; current != null && seen.add(current); current = current.getCause()) {
			Reason reason = switch (current) {
				case OpenAIServiceException serviceException -> reasonOf(serviceException.statusCode());
				case HttpTimeoutException ignored -> Reason.TIMEOUT;
				case TimeoutException ignored -> Reason.TIMEOUT;
				// SocketTimeoutException and OkHttp's call timeout ("timeout") are InterruptedIOExceptions
				case InterruptedIOException ignored -> Reason.TIMEOUT;
				case OpenAIInvalidDataException ignored -> Reason.INVALID_RESPONSE;
				case JacksonException ignored -> Reason.INVALID_RESPONSE;
				case UnknownHostException ignored -> Reason.UNAVAILABLE;
				case SocketException ignored -> Reason.UNAVAILABLE;
				case EOFException ignored -> Reason.UNAVAILABLE;
				case SSLException ignored -> Reason.UNAVAILABLE;
				default -> null;
			};
			if (reason != null) {
				return reason;
			}
		}
		// An I/O failure without a recognised cause: the provider could not be reached.
		return failure instanceof OpenAIIoException ? Reason.UNAVAILABLE : Reason.UNKNOWN;
	}

	static Reason reasonOf(int httpStatus) {
		return switch (httpStatus) {
			case 401 -> Reason.AUTHENTICATION;
			case 403 -> Reason.AUTHORIZATION;
			case 408 -> Reason.TIMEOUT;
			case 429 -> Reason.RATE_LIMITED;
			default -> httpStatus >= 500 ? Reason.UNAVAILABLE : Reason.REQUEST_REJECTED;
		};
	}

	/** E.g. {@code "StreamReadException at line 1, column 5"}. */
	static String describeParseFailure(RuntimeException failure) {
		String type = failure.getClass().getSimpleName();
		if (failure instanceof JacksonException jacksonException) {
			TokenStreamLocation location = jacksonException.getLocation();
			if (location != null && location.getLineNr() > 0) {
				return type + " at line " + location.getLineNr() + ", column " + location.getColumnNr();
			}
		}
		return type;
	}

	/** The message of a JDK network or TLS exception, single line and shortened; null otherwise. */
	private static @Nullable String networkMessage(Throwable failure) {
		String type = failure.getClass().getName();
		boolean network = type.startsWith("java.net.") || type.startsWith("javax.net.ssl.")
				|| failure instanceof InterruptedIOException || failure instanceof EOFException
				|| failure instanceof TimeoutException;
		String message = failure.getMessage();
		if (!network || message == null || message.isBlank()) {
			return null;
		}
		String singleLine = message.replaceAll("\\s+", " ").strip();
		return singleLine.length() <= MAX_MESSAGE_LENGTH ? singleLine
				: singleLine.substring(0, MAX_MESSAGE_LENGTH) + "...";
	}

	private static @Nullable String networkHint(Throwable failure) {
		return switch (failure) {
			case UnknownHostException ignored ->
				"the DIAL host name cannot be resolved; check DIAL_BASE_URL, VPN and DNS";
			case ConnectException ignored ->
				"no connection to the DIAL host; check host and port in DIAL_BASE_URL, VPN, firewall or proxy";
			case NoRouteToHostException ignored -> "the DIAL host is not reachable from this machine; check VPN";
			case HttpTimeoutException ignored ->
				"DIAL did not answer in time (spring.ai.openai.chat.timeout); check VPN or proxy, or the model is slow";
			case InterruptedIOException ignored ->
				"DIAL did not answer in time (spring.ai.openai.chat.timeout); check VPN or proxy, or the model is slow";
			case SSLException ignored ->
				"TLS handshake failed; the JVM may not trust the certificate (e.g. corporate proxy) or the URL uses the wrong scheme";
			case EOFException ignored -> "the connection was closed before a response; check proxy or VPN";
			case SocketException ignored ->
				"the connection was reset or closed by DIAL, a proxy or the VPN; check the URL scheme (http/https) and proxy";
			default -> null;
		};
	}

	private static @Nullable String httpHint(int status) {
		return switch (status) {
			case 401 -> "DIAL rejected the API key; check DIAL_API_KEY";
			case 403 -> "the DIAL key has no access to this deployment; check DIAL_API_KEY and the model id";
			case 404 -> "unknown deployment or path; check DIAL_CHAT_MODEL and that DIAL_BASE_URL has no /openai suffix";
			case 429 -> "rate limit or quota of the DIAL key exceeded";
			default -> status >= 500 ? "DIAL or the model provider failed; retry later" : null;
		};
	}

}
