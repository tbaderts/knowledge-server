package io.kbserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.ReadResourceRequest;
import io.modelcontextprotocol.spec.McpSchema.Resource;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.FileSystemUtils;

/**
 * A client gets the documents inside the repository and nothing else: no other files, and nothing a
 * symbolic link leads to outside (KS-0015, P-02). Asked through the MCP client and REST, against a
 * repository that is also a checkout with local settings.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "spring.main.web-application-type=reactive")
@ActiveProfiles({"test", "dev"})
class RepositoryConfinementTest {

	private static final ObjectMapper JSON = new ObjectMapper();
	/** In every file that must not be served. */
	private static final String SECRET = "zanzibar";

	private static final Path DIR = createRepository();
	private static boolean linksAvailable;

	@LocalServerPort
	int port;

	private McpSyncClient client;

	private static Path createRepository() {
		try {
			Path dir = Files.createTempDirectory("kb-confinement");
			Path repo = Files.createDirectories(dir.resolve("repo"));
			Path outside = Files.createDirectories(dir.resolve("outside"));
			Files.createDirectories(repo.resolve(".git"));
			Files.writeString(repo.resolve("page.md"), "# Page\n\nA document about lending books.\n");
			Files.writeString(repo.resolve(".env"), "TOKEN=" + SECRET + "\n");
			Files.writeString(repo.resolve(".git/config"), "url = https://" + SECRET + "@example.org\n");
			Files.writeString(repo.resolve("data.json"), "{\"key\": \"" + SECRET + "\"}\n");
			Files.writeString(outside.resolve("secret.md"), "# Secret\n\nThe word is " + SECRET + ".\n");
			return dir;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	@DynamicPropertySource
	static void repository(DynamicPropertyRegistry registry) {
		Path repo = DIR.resolve("repo");
		try {
			Files.createSymbolicLink(repo.resolve("linked.md"), DIR.resolve("outside/secret.md"));
			Files.createSymbolicLink(repo.resolve("linked"), DIR.resolve("outside"));
			Files.createSymbolicLink(repo.resolve("notes.md"), repo.resolve(".env"));
			linksAvailable = true;
		} catch (IOException | UnsupportedOperationException e) {
			linksAvailable = false; // Windows without the right to create links: their tests are skipped
		}
		registry.add("knowledge.repositories[0].name", () -> "docs");
		registry.add("knowledge.repositories[0].path", repo::toString);
	}

	@AfterAll
	static void deleteRepository() throws IOException {
		FileSystemUtils.deleteRecursively(DIR);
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
	void toolsReadDocumentsOnly() {
		assertThat(tool("readKnowledgeBase", Map.of("path", "docs/page.md"))).contains("lending books");
		for (String path : List.of(".env", ".git/config", "data.json")) {
			assertNotFoundByTool("docs/" + path);
			assertNotFoundByTool(path);
		}
		if (linksAvailable) {
			assertNotFoundByTool("docs/notes.md");
		}
	}

	@Test
	void restAnswersARefusedFileLikeAMissingOne() throws Exception {
		for (String endpoint : List.of("read", "sections")) {
			assertThat(get(endpoint, "docs/page.md").statusCode()).isEqualTo(200);
			HttpResponse<String> missing = get(endpoint, "docs/no-such-file");
			for (String path : List.of("docs/.env", "docs/.git/config", "docs/data.json", ".env", ".git/config", "data.json")) {
				HttpResponse<String> refused = get(endpoint, path);
				assertThat(refused.statusCode()).as("%s %s", endpoint, path).isGreaterThanOrEqualTo(400)
						.isEqualTo(missing.statusCode());
				assertThat(refused.body()).doesNotContain(SECRET);
				assertThat(comparable(refused, path)).as("%s %s", endpoint, path).isEqualTo(comparable(missing, "docs/no-such-file"));
			}
		}
	}

	@Test
	void aLinkLeadingOutsideIsNotADocument() throws Exception {
		Assumptions.assumeTrue(linksAvailable, "symbolic links are not available");
		assertThat(get("", null).body()).contains("docs/page.md").doesNotContain("linked.md", "notes.md");
		assertThat(tool("getKnowledgeBaseOverview", Map.of())).contains("docs/page.md").doesNotContain("linked.md");
		assertThat(tool("searchKnowledgeBase", Map.of("query", SECRET))).contains("No matches");
		assertThat(client.listResources().resources()).extracting(Resource::uri)
				.containsExactly("kb://docs/page.md");
		assertNotFoundByTool("docs/linked.md");
	}

	@Test
	void aFolderLinkLeadingOutsideIsNotFollowed() throws Exception {
		Assumptions.assumeTrue(linksAvailable, "symbolic links are not available");
		assertNotFoundByTool("docs/linked/secret.md");
		HttpResponse<String> response = get("read", "docs/linked/secret.md");
		assertThat(response.statusCode()).isGreaterThanOrEqualTo(400);
		assertThat(response.body()).doesNotContain(SECRET);
	}

	/** The resource list is made at startup, so the check has to happen on each read. */
	@Test
	void aListedResourceReplacedByALinkLeadingOutsideIsRefused() throws Exception {
		Assumptions.assumeTrue(linksAvailable, "symbolic links are not available");
		ReadResourceRequest request = new ReadResourceRequest("kb://docs/page.md");
		assertThat(client.readResource(request).toString()).contains("lending books");
		Path page = DIR.resolve("repo/page.md");
		String content = Files.readString(page);
		Files.delete(page);
		Files.createSymbolicLink(page, DIR.resolve("outside/secret.md"));
		try {
			assertThatThrownBy(() -> client.readResource(request)).message().contains("not found").doesNotContain(SECRET);
			assertNotFoundByTool("docs/page.md");
		} finally {
			Files.delete(page);
			Files.writeString(page, content);
		}
	}

	private void assertNotFoundByTool(String path) {
		assertThat(tool("readKnowledgeBase", Map.of("path", path))).as(path)
				.startsWith("Error: Document not found").doesNotContain(SECRET);
	}

	private String tool(String name, Map<String, Object> arguments) {
		return ((TextContent) client.callTool(new CallToolRequest(name, arguments)).content().getFirst()).text();
	}

	/** {@code GET /api/kb/documents[/endpoint][?path=]}. */
	private HttpResponse<String> get(String endpoint, String path) throws Exception {
		String uri = "http://localhost:" + port + "/api/kb/documents" + (endpoint.isEmpty() ? "" : "/" + endpoint)
				+ (path == null ? "" : "?path=" + URLEncoder.encode(path, StandardCharsets.UTF_8));
		try (HttpClient http = HttpClient.newHttpClient()) {
			return http.send(HttpRequest.newBuilder(URI.create(uri)).build(), HttpResponse.BodyHandlers.ofString());
		}
	}

	/**
	 * An error body without what differs between any two requests: the fields of the request itself, and
	 * the path as the client sent it, which the detail repeats at its end.
	 */
	private static ObjectNode comparable(HttpResponse<String> response, String requested) throws IOException {
		ObjectNode body = (ObjectNode) JSON.readTree(response.body());
		String detail = body.path("detail").asText();
		assertThat(detail).endsWith(": " + requested);
		body.put("detail", detail.substring(0, detail.length() - requested.length()));
		return body.remove(List.of("timestamp", "path", "requestId"));
	}
}
