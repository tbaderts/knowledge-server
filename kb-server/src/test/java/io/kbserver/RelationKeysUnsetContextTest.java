package io.kbserver;

import static org.assertj.core.api.Assertions.assertThat;

import io.kbserver.docs.RelationProperties;
import io.kbserver.kb.RelatedKnowledgeTool;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * {@code knowledge.relations.keys} set to nothing, which is what Docker Compose passes when the
 * variable is not set in {@code .env}: the server starts and reads no extra keys.
 */
@SpringBootTest(properties = {
		"knowledge.repositories[0].name=fixture",
		"knowledge.repositories[0].path=src/test/resources/relation-keys",
		"knowledge.relations.keys="
})
@ActiveProfiles("test")
class RelationKeysUnsetContextTest {

	@Autowired
	RelationProperties properties;

	@Autowired
	RelatedKnowledgeTool related;

	@Test
	void anEmptyValueMeansNoKeys() {
		assertThat(properties.keys()).isEmpty();
		assertThat(related.getRelatedKnowledge("fixture/thing.md", null, null, null, null))
				.doesNotContain("#### capability", "#### actors", "fixture/group.md");
	}
}
