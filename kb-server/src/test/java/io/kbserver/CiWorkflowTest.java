package io.kbserver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * The {@code tests} workflow runs both module suites on every push and pull request, and a failing
 * test fails it (KS-0008). This test keeps the workflow from losing a job, a command or a trigger,
 * or from being made non-failing.
 */
class CiWorkflowTest {

    private static final Path WORKFLOW = Path.of("../.github/workflows/tests.yml");

    /** Commands that would turn a failing step into a passing one. */
    private static final List<String> FAILURE_HIDERS = List.of("|| true", "set +e", "exit 0");

    @Test
    void workflowRunsBothModuleSuites() throws IOException {
        assertEquals(List.of(), problems(load()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void problemsAreReportedForEachBreakingEdit() throws IOException {
        Map<String, Consumer<Map<String, Object>>> edits = new LinkedHashMap<>();
        edits.put("job kb-server", w -> jobs(w).remove("kb-server"));
        edits.put("npm ci", w -> steps(w, "kb-explorer").removeIf(s -> "npm ci".equals(s.get("run"))));
        edits.put("pull_request", w -> triggers(w).remove("pull_request"));
        edits.put("continue-on-error", w -> steps(w, "kb-server").get(0).put("continue-on-error", true));
        edits.put("hides failures", w -> runStep(w, "kb-server", "./gradlew check").put("run", "./gradlew check || true"));
        edits.put("java-version 25", w -> with(steps(w, "kb-server"), "actions/setup-java").put("java-version", "21"));
        edits.put("permissions", w -> w.put("permissions", "write-all"));
        edits.put("trigger push is filtered", w -> triggers(w).put("push", Map.of("branches", List.of("main"))));
        edits.put("job kb-explorer has a condition", w -> ((Map<String, Object>) jobs(w).get("kb-explorer")).put("if", "false"));
        edits.put("a command of job kb-server has a condition",
                w -> runStep(w, "kb-server", "./gradlew check").put("if", "github.event_name == 'push'"));
        edits.put("distribution temurin", w -> with(steps(w, "kb-server"), "actions/setup-java").remove("distribution"));
        edits.put("job kb-explorer missing", w -> jobs(w).remove("kb-explorer"));
        edits.put("trigger missing: push", w -> triggers(w).remove("push"));
        edits.put("npm test missing", w -> steps(w, "kb-explorer").removeIf(s -> "npm test".equals(s.get("run"))));
        edits.put("must run in kb-explorer", w -> ((Map<String, Object>) jobs(w).get("kb-explorer")).remove("defaults"));
        edits.put("npm ci before npm test", w -> {
            List<Map<String, Object>> steps = steps(w, "kb-explorer");
            int ci = steps.indexOf(runStep(w, "kb-explorer", "npm ci"));
            int test = steps.indexOf(runStep(w, "kb-explorer", "npm test"));
            Map<String, Object> first = steps.get(ci);
            steps.set(ci, steps.get(test));
            steps.set(test, first);
        });

        for (Map.Entry<String, Consumer<Map<String, Object>>> edit : edits.entrySet()) {
            Map<String, Object> workflow = load();
            edit.getValue().accept(workflow);
            List<String> problems = problems(workflow);
            assertTrue(problems.stream().anyMatch(p -> p.contains(edit.getKey())),
                    () -> "breaking edit not reported: " + edit.getKey() + " → " + problems);
        }
    }

    /** What is wrong with the workflow; empty when it runs both suites and lets failures fail. */
    @SuppressWarnings("unchecked")
    static List<String> problems(Map<String, Object> workflow) {
        List<String> problems = new ArrayList<>();
        Object on = workflow.containsKey("on") ? workflow.get("on") : workflow.get(Boolean.TRUE); // YAML 1.1 reads `on` as true
        for (String trigger : List.of("push", "pull_request")) {
            if (!(on instanceof Map<?, ?> map && map.containsKey(trigger))) {
                problems.add("trigger missing: " + trigger);
            } else if (map.get(trigger) != null) {
                problems.add("trigger " + trigger + " is filtered (" + map.get(trigger) + "); it must run on every " + trigger);
            }
        }
        if (!Map.of("contents", "read").equals(workflow.get("permissions"))) {
            problems.add("permissions must be {contents: read}, found " + workflow.get("permissions"));
        }
        Map<String, Object> jobs = workflow.get("jobs") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        checkJob(jobs, "kb-server", "actions/setup-java", "java-version", "25", List.of("./gradlew check"), problems);
        if (jobs.get("kb-server") instanceof Map<?, ?> server
                && stepsOf((Map<String, Object>) server).stream()
                        .filter(s -> String.valueOf(s.get("uses")).startsWith("actions/setup-java@"))
                        .noneMatch(s -> s.get("with") instanceof Map<?, ?> with && "temurin".equals(with.get("distribution")))) {
            problems.add("job kb-server: setup-java distribution temurin expected");
        }
        checkJob(jobs, "kb-explorer", "actions/setup-node", "node-version", "22", List.of("npm ci", "npm test"), problems);
        for (Map.Entry<String, Object> job : jobs.entrySet()) {
            Map<String, Object> body = (Map<String, Object>) job.getValue();
            if (body.containsKey("continue-on-error")) {
                problems.add("job " + job.getKey() + " has continue-on-error");
            }
            if (body.containsKey("if")) {
                problems.add("job " + job.getKey() + " has a condition (if: " + body.get("if") + ")");
            }
            for (Map<String, Object> step : stepsOf(body)) {
                if (step.containsKey("continue-on-error")) {
                    problems.add("a step of job " + job.getKey() + " has continue-on-error");
                }
                if (step.containsKey("run") && step.containsKey("if")) {
                    problems.add("a command of job " + job.getKey() + " has a condition (if: " + step.get("if") + ")");
                }
                String run = String.valueOf(step.getOrDefault("run", ""));
                FAILURE_HIDERS.stream().filter(run::contains).forEach(h ->
                        problems.add("job " + job.getKey() + " hides failures with \"" + h + "\": " + run));
            }
        }
        return problems;
    }

    @SuppressWarnings("unchecked")
    private static void checkJob(Map<String, Object> jobs, String name, String setupAction, String versionKey,
            String version, List<String> commands, List<String> problems) {
        if (!(jobs.get(name) instanceof Map<?, ?> raw)) {
            problems.add("job " + name + " missing");
            return;
        }
        Map<String, Object> job = (Map<String, Object>) raw;
        List<Map<String, Object>> steps = stepsOf(job);
        int setup = -1;
        for (int i = 0; i < steps.size(); i++) {
            if (String.valueOf(steps.get(i).get("uses")).startsWith(setupAction + "@")) {
                setup = i;
                Object configured = steps.get(i).get("with") instanceof Map<?, ?> with ? with.get(versionKey) : null;
                if (!version.equals(String.valueOf(configured))) {
                    problems.add("job " + name + ": " + versionKey + " " + version + " expected, found " + configured);
                }
            }
        }
        if (setup < 0) {
            problems.add("job " + name + ": " + setupAction + " missing");
        }
        String directory = job.get("defaults") instanceof Map<?, ?> d && d.get("run") instanceof Map<?, ?> r
                ? String.valueOf(r.get("working-directory")) : null;
        int previous = setup;
        String previousCommand = setupAction;
        for (String command : commands) {
            int at = -1;
            for (int i = 0; i < steps.size(); i++) {
                if (command.equals(steps.get(i).get("run"))) {
                    at = i;
                }
            }
            if (at < 0) {
                problems.add("job " + name + ": " + command + " missing");
                continue;
            }
            Object stepDirectory = steps.get(at).getOrDefault("working-directory", directory);
            if (!name.equals(stepDirectory)) {
                problems.add("job " + name + ": " + command + " must run in " + name + ", runs in " + stepDirectory);
            }
            if (at < previous) {
                problems.add("job " + name + ": " + previousCommand + " before " + command + " expected");
            }
            previous = at;
            previousCommand = command;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> stepsOf(Map<String, Object> job) {
        return job.get("steps") instanceof List<?> steps ? (List<Map<String, Object>>) steps : List.of();
    }

    private static Map<String, Object> load() throws IOException {
        assertTrue(Files.isRegularFile(WORKFLOW), "workflow missing: " + WORKFLOW.toAbsolutePath().normalize());
        return new Yaml().load(Files.readString(WORKFLOW));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> jobs(Map<String, Object> workflow) {
        return (Map<String, Object>) workflow.get("jobs");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> triggers(Map<String, Object> workflow) {
        return (Map<String, Object>) (workflow.containsKey("on") ? workflow.get("on") : workflow.get(Boolean.TRUE));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> steps(Map<String, Object> workflow, String job) {
        return stepsOf((Map<String, Object>) jobs(workflow).get(job));
    }

    private static Map<String, Object> runStep(Map<String, Object> workflow, String job, String command) {
        return steps(workflow, job).stream().filter(s -> command.equals(s.get("run"))).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> with(List<Map<String, Object>> steps, String action) {
        return (Map<String, Object>) steps.stream().filter(s -> String.valueOf(s.get("uses")).startsWith(action + "@"))
                .findFirst().orElseThrow().get("with");
    }
}
