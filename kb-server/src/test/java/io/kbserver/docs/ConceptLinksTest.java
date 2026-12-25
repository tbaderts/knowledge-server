package io.kbserver.docs;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import io.kbserver.docs.ConceptLinks.Link;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

class ConceptLinksTest {

    @TempDir
    Path kb;

    private ConceptLinks links;
    private String base;

    @BeforeEach
    void setUp() throws IOException {
        Files.createDirectories(kb.resolve("capabilities"));
        Files.createDirectories(kb.resolve("requirements"));
        Files.writeString(kb.resolve("capabilities/capture.md"), """
                ---
                type: Capability
                description: "links in front matter are ignored: [x](nowhere.md)"
                ---
                # Capture

                Requirements: [FR-001](../requirements/FR-001.md), [root link](/requirements/FR-002.md#anchor),
                [folder](../requirements/), [gone](missing.md), [web](https://example.com/x.md), [top](#capture).

                `[inline code](ignored.md)`

                ```markdown
                [fenced](ignored-too.md)
                ```
                """);
        Files.writeString(kb.resolve("requirements/FR-001.md"), "# FR-001\n\nPart of [Capture](../capabilities/capture.md).\n");
        Files.writeString(kb.resolve("requirements/FR-002.md"), "# FR-002\n\nSee [capture](/capabilities/capture.md).\n");
        Files.writeString(kb.resolve("requirements/index.md"), "# Requirements\n\n- [FR-001](FR-001.md)\n");
        DocumentRepository repository = new DocumentRepository(io.kbserver.docs.RepositoryProperties.of(kb.toString()), new MarkdownParser());
        links = new ConceptLinks(repository);
        base = kb.getFileName().toString();
    }

    @Test
    void resolvesRelativeRootAndIgnoresCodeAndExternal() {
        assertThat(links.outgoing(base + "/capabilities/capture.md"))
                .extracting(Link::target, Link::exists)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(base + "/requirements/FR-001.md", true),
                        org.assertj.core.groups.Tuple.tuple(base + "/requirements/FR-002.md", true),
                        org.assertj.core.groups.Tuple.tuple(base + "/requirements/index.md", true),
                        org.assertj.core.groups.Tuple.tuple(base + "/capabilities/missing.md", false));
    }

    @Test
    void backlinksAreTheInverseOfOutgoingLinks() {
        assertThat(links.backlinks(base + "/capabilities/capture.md"))
                .containsExactly(base + "/requirements/FR-001.md", base + "/requirements/FR-002.md");
        // navigation files (index.md, log.md) are not citations
        assertThat(links.backlinks(base + "/requirements/FR-001.md"))
                .containsExactly(base + "/capabilities/capture.md");
    }

    @Test
    void existingNonMarkdownTargetsAndLinksLeavingTheBundle() throws IOException {
        Files.writeString(kb.resolve("requirements/notes.markdown"), "# Notes\n");
        Files.writeString(kb.resolve("requirements/diagram.png"), "png");
        Files.writeString(kb.resolve("requirements/FR-009.md"),
                "# FR-009\n\n[notes](notes.markdown) [diagram](diagram.png) [outside](../../outside.md) [folder](../capabilities)\n");
        links.invalidate();

        assertThat(links.outgoing(base + "/requirements/FR-009.md"))
                .extracting(Link::target, Link::exists)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(base + "/requirements/notes.markdown", true),
                        org.assertj.core.groups.Tuple.tuple(base + "/requirements/diagram.png", true),
                        // <base>/requirements/../../outside.md is next to the bundle, not in it
                        org.assertj.core.groups.Tuple.tuple("outside.md", false),
                        org.assertj.core.groups.Tuple.tuple(base + "/capabilities/index.md", false));
    }

    @Test
    void existenceOfOtherFilesAndOfLinksLeadingOutside(@TempDir Path outside) throws IOException {
        Files.writeString(outside.resolve("secret.md"), "# Secret\n");
        DocumentRepositoryTest.symlink(kb.resolve("requirements/linked.md"), outside.resolve("secret.md"));
        Files.writeString(kb.resolve("requirements/data.json"), "{}");
        Files.writeString(kb.resolve("requirements/FR-010.md"),
                "# FR-010\n\n[data](data.json) [gone](gone.json) [linked](linked.md)\n");
        links.invalidate();

        assertThat(links.outgoing(base + "/requirements/FR-010.md"))
                .extracting(Link::target, Link::exists)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(base + "/requirements/data.json", true),
                        org.assertj.core.groups.Tuple.tuple(base + "/requirements/gone.json/index.md", false),
                        org.assertj.core.groups.Tuple.tuple(base + "/requirements/linked.md", false));
    }

    @Test
    void malformedTargetsAreBrokenAsWritten() throws IOException {
        Files.writeString(kb.resolve("requirements/FR-011.md"), """
                # FR-011

                [a](a%2) [b](a%zz.md) [c](a%00.md) [d](a%ff.md) [e](100%.md#part) [f](FR-001.md)
                """);
        links.invalidate();

        assertThat(links.outgoing(base + "/requirements/FR-011.md")).containsExactly(
                new Link("a%2", false),
                new Link("a%zz.md", false),
                new Link("a%00.md", false),
                new Link("a%ff.md", false),
                new Link("100%.md#part", false),
                new Link(base + "/requirements/FR-001.md", true));
    }

    @Test
    void aMalformedTargetIsNotMistakenForAPathWithTheSameText() throws IOException {
        // a file whose name contains a bad escape; written with the prefix, the raw text equals its path
        String real = base + "/100%.md";
        Files.writeString(kb.resolve("100%.md"), "[self](" + real + ")\n");
        Files.writeString(kb.resolve("both.md"), "[malformed](" + real + ") [valid](100%25.md)\n");
        Files.writeString(kb.resolve("malformed.md"), "[malformed](" + real + ")\n");
        links.invalidate();

        assertThat(links.outgoing(base + "/both.md")).containsExactly(new Link(real, false), new Link(real, true));
        assertThat(links.outgoing(real)).containsExactly(new Link(real, false));
        assertThat(links.backlinks(real)).containsExactly(base + "/both.md");
    }

    @Test
    void aPlusSignIsAPlusSign() throws IOException {
        Files.writeString(kb.resolve("requirements/a+b.md"), "# Plus\n");
        Files.writeString(kb.resolve("requirements/a b.md"), "# Space\n");
        // one document per spelling: equal targets of one document are listed once
        Files.writeString(kb.resolve("requirements/plus.md"), "[x](a+b.md)\n");
        Files.writeString(kb.resolve("requirements/escaped-plus.md"), "[x](a%2Bb.md)\n");
        Files.writeString(kb.resolve("requirements/escaped-space.md"), "[x](a%20b.md)\n");
        links.invalidate();

        assertThat(links.outgoing(base + "/requirements/plus.md"))
                .containsExactly(new Link(base + "/requirements/a+b.md", true));
        assertThat(links.outgoing(base + "/requirements/escaped-plus.md"))
                .containsExactly(new Link(base + "/requirements/a+b.md", true));
        assertThat(links.outgoing(base + "/requirements/escaped-space.md"))
                .containsExactly(new Link(base + "/requirements/a b.md", true));
    }

    @Test
    void aFailingDocumentIsLeftOutWithOneWarning() throws IOException {
        // the first link is worked out before the second one fails: nothing of the document may stay
        Files.writeString(kb.resolve("requirements/FR-012.md"), "[ok](FR-002.md) [fails](trigger.md)\n");
        links = new ConceptLinks(new DocumentRepository(RepositoryProperties.of(kb.toString()), new MarkdownParser()) {
            @Override
            public boolean fileExists(String path) {
                if (path.endsWith("trigger.md")) {
                    throw new IllegalStateException("simulated");
                }
                return super.fileExists(path);
            }
        });
        Logger logger = (Logger) LoggerFactory.getLogger(ConceptLinks.class);
        ListAppender<ILoggingEvent> log = new ListAppender<>();
        log.start();
        logger.addAppender(log);
        try {
            assertThat(links.outgoing(base + "/requirements/FR-012.md")).isEmpty();
            assertThat(links.backlinks(base + "/requirements/FR-002.md"))
                    .containsExactly(base + "/capabilities/capture.md");
            assertThat(links.outgoing(base + "/capabilities/capture.md")).hasSize(4);
            assertThat(links.backlinks(base + "/capabilities/capture.md"))
                    .containsExactly(base + "/requirements/FR-001.md", base + "/requirements/FR-002.md");
        } finally {
            logger.detachAppender(log);
        }
        assertThat(log.list).filteredOn(e -> e.getLevel().isGreaterOrEqual(Level.WARN))
                .singleElement().extracting(ILoggingEvent::getFormattedMessage).asString()
                .contains(base + "/requirements/FR-012.md");
    }

    @Test
    void acceptsPathsWithoutTheBasePrefix() {
        assertThat(links.backlinks("capabilities/capture.md")).hasSize(2);
        assertThat(links.outgoing("unknown.md")).isEmpty();
    }

    @Test
    void invalidateRebuildsFromDisk() throws IOException {
        assertThat(links.backlinks(base + "/requirements/FR-002.md")).hasSize(1);
        Files.writeString(kb.resolve("requirements/FR-003.md"), "# FR-003\n\nSee [FR-002](FR-002.md).\n");
        assertThat(links.backlinks(base + "/requirements/FR-002.md")).hasSize(1);
        links.invalidate();
        assertThat(links.backlinks(base + "/requirements/FR-002.md")).hasSize(2);
    }
}
