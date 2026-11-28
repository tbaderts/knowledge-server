package io.kbserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.kbserver.api.KnowledgeApiController;
import io.kbserver.api.KnowledgeApiController.RepositoryInfo;
import io.kbserver.index.KnowledgeIndexService;
import io.kbserver.kb.KnowledgeBaseTools;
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

	@Test
	void contextLoads() {
		// Context loads without exceptions — embeddings and the Ollama client are disabled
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
}
