package io.kbserver;

import static org.assertj.core.api.Assertions.assertThat;

import io.kbserver.docs.RelationProperties;
import io.kbserver.kb.RelatedKnowledgeTool;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * {@code knowledge.relations.keys} is bound as a comma-separated property (the form an environment
 * variable has) and is in effect; blank and reserved entries do not stop the server.
 */
@SpringBootTest(properties = {
		"knowledge.repositories[0].name=fixture",
		"knowledge.repositories[0].path=src/test/resources/relation-keys",
		"knowledge.relations.keys=capability,actors, ,relations,Names"
})
@ActiveProfiles("test")
class RelationKeysContextTest {

	@Autowired
	RelationProperties properties;

	@Autowired
	RelatedKnowledgeTool related;

	@Test
	void configuredKeysAreInEffect() {
		assertThat(properties.keys()).containsExactly("capability", "actors");
		assertThat(related.getRelatedKnowledge("fixture/thing.md", null, null, null, null))
				.contains("#### capability\n- `fixture/group.md`", "#### actors\n- `fixture/group.md`");
		assertThat(related.getRelatedKnowledge("fixture/group.md", null, "incoming", null, null))
				.contains("#### capability\n- `fixture/thing.md`");
	}
}
