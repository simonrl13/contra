package com.contra.api.common;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import com.contra.api.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The error response contract, checked over real HTTP: the exact JSON fields each kind of error has.
 *
 * Why this exists: the Spring Boot 4.1.3 → 4.2.0 bump (Spring Framework 7.0.11 → 7.1.0) silently stopped
 * filling in "instance", and no test noticed. These tests compare the full set of field names, so a
 * dependency bump that adds, drops or renames a field fails the build.
 *
 * "type" is deliberately absent: it defaults to "about:blank" (RFC 9457, section 3.1.1), and Spring
 * leaves the default out of the JSON.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class ProblemDetailContractTest {

	private static final String UNKNOWN_ID = "00000000-0000-0000-0000-000000000000";

	private final HttpClient http = HttpClient.newHttpClient();
	private final JsonMapper json = JsonMapper.builder().build(); // independent of the app's own mapper

	@Value("${local.server.port}")
	int port;

	@Test
	void validationError400ListsTheInvalidFields() throws Exception {
		Map<String, Object> body = expectProblem(post("/accounts", "{\"ownerName\":\"\",\"currency\":\"EUR\",\"initialDeposit\":-1}", null), 400);

		assertThat(body).containsOnlyKeys("title", "status", "detail", "instance", "errors");
		assertThat(body).containsEntry("title", "Bad Request").containsEntry("detail", "Request validation failed")
				.containsEntry("instance", "/accounts");
		assertThat(body.get("errors")).isEqualTo(Map.of(
				"initialDeposit", "must be greater than or equal to 0",
				"ownerName", "must not be blank"));
	}

	@Test
	void malformedJson400HasTheBaseFieldsOnly() throws Exception {
		Map<String, Object> body = expectProblem(post("/accounts", "{not json", null), 400);

		assertThat(body).containsOnlyKeys("title", "status", "detail", "instance");
		assertThat(body).containsEntry("detail", "Malformed JSON request").containsEntry("instance", "/accounts");
	}

	@Test
	void missingIdempotencyKey400HasTheBaseFieldsOnly() throws Exception {
		String transfer = "{\"fromAccountId\":\"" + UNKNOWN_ID + "\",\"toAccountId\":\"" + UNKNOWN_ID
				+ "\",\"amount\":1,\"currency\":\"EUR\"}";
		Map<String, Object> body = expectProblem(post("/transfers", transfer, null), 400);

		assertThat(body).containsOnlyKeys("title", "status", "detail", "instance");
		assertThat(body).containsEntry("instance", "/transfers");
	}

	@Test
	void unknownAccount404() throws Exception {
		Map<String, Object> body = expectProblem(get("/accounts/" + UNKNOWN_ID), 404);

		assertThat(body).containsOnlyKeys("title", "status", "detail", "instance");
		assertThat(body).containsEntry("title", "Not Found")
				.containsEntry("detail", "Account " + UNKNOWN_ID + " not found")
				.containsEntry("instance", "/accounts/" + UNKNOWN_ID);
	}

	@Test
	void unknownRoute404() throws Exception {
		Map<String, Object> body = expectProblem(get("/does-not-exist"), 404);

		assertThat(body).containsOnlyKeys("title", "status", "detail", "instance");
		assertThat(body).containsEntry("instance", "/does-not-exist");
	}

	@Test
	void businessRule422HasAMachineReadableReason() throws Exception {
		String sameAccount = "{\"fromAccountId\":\"" + UNKNOWN_ID + "\",\"toAccountId\":\"" + UNKNOWN_ID
				+ "\",\"amount\":5,\"currency\":\"EUR\"}";
		Map<String, Object> body = expectProblem(post("/transfers", sameAccount, "contract-test-422"), 422);

		assertThat(body).containsOnlyKeys("title", "status", "detail", "instance", "reason");
		assertThat(body).containsEntry("title", "Unprocessable Content").containsEntry("reason", "SAME_ACCOUNT")
				.containsEntry("instance", "/transfers");
	}

	/** Checks the status and media type, then returns the JSON body as a map of field → value. */
	private Map<String, Object> expectProblem(HttpRequest request, int expectedStatus) throws Exception {
		HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

		assertThat(response.statusCode()).isEqualTo(expectedStatus);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				contentType -> assertThat(contentType).startsWith("application/problem+json"));
		Map<String, Object> body = json.readValue(response.body(), new TypeReference<Map<String, Object>>() { });
		assertThat(body).containsEntry("status", expectedStatus);
		return body;
	}

	private HttpRequest get(String path) {
		return HttpRequest.newBuilder(uri(path)).GET().build();
	}

	private HttpRequest post(String path, String jsonBody, String idempotencyKey) {
		HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path))
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(jsonBody));
		if (idempotencyKey != null) {
			builder.header("Idempotency-Key", idempotencyKey);
		}
		return builder.build();
	}

	private URI uri(String path) {
		return URI.create("http://localhost:" + port + path);
	}
}
