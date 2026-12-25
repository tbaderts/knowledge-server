package io.kbserver;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * One malformed link in one document must not break reading any document (KS-0016). Asked through
 * the MCP client and REST.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "spring.main.web-application-type=reactive")
@ActiveProfiles({"test", "dev"})
class MalformedLinkTest {

	private static final ObjectMapper JSON = new ObjectMapper();

	@TempDir
	static Path repo;

	@LocalServerPort
	int port;

	private McpSyncClient client;

	@DynamicPropertySource
	static void repository(DynamicPropertyRegistry registry) throws IOException {
		Files.writeString(repo.resolve("typo.md"), "# Typo\n\nSee [discounts](100%.md) and [loans](loans.md).\n");
		Files.writeString(repo.resolve("loans.md"), "# Loans\n\nLent for two weeks. See [fees](fees.md).\n");
		Files.writeString(repo.resolve("fees.md"), "# Fees\n\nCharged for late [loans](loans.md).\n");
		registry.add("knowledge.repositories[0].name", () -> "docs");
		registry.add("knowledge.repositories[0].path", repo::toString);
	}

	@BeforeEach
	void connect() {
		client = McpClient.sync(HttpClientStreamableHttpTransport.builder("http://localhost:" + port).build()).build();
		client.initialize();
	}

	@AfterEach
	void disconnect() {
		client.close();
	}

	@Test
	void otherDocumentsAreReadWithTheirLinks() {
		assertThat(read("docs/loans.md"))
				.contains("Lent for two weeks")
				.contains("### Links\n- `docs/fees.md`\n")
				.contains("### Cited by\n- `docs/fees.md`\n- `docs/typo.md`\n");
	}

	@Test
	void theMalformedLinkIsListedAsBroken() {
		assertThat(read("docs/typo.md")).contains("### Links\n- `100%.md` (broken)\n- `docs/loans.md`\n");
	}

	@Test
	void restReturnsTheLinksOfEveryDocument() throws Exception {
		for (String document : List.of("typo", "loans", "fees")) {
			HttpResponse<String> response = links("docs/" + document + ".md");
			assertThat(response.statusCode()).as(document).isEqualTo(200);
			assertThat(JSON.readTree(response.body()).get("outgoing")).as(document).isNotEmpty();
		}
		JsonNode malformed = JSON.readTree(links("docs/typo.md").body()).get("outgoing").get(0);
		assertThat(malformed.get("target").asText()).isEqualTo("100%.md");
		assertThat(malformed.get("exists").asBoolean()).isFalse();
	}

	private String read(String path) {
		CallToolResult result = client.callTool(new CallToolRequest("readKnowledgeBase", Map.of("path", path)));
		String text = ((TextContent) result.content().getFirst()).text();
		assertThat(result.isError()).as(text).isNotEqualTo(Boolean.TRUE);
		return text;
	}

	private HttpResponse<String> links(String path) throws Exception {
		URI uri = URI.create("http://localhost:" + port + "/api/kb/documents/links?path=" + path);
		try (HttpClient http = HttpClient.newHttpClient()) {
			return http.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString());
		}
	}
}
