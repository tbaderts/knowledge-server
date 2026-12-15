package io.kbserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.kbserver.api.KnowledgeApiController;
import io.kbserver.api.KnowledgeApiController.RepositoryInfo;
import io.kbserver.chat.ChatApiController;
import io.kbserver.chat.ChatStatus;
import io.kbserver.index.KnowledgeIndexService;
import io.kbserver.kb.KnowledgeBaseTools;
import io.kbserver.kb.RelatedKnowledgeTool;
import java.util.Arrays;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * The Spring context loads without external services (Ollama), here with one repository whose
 * directory does not exist next to the bundled sample repository.
 */
@SpringBootTest(properties = {
		"spring.main.web-application-type=reactive",
		"knowledge.repositories[0].name=sample",
		"knowledge.repositories[0].path=../examples/sample-knowledge",
		"knowledge.repositories[1].name=ghost",
		"knowledge.repositories[1].path=build/no-such-knowledge-repository"
})
@ActiveProfiles({"test", "dev"})
class KbServerApplicationTests {

	@Autowired
	KnowledgeApiController api;

	@Autowired
	KnowledgeBaseTools tools;

	@Autowired
	KnowledgeIndexService index;

	@Autowired
	RelatedKnowledgeTool related;

	@Autowired
	ToolCallbackProvider toolCallbacks;

	@Autowired
	ChatApiController chat;

	@Test
	void contextLoads() {
		// Context loads without exceptions — embeddings and the Ollama client are disabled
	}

	@Test
	void chatIsWiredAndOffByDefault() {
		ChatStatus status = chat.status();
		assertThat(status.available()).isFalse();
		assertThat(status.reason()).contains("knowledge.chat.enabled");
	}

	@Test
	void startsWithMissingRepository() {
		assertThat(api.repositories().getBody())
				.extracting(RepositoryInfo::name, RepositoryInfo::available)
				.containsExactly(tuple("sample", true), tuple("ghost", false));
		index.rebuild();
		assertThat(tools.searchKnowledgeBase("late fee grace period", 5, null, null, null, null))
				.contains("[sample] `sample/concepts/late-fees.md");
		assertThat(tools.getKnowledgeBaseOverview())
				.contains("## Repository ghost — unavailable (path not found)");
	}

	@Test
	void relationToolIsRegisteredAndAnswers() {
		assertThat(Arrays.stream(toolCallbacks.getToolCallbacks()).map(ToolCallback::getToolDefinition))
				.extracting(d -> d.name())
				.contains("getRelatedKnowledge", "getKnowledgeBaseOverview", "searchKnowledgeBase", "readKnowledgeBase");
		assertThat(Arrays.stream(toolCallbacks.getToolCallbacks()).map(ToolCallback::getToolDefinition)
				.filter(d -> d.name().equals("getKnowledgeBaseOverview")).findFirst().orElseThrow().inputSchema())
				.contains("\"type\"", "\"repository\"", "\"category\"", "\"detailed\"");

		// the sample repository: by name, by id, and what points at a concept
		assertThat(related.getRelatedKnowledge("Fines", null, null, null, null))
				.contains("## Related knowledge: `sample/concepts/late-fees.md`",
						"#### dependsOn\n- `sample/concepts/loan-lifecycle.md`",
						"#### constrainedBy\n- `sample/guides/renewals.md`");
		assertThat(related.getRelatedKnowledge("loan-lifecycle", null, "incoming", "Decision", null))
				.contains("#### decides\n- `sample/decisions/ADR-001-event-log-for-loans.md`")
				.doesNotContain("renewals.md", "late-fees.md");
		assertThat(related.getRelatedKnowledge("sample/concepts/catalogue.md", null, "incoming", null, null))
				.contains("`sample/decisions/ADR-002-catalogue-search-engine.md`",
						"`sample/concepts/reservations.md`", "`sample/concepts/loan-lifecycle.md`")
				.doesNotContain("unresolved");
		assertThat(Arrays.stream(toolCallbacks.getToolCallbacks()).map(ToolCallback::getToolDefinition)
				.filter(d -> d.name().equals("searchKnowledgeBase")).findFirst().orElseThrow().inputSchema())
				.contains("\"relatedTo\"", "\"relatedDepth\"", "\"repository\"");
		// the new parameters are optional: an existing call without them stays valid
		String searchSchema = Arrays.stream(toolCallbacks.getToolCallbacks()).map(ToolCallback::getToolDefinition)
				.filter(d -> d.name().equals("searchKnowledgeBase")).findFirst().orElseThrow().inputSchema();
		java.util.regex.Matcher required = java.util.regex.Pattern
				.compile("\"required\"\\s*:\\s*\\[([^\\]]*)\\]").matcher(searchSchema);
		assertThat(required.find()).as("the schema lists required parameters: %s", searchSchema).isTrue();
		assertThat(required.group(1)).contains("query").doesNotContain("relatedTo", "relatedDepth");
		// search around late fees: the concept itself, what it depends on and the guide it constrains
		String scoped = tools.searchKnowledgeBase("loan", 20, null, null, null, null, null, "Fines", null);
		assertThat(scoped)
				.contains("Scope: `sample/concepts/late-fees.md` and its related documents (depth 1): 3 documents in scope")
				.contains("`sample/concepts/loan-lifecycle.md").contains("`sample/guides/renewals.md")
				.doesNotContain("`sample/concepts/reservations.md", "`sample/concepts/catalogue.md", "`sample/decisions/");
		assertThat(tools.getKnowledgeBaseOverview(null, null, null, "Guide"))
				.contains("`sample/guides/renewals.md`").doesNotContain("late-fees.md");
	}
}
