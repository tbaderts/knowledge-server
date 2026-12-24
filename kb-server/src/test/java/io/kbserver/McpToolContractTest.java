package io.kbserver;

import static org.assertj.core.api.Assertions.assertThat;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/**
 * The tool contract as an MCP client sees it: which parameters it must send, and that a call without
 * the optional ones works (KS-0014). It goes through the MCP SDK's client and {@code /mcp}, because
 * the SDK checks the arguments against the schema before a tool method is reached.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
		"spring.main.web-application-type=reactive",
		"knowledge.repositories[0].name=sample",
		"knowledge.repositories[0].path=../examples/sample-knowledge"
})
@ActiveProfiles({"test", "dev"})
class McpToolContractTest {

	private static final String SEARCH = "searchKnowledgeBase";
	private static final String READ = "readKnowledgeBase";
	private static final String LATE_FEES = "sample/concepts/late-fees.md";

	@LocalServerPort
	int port;

	private McpSyncClient client;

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
	void onlyTheQueryAndThePathAreRequired() {
		assertThat(required(SEARCH)).isEqualTo(List.of("query"));
		assertThat(required(READ)).isEqualTo(List.of("path"));
	}

	/** A new tool or a new required parameter has to be entered here on purpose. */
	@Test
	void requiredParametersOfTheOtherTools() {
		assertThat(schemas().keySet()).containsExactlyInAnyOrder(
				SEARCH, READ, "getRelatedKnowledge", "getKnowledgeBaseOverview", "ping");
		assertThat(required("getRelatedKnowledge")).isEqualTo(List.of("entity"));
		assertThat(required("getKnowledgeBaseOverview")).isEqualTo(List.of());
		assertThat(required("ping")).isEqualTo(List.of());
	}

	@Test
	void searchWithOnlyAQueryUsesTheDefaults() {
		String answer = answer(SEARCH, Map.of("query", "late fee"));
		assertThat(answer).contains("### 5. ", "`" + LATE_FEES + "#").doesNotContain("### 6. ");
		assertThat(answer).isEqualTo(answer(SEARCH, Map.of("query", "late fee", "topK", 5)));
	}

	@Test
	void readWithOnlyAPathReturnsTheDocument() {
		assertThat(answer(READ, Map.of("path", LATE_FEES)))
				.startsWith("## `" + LATE_FEES + "`\n")
				.contains("When a loan is declared LOST the accrued fine is replaced by the replacement charge.",
						"**Section outline**", "- `#calculation`")
				.doesNotContain("_Document continues");
	}

	@Test
	void readWithPathAndAnchorReturnsTheSection() {
		assertThat(answer(READ, Map.of("path", LATE_FEES, "anchor", "calculation")))
				.startsWith("## `" + LATE_FEES + "#calculation`\nLines ")
				.contains("## Calculation")
				.doesNotContain("**Section outline**");
	}

	@Test
	void placeholdersGiveTheSameAnswerAsLeavingThemOut() {
		assertThat(answer(SEARCH, Map.of("query", "late fee")))
				.isEqualTo(answer(SEARCH, Map.of("query", "late fee", "topK", 0,
						"category", "", "status", "", "type", "", "tag", "")));
		assertThat(answer(READ, Map.of("path", LATE_FEES)))
				.isEqualTo(answer(READ, Map.of("path", LATE_FEES, "anchor", "", "offset", 0, "limit", 200_000)));
	}

	@Test
	void parametersKeepTheirNamesAndTypesAndAreDescribed() {
		assertThat(types(SEARCH)).isEqualTo(Map.of("query", "string", "topK", "integer", "category", "string",
				"status", "string", "type", "string", "tag", "string", "repository", "string",
				"relatedTo", "string", "relatedDepth", "integer"));
		assertThat(types(READ)).isEqualTo(Map.of("path", "string", "anchor", "string",
				"offset", "integer", "limit", "integer"));
		for (String name : List.of("topK", "category", "status", "type", "tag")) {
			assertThat(description(SEARCH, name)).as(name).isNotBlank();
		}
		for (String name : List.of("anchor", "offset", "limit")) {
			assertThat(description(READ, name)).as(name).isNotBlank();
		}
	}

	@Test
	void missingRequiredParameterIsAReadableErrorAndTheServerGoesOn() {
		CallToolResult search = call(SEARCH, Map.of("topK", 5, "category", "", "status", "", "type", "", "tag", ""));
		assertThat(search.isError()).isTrue();
		assertThat(text(search)).contains("'query'");
		CallToolResult read = call(READ, Map.of("anchor", "", "offset", 0, "limit", 10));
		assertThat(read.isError()).isTrue();
		assertThat(text(read)).contains("'path'");
		assertThat(answer("ping", Map.of())).contains("pong");
	}

	private Map<String, Map<String, Object>> schemas() {
		return client.listTools().tools().stream().collect(Collectors.toMap(t -> t.name(), t -> t.inputSchema()));
	}

	private Object required(String tool) {
		return schemas().get(tool).get("required");
	}

	@SuppressWarnings("unchecked")
	private Map<String, Map<String, Object>> parameters(String tool) {
		return (Map<String, Map<String, Object>>) schemas().get(tool).get("properties");
	}

	private Map<String, Object> types(String tool) {
		Map<String, Object> types = new LinkedHashMap<>();
		parameters(tool).forEach((name, schema) -> types.put(name, schema.get("type")));
		return types;
	}

	private String description(String tool, String parameter) {
		return (String) parameters(tool).get(parameter).get("description");
	}

	private CallToolResult call(String tool, Map<String, Object> arguments) {
		return client.callTool(new CallToolRequest(tool, arguments));
	}

	/** The text of a call that must succeed. */
	private String answer(String tool, Map<String, Object> arguments) {
		CallToolResult result = call(tool, arguments);
		assertThat(result.isError()).as("%s%s: %s", tool, arguments, text(result)).isNotEqualTo(true);
		return text(result);
	}

	private static String text(CallToolResult result) {
		return ((TextContent) result.content().getFirst()).text();
	}
}
