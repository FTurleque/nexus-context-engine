package com.nexus.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import com.nexus.exposure.PublicOutput;
import com.nexus.exposure.PublicOutputSchema;
import com.nexus.config.ResultLimitPolicy;
import com.nexus.testsupport.SymbolicLinks;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Commandes {@code symbols}, {@code usages}, {@code freshness} et {@code project remove}. */
class NexusCliProjectLifecycleTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> ENVELOPE = List.of(PublicOutputSchema.CLI_COMMAND_FIELD);

    @TempDir
    Path temporary;

    private String previousHome;
    private Path source;

    @BeforeEach
    void indexFixture() throws Exception {
        previousHome = System.getProperty(NexusPaths.HOME_PROPERTY);
        System.setProperty(NexusPaths.HOME_PROPERTY, temporary.resolve("home").toString());
        source = Files.createDirectories(temporary.resolve("demo/src/main/java/demo")).resolve("OrderService.java");
        Files.writeString(source, """
                package demo;

                import java.util.List;

                public class OrderService {
                    public List<String> process(String order) {
                        return List.of(order);
                    }
                }
                """);
        assertEquals(NexusCli.EXIT_SUCCESS,
                run("project", "add", temporary.resolve("demo").toString(), "demo").exitCode());
        assertEquals(NexusCli.EXIT_SUCCESS, run("index", "demo").exitCode());
    }

    @AfterEach
    void restoreHome() {
        if (previousHome == null) {
            System.clearProperty(NexusPaths.HOME_PROPERTY);
        } else {
            System.setProperty(NexusPaths.HOME_PROPERTY, previousHome);
        }
    }

    @Test
    void symbolsMatchThePublicContract() throws Exception {
        Map<?, ?> payload = json("symbols", "demo", "OrderService", "--limit", "5", "--json");

        assertEquals("symbols", payload.get("command"));
        assertFalse(((List<?>) payload.get("symbols")).isEmpty());
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.SymbolSearch.class, payload, ENVELOPE));
        assertTrue(run("symbols", "demo", "OrderService").stdout()
                .contains("src/main/java/demo/OrderService.java:"));
    }

    @Test
    void usagesMatchThePublicContract() throws Exception {
        Map<?, ?> payload = json("usages", "demo", "java.util.List", "--json");

        assertEquals("usages", payload.get("command"));
        assertFalse(((List<?>) payload.get("relations")).isEmpty(), payload.toString());
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Usages.class, payload, ENVELOPE));
        assertTrue(run("usages", "demo", "java.util.List").stdout().contains(" -> "));
    }

    @Test
    void freshnessCountsTheChangesWithoutNamingAFile() throws Exception {
        Map<?, ?> fresh = json("freshness", "demo", "--json");
        assertEquals(false, fresh.get("stale"));
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Freshness.class, fresh, ENVELOPE));
        assertTrue(run("freshness", "demo").stdout().contains("à jour"));

        Files.writeString(source, "package demo; class OrderService { int changed; }");
        Execution stale = run("freshness", "demo", "--json");

        Map<?, ?> payload = JSON.readValue(stale.stdout(), Map.class);
        assertEquals(true, payload.get("stale"));
        assertEquals(1, payload.get("changedFiles"));
        assertFalse(stale.stdout().contains("OrderService"), stale.stdout());
        assertTrue(run("freshness", "demo").stdout().contains("périmé"));
    }

    @Test
    void symbolAndUsageLimitsAreThoseOfSearch() throws Exception {
        String maximum = Integer.toString(ResultLimitPolicy.MAX_RESULT_LIMIT);
        String beyond = Integer.toString(ResultLimitPolicy.MAX_RESULT_LIMIT + 1);
        String search = run("search", "demo", "OrderService", "--limit", beyond, "--json").stderr();
        for (String command : List.of("symbols", "usages")) {
            assertEquals(NexusCli.EXIT_SUCCESS, run(command, "demo", "OrderService", "--limit", maximum).exitCode());
            Execution refused = run(command, "demo", "OrderService", "--limit", beyond, "--json");
            assertEquals(NexusCli.EXIT_USAGE_ERROR, refused.exitCode());
            assertEquals(search, refused.stderr());
            assertEquals(NexusCli.EXIT_USAGE_ERROR, run(command, "demo", "OrderService", "--explain").exitCode());
            assertEquals(NexusCli.EXIT_USAGE_ERROR, run(command, "demo").exitCode());
        }
    }

    @Test
    void removeDropsTheProjectAndKeepsItsFiles() throws Exception {
        String before = Files.readString(source);

        JsonNode removed = JSON.readTree(run("project", "remove", "demo", "--json").stdout());

        assertEquals("project.remove", removed.path("command").asText());
        assertEquals("demo", removed.path("project").path("name").asText());
        assertEquals(List.of(), json("project", "list", "--json").get("projects"));
        assertEquals(before, Files.readString(source));
        assertEquals(NexusCli.EXIT_USAGE_ERROR, run("project", "remove", "demo").exitCode());
        assertEquals(NexusCli.EXIT_USAGE_ERROR, run("project", "remove").exitCode());
        assertEquals(NexusCli.EXIT_USAGE_ERROR, run("freshness").exitCode());
    }

    /** REST et MCP vérifient la même égalité : la liste ordonnée du cœur est donc commune aux trois canaux. */
    @Test
    void symbolsReturnTheOrderedListOfTheCore() throws Exception {
        Files.writeString(source.resolveSibling("OrderServices.java"), """
                package demo;

                class OrderServiceFactory {
                    OrderService create() {
                        return null;
                    }
                }

                class OrderServiceAudit {
                }
                """);
        assertEquals(NexusCli.EXIT_SUCCESS, run("index", "demo").exitCode());
        List<String> expected;
        try (NexusApplication core = NexusApplication.create(new NexusPaths(temporary.resolve("home")))) {
            expected = core.findSymbols(core.resolveProject("demo").id(), "OrderService", 10).stream()
                    .map(symbol -> symbol.relativePath() + " " + symbol.symbol().qualifiedName()).toList();
        }

        List<String> actual = JSON.readTree(run("symbols", "demo", "OrderService", "--json").stdout())
                .path("symbols").valueStream()
                .map(symbol -> symbol.path("path").asText() + " " + symbol.at("/symbol/qualifiedName").asText())
                .toList();

        assertTrue(expected.size() >= 3, expected.toString());
        assertEquals(expected, actual);
    }

    @Test
    void usagesReturnTenRelationsByDefault() throws Exception {
        for (int index = 1; index <= 12; index++) {
            Files.writeString(source.resolveSibling("Importer" + index + ".java"),
                    "package demo;\n\nimport java.util.List;\n\nclass Importer" + index + " { }\n");
        }
        assertEquals(NexusCli.EXIT_SUCCESS, run("index", "demo").exitCode());

        assertEquals(10, ((List<?>) json("usages", "demo", "java.util.List", "--json").get("relations")).size());
        assertTrue(((List<?>) json("usages", "demo", "java.util.List", "--limit", "20", "--json")
                .get("relations")).size() > 10);
    }

    @Test
    void theRefusalOfASymbolicIndexNamesItsLocationUnderTheHomeWithoutAnAbsolutePath() throws Exception {
        String id = JSON.readTree(run("project", "list", "--json").stdout()).at("/projects/0/id").asText();
        Path index = temporary.resolve("home/indexes").resolve(id);
        Files.move(index, temporary.resolve("moved-index"));
        SymbolicLinks.createOrSkip(index, temporary.resolve("moved-index"));

        for (String[] command : new String[][] {
                {"project", "remove", "demo"}, {"project", "remove", "demo", "--json"}}) {
            Execution refused = run(command);

            assertEquals(NexusCli.EXIT_RUNTIME_ERROR, refused.exitCode());
            assertTrue(refused.stderr().contains("NEXUS_HOME/indexes/" + id), refused.stderr());
            assertTrue(refused.stderr().contains("rien n'est supprimé"), refused.stderr());
            assertFalse(refused.stderr().contains(temporary.getFileName().toString()), refused.stderr());
            assertFalse(refused.stderr().contains("[INTERNAL_PATH]"), refused.stderr());
        }
        assertTrue(Files.isDirectory(temporary.resolve("moved-index/lucene")));
    }

    @Test
    void theHelpListsExactlyTheDeclaredCommands() throws Exception {
        List<String> commands = JSON.readTree(run("--help", "--json").stdout()).path("commands").valueStream()
                .map(usage -> usage.asText().replaceFirst("^nexus ", ""))
                .filter(usage -> !usage.startsWith("--"))
                .map(usage -> usage.split(" ")[0].equals("project")
                        ? String.join(" ", usage.split(" ")[0], usage.split(" ")[1]) : usage.split(" ")[0])
                .distinct().toList();

        assertEquals(List.of(),
                PublicOutputSchema.undeclaredOperations(PublicOutputSchema.Channel.CLI, commands));
    }

    private static Map<?, ?> json(String... args) throws Exception {
        Execution execution = run(args);
        assertEquals(NexusCli.EXIT_SUCCESS, execution.exitCode(), execution.stderr());
        return JSON.readValue(execution.stdout(), Map.class);
    }

    private static Execution run(String... args) {
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(stdout, true, StandardCharsets.UTF_8);
             PrintStream err = new PrintStream(stderr, true, StandardCharsets.UTF_8)) {
            int exitCode = NexusCli.execute(args, new ByteArrayInputStream(new byte[0]), out, err);
            return new Execution(exitCode, stdout.toString(StandardCharsets.UTF_8),
                    stderr.toString(StandardCharsets.UTF_8));
        }
    }

    private record Execution(int exitCode, String stdout, String stderr) {
    }
}
