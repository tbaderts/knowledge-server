package io.kbserver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.DefaultResourceLoader;

/**
 * The Spring profile is the one switch for the MCP transport (KS-0009): the default profile speaks
 * MCP over stdio with no web server, {@code local} and {@code dev} serve it over HTTP and leave
 * stdin alone. The former {@code mcp.transport} / {@code MCP_TRANSPORT} switch did nothing and is gone.
 */
class TransportProfilesTest {

    @Test
    void profilesChooseTheTransport() {
        assertTransport(List.of(), "none", "true");
        assertTransport(List.of("local"), "reactive", "false");
        assertTransport(List.of("dev"), "reactive", "false");
    }

    @Test
    void removedTransportSwitchStaysGone() throws IOException {
        List<Path> files = new ArrayList<>();
        try (Stream<Path> resources = Files.list(Path.of("src/main/resources"))) {
            resources.filter(Files::isRegularFile).forEach(files::add);
        }
        files.addAll(List.of(Path.of("run-server.sh"), Path.of("run-server.ps1"), Path.of("README.md"),
                Path.of("../README.md"), Path.of("../.env.example")));
        List<String> found = new ArrayList<>();
        for (Path file : files) {
            String text = Files.readString(file);
            for (String removed : List.of("mcp.transport", "MCP_TRANSPORT")) {
                if (text.contains(removed)) {
                    found.add(file + ": " + removed);
                }
            }
        }
        assertEquals(List.of(), found);
    }

    /** Resolves the real application*.yml files for the given profiles, as Spring Boot does at startup. */
    private static void assertTransport(List<String> profiles, String webApplicationType, String stdio) {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        ConfigDataEnvironmentPostProcessor.applyTo(env, new DefaultResourceLoader(), new DefaultBootstrapContext(), profiles);
        String name = profiles.isEmpty() ? "default" : profiles.get(0);
        assertEquals(webApplicationType, env.getProperty("spring.main.web-application-type"), name + ": web server");
        assertEquals(stdio, env.getProperty("spring.ai.mcp.server.stdio"), name + ": stdio transport");
        assertEquals("8091", env.getProperty("server.port"), name + ": port");
        assertNull(env.getProperty("mcp.transport"), name + ": the removed mcp.transport setting");
        assertTrue(List.of(env.getActiveProfiles()).containsAll(profiles), name + ": profiles active");
    }
}
