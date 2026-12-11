package io.kbserver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/**
 * Started with no profile, as the run scripts and MCP clients start it, kb-server speaks MCP over
 * stdin and stdout, and stdout carries nothing but JSON-RPC (KS-0009). The server runs in a child
 * JVM: in-process tests must not own the test JVM's stdin and stdout.
 *
 * <p>The child uses the test class path, so it would also pick up Spring components declared under
 * {@code src/test/java/io/kbserver}. There are none; keep it that way, or this test stops testing
 * the production configuration.
 */
class StdioTransportTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path SAMPLE = Path.of("../examples/sample-knowledge");
    private static final Set<String> TOOLS = Set.of("searchKnowledgeBase", "readKnowledgeBase",
            "getKnowledgeBaseOverview", "getRelatedKnowledge", "ping");

    @Test
    void defaultProfileServesMcpOverStdio() throws Exception {
        // The child runs in its own directory (its logs, index and the optional .env import stay there),
        // serves the sample repository by explicit path, and ignores the developer's profile and
        // repository settings, so the result does not depend on the machine.
        Path workDir = Files.createTempDirectory("kb-server-stdio");
        Path stderr = workDir.resolve("stderr.log");
        // The class path goes in an argument file: on Windows it is longer than a command line may be.
        Path argFile = workDir.resolve("java.args");
        Files.writeString(argFile, "-cp \"" + System.getProperty("java.class.path").replace("\\", "\\\\") + "\"\n");
        String java = ProcessHandle.current().info().command().orElse("java");
        ProcessBuilder builder = new ProcessBuilder(java, "@" + argFile, KbServerApplication.class.getName(),
                "--spring.profiles.active=", "--knowledge.index.embeddings.enabled=false",
                "--knowledge.repositories[0].name=sample",
                "--knowledge.repositories[0].path=" + SAMPLE.toAbsolutePath().normalize())
                .directory(workDir.toFile())
                .redirectError(stderr.toFile());
        builder.environment().keySet().removeIf(name -> name.startsWith("SPRING_")
                || name.startsWith("KNOWLEDGE_") || name.startsWith("OTLP_") || name.startsWith("MCP_"));
        Process server = builder.start();
        BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        Thread reader = Thread.ofVirtual().start(() -> {
            try (BufferedReader out = new BufferedReader(new InputStreamReader(server.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = out.readLine()) != null; ) {
                    lines.add(line);
                }
            } catch (IOException ignored) {
                // the process was stopped
            }
        });
        try {
            OutputStream in = server.getOutputStream();
            send(in, """
                    {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",\
                    "capabilities":{},"clientInfo":{"name":"StdioTransportTest","version":"1"}}}""");
            JsonNode initialize = await(lines, 1, stderr);
            send(in, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
            send(in, "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\",\"params\":{}}");
            JsonNode toolsList = await(lines, 2, stderr);

            assertTrue(initialize.at("/result/capabilities/tools").isObject(),
                    "initialize must announce tools: " + initialize);
            Set<String> names = new HashSet<>();
            toolsList.at("/result/tools").forEach(tool -> names.add(tool.get("name").asText()));
            assertEquals(TOOLS, names);

            // End of input ends the session: the server exits, and what it wrote until then is JSON-RPC too
            in.close();
            assertTrue(server.waitFor(30, TimeUnit.SECONDS), "the server must exit when stdin closes");
            reader.join(5000);
            for (String line : lines) {
                assertJsonRpc(line);
            }
        } finally {
            server.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
            reader.join(5000);
            try (Stream<Path> files = Files.walk(workDir)) {
                files.sorted(Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
            }
        }
    }

    private static void send(OutputStream in, String message) throws IOException {
        in.write((message.strip() + "\n").getBytes(StandardCharsets.UTF_8));
        in.flush();
    }

    /** Reads stdout lines until the answer with this id; every line read must be JSON-RPC. */
    private static JsonNode await(BlockingQueue<String> lines, int id, Path stderr) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        List<String> seen = new ArrayList<>();
        while (System.nanoTime() < deadline) {
            String line = lines.poll(500, TimeUnit.MILLISECONDS);
            if (line == null) {
                continue;
            }
            seen.add(line);
            JsonNode message = assertJsonRpc(line);
            if (message.path("id").asInt(-1) == id) {
                return message;
            }
        }
        throw new AssertionError("no answer with id " + id + " within 60 s; stdout: " + seen
                + "; stderr tail: " + tail(stderr));
    }

    private static JsonNode assertJsonRpc(String line) {
        JsonNode message;
        try {
            message = JSON.readTree(line);
        } catch (IOException e) {
            throw new AssertionError("stdout must carry only JSON-RPC, got: " + line);
        }
        assertTrue(message.isObject() && "2.0".equals(message.path("jsonrpc").asText()),
                "stdout must carry only JSON-RPC, got: " + line);
        return message;
    }

    private static String tail(Path file) throws IOException {
        String text = Files.readString(file);
        return text.substring(Math.max(0, text.length() - 1500));
    }
}
