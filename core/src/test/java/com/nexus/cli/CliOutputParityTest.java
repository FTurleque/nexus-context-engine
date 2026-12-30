package com.nexus.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.config.NexusPaths;
import com.nexus.exposure.PublicOutput;
import com.nexus.exposure.PublicOutputSchema;
import com.nexus.testsupport.UnreadableEntries;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Parité de la CLI JSON avec le contrat de {@link PublicOutputSchema}. REST
 * ({@code NexusRestOutputParityTest}) et MCP ({@code NexusMcpOutputParityTest}) vérifient le même
 * contrat sur la même fixture : les trois canaux exposent donc les mêmes clés.
 */
class CliOutputParityTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String QUERY = "OrderService process order";
    private static final List<String> ENVELOPE = List.of(PublicOutputSchema.CLI_COMMAND_FIELD);

    /**
     * Clés de {@code metadata} d'un contexte simple sans {@code explain}, dans l'ordre JSON (tri par clé),
     * relevées sur le code d'avant le typage (capacité {@code public-output-projection}, AUD-QUA-04).
     * Elles contiennent les onze clés lues par {@code scripts/self-smoke.ps1}.
     */
    private static final List<String> FROZEN_CONTEXT_METADATA_KEYS = List.of(
            "availableEstimatedTokens", "crossSourceDeduplicatedFragments", "documentationCandidates",
            "excludedItems", "gitBudget", "gitCoChangeLinks", "gitCommitsInspected", "gitDiagnostics",
            "gitEnabled", "gitProvider", "gitRelatedCommits", "gitRepositoryAvailable", "gitSelectedItems",
            "gitSelectedTokens", "instructionBudget", "instructionProviders", "instructionSelectedItems",
            "instructionSelectedTokens", "materializedFragments", "mergedFragments",
            "nativeCustomizationsDetected", "nativeDiscoveryLimits", "nativeDiscoveryWork",
            "nativeSourcesDeduplicated", "nativeSourcesDiscovered", "query", "rankedCandidates",
            "reductionRatio", "selectedEstimatedTokens", "selectedItems", "skillBudget", "skillDiagnostics",
            "skillProviders", "skillResourcesDiscovered", "skillSelectedItems", "skillSelectedTokens",
            "skillsActivated", "skillsDeduplicated", "skillsDiscovered", "skillsExecuted", "skillsMatched",
            "skillsSelected", "sourceEligibleCandidates", "taskFragmentsAfterCrossSourceDeduplication",
            "taskMaterializationDiagnostics", "taskMaterializationLimits", "taskMaterializationWork",
            "tokenEstimator", "truncatedItems");

    /** Clés de {@code metadata} d'un contexte fédéré sans {@code explain}, relevées avant le typage. */
    private static final List<String> FROZEN_FEDERATED_CONTEXT_METADATA_KEYS = List.of(
            "allocationByProject", "candidateBudgetByProject", "candidateBudgetOverfetchFactor",
            "candidateBudgetTotal", "crossProjectDeduplicatedItems", "localItemsByProject",
            "localTokensByProject", "mergePolicy", "nativeDiscoveryLimits", "nativeDiscoveryWork",
            "nativeSourceScope", "projectCount", "projectIds", "refillItems", "refillTokens",
            "selectedItemsByProject", "selectedTokensByProject", "starvedProjectCount", "starvedProjects",
            "taskMaterializationLimits", "taskMaterializationWork", "unusedTokens");

    /** Clés lues par {@code scripts/self-smoke.ps1} dans {@code .metadata.<clé>}. */
    private static final List<String> SELF_SMOKE_METADATA_KEYS = List.of(
            "nativeSourcesDiscovered", "gitEnabled", "skillsDiscovered", "skillSelectedItems",
            "skillResourcesDiscovered", "skillsExecuted", "gitRepositoryAvailable", "gitCommitsInspected",
            "gitRelatedCommits", "gitSelectedItems", "reductionRatio");

    @TempDir
    Path temporary;

    private String previousHome;

    @BeforeEach
    void indexFixture() throws Exception {
        previousHome = System.getProperty(NexusPaths.HOME_PROPERTY);
        System.setProperty(NexusPaths.HOME_PROPERTY, temporary.resolve("home").toString());
        for (String name : List.of("first", "second")) {
            Path root = Files.createDirectories(temporary.resolve(name).resolve("src/main/java/demo"));
            Files.writeString(root.resolve("OrderService.java"), """
                    package demo;

                    public class OrderService {
                        public String process(String order) {
                            return order;
                        }
                    }
                    """);
            assertEquals(NexusCli.EXIT_SUCCESS, cli("project", "add", temporary.resolve(name).toString(), name));
            assertEquals(NexusCli.EXIT_SUCCESS, cli("index", name));
        }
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
    void searchMatchesThePublicContract() throws Exception {
        Map<?, ?> payload = json("search", "first", QUERY, "--explain");
        assertFalse(((List<?>) payload.get("results")).isEmpty());
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Search.class, payload, ENVELOPE));
    }

    @Test
    void federatedSearchMatchesThePublicContract() throws Exception {
        Map<?, ?> payload = json("search-federated", "first,second", QUERY, "--explain");
        assertFalse(((List<?>) payload.get("results")).isEmpty());
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.FederatedSearch.class, payload, ENVELOPE));
    }

    @Test
    void contextMatchesThePublicContract() throws Exception {
        Map<?, ?> payload = json("context", "first", QUERY, "--explain");
        assertFalse(((List<?>) payload.get("items")).isEmpty());
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Context.class, payload, ENVELOPE));
    }

    @Test
    void federatedContextMatchesThePublicContract() throws Exception {
        Map<?, ?> payload = json("context-federated", "first,second", QUERY, "--explain");
        assertFalse(((List<?>) payload.get("items")).isEmpty());
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.FederatedContext.class, payload, ENVELOPE));
    }

    @Test
    void contextMetadataKeepsItsFrozenKeysAndOrderWithoutExplain() throws Exception {
        Map<?, ?> payload = json("context", "first", QUERY);

        List<String> keys = ((Map<?, ?>) payload.get("metadata")).keySet().stream().map(String::valueOf).toList();
        assertEquals(FROZEN_CONTEXT_METADATA_KEYS, keys);
        assertEquals(keys.stream().sorted().toList(), keys);
        assertTrue(keys.containsAll(SELF_SMOKE_METADATA_KEYS));
    }

    @Test
    void federatedContextMetadataKeepsItsFrozenKeysAndOrderWithoutExplain() throws Exception {
        Map<?, ?> payload = json("context-federated", "first,second", QUERY);

        List<String> keys = ((Map<?, ?>) payload.get("metadata")).keySet().stream().map(String::valueOf).toList();
        assertEquals(FROZEN_FEDERATED_CONTEXT_METADATA_KEYS, keys);
        assertEquals(keys.stream().sorted().toList(), keys);
    }

    @Test
    void theAbsenceOfRequestedSourcesOptionIsADeclaredDivergence() throws Exception {
        assertEquals(PublicOutputSchema.CLI_COMMANDS_WITHOUT_REQUESTED_SOURCES, List.of("context", "context-federated"));
        for (String command : PublicOutputSchema.CLI_COMMANDS_WITHOUT_REQUESTED_SOURCES) {
            Map<?, ?> payload = command.equals("context")
                    ? json("context", "first", QUERY)
                    : json("context-federated", "first,second", QUERY);
            assertEquals(command, payload.get(PublicOutputSchema.CLI_COMMAND_FIELD));
        }
    }

    @Test
    void aRenamedContextMetadataKeyIsReportedByTheContract() throws Exception {
        Map<String, Object> contextPayload = withRenamedMetadataKey(json("context", "first", QUERY, "--explain"),
                "rankedCandidates");
        assertEquals(1, PublicOutputSchema.divergences(PublicOutput.Context.class, contextPayload, ENVELOPE).size());
        Map<String, Object> federatedPayload = withRenamedMetadataKey(
                json("context-federated", "first,second", QUERY, "--explain"), "refillItems");
        assertEquals(1, PublicOutputSchema.divergences(
                PublicOutput.FederatedContext.class, federatedPayload, ENVELOPE).size());
    }

    @Test
    void contextItemsCarryTheirProvenanceAndTheContractReportsAMissingMarker() throws Exception {
        Map<?, ?> payload = json("context", "first", QUERY);
        assertProvenance((List<?>) payload.get("items"));
        assertEquals(1, PublicOutputSchema.divergences(
                PublicOutput.Context.class, withoutTrust(payload), ENVELOPE).size());
        Map<?, ?> federated = json("context-federated", "first,second", QUERY);
        for (Object entry : (List<?>) federated.get("items")) {
            assertProvenance(List.of(((Map<?, ?>) entry).get("item")));
        }
    }

    /** REST et MCP comparent la même paire de documents et rendent le même texte, sans la clé {@code command}. */
    @Test
    void contextComparisonGivesTheReferenceAnswerSharedByTheThreeChannels() throws Exception {
        Path references = Path.of("core/src/test/resources/exposure");
        String expected = Files.readString(references.resolve("comparison.json")).strip();

        String answer = JSON.readTree(text("context-compare", references.resolve("comparison-before.json").toString(),
                references.resolve("comparison-after.json").toString(), "--json")).toString();

        assertEquals("{\"command\":\"context-compare\"," + expected.substring(1), answer);
        assertEquals(List.of(), PublicOutputSchema.divergences(
                PublicOutput.ContextComparison.class, JSON.readValue(answer, Map.class), ENVELOPE));
    }

    @Test
    void theOutputsOfTheContextCommandsAreAcceptedByTheComparison() throws Exception {
        for (String[] command : List.of(new String[]{"context", "first", QUERY, "--explain", "--json"},
                new String[]{"context-federated", "first,second", QUERY, "--explain", "--json"})) {
            Path document = Files.writeString(temporary.resolve(command[0] + ".json"), text(command));

            Map<?, ?> withoutCommand = JSON.readValue(document.toFile(), Map.class);
            withoutCommand.remove("command");
            Path other = Files.writeString(temporary.resolve("other.json"), JSON.writeValueAsString(withoutCommand));

            for (Path after : List.of(document, other)) {
                Map<?, ?> payload = json("context-compare", document.toString(), after.toString());

                assertEquals(false, payload.get("changed"));
                assertEquals(command[0], payload.get("kind"));
                assertEquals(0, ((Map<?, ?>) payload.get("before")).get("unknownFields"));
                assertEquals(0, ((Map<?, ?>) payload.get("after")).get("unknownFields"));
            }
        }
    }

    @Test
    void indexMatchesThePublicContract() throws Exception {
        Map<?, ?> payload = json("index", "first");
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Index.class, payload, ENVELOPE));
    }

    /** REST et MCP vérifient le même texte et les mêmes clés pour la même entrée. */
    @Test
    void anUnreadableFileIsReportedWithTheSharedDiagnostic() throws Exception {
        Path root = Files.createDirectories(temporary.resolve("unreadable"));
        Files.writeString(root.resolve("dump.data"), "x");
        assertEquals(NexusCli.EXIT_SUCCESS, cli("project", "add", root.toString(), "unreadable"));
        try (UnreadableEntries denied = UnreadableEntries.deny(root.resolve("dump.data"))) {
            Map<?, ?> payload = json("index", "unreadable");

            assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Index.class, payload, ENVELOPE));
            assertTrue(((List<?>) ((Map<?, ?>) payload.get("report")).get("diagnostics"))
                    .contains("INDEX_ENTRY_UNREADABLE: entrée ignorée, accès refusé : dump.data"), payload.toString());
        }
    }

    /** {@code [id]} et {@code (auth)} sont des noms de routes ordinaires, pas des chemins internes. */
    @Test
    void anUnreadableIgnoreFileKeepsThePathOfARouteDirectory() throws Exception {
        for (String directory : List.of("app/[id]", "app/(auth)")) {
            Path root = project("route", directory + "/.gitignore");
            try (UnreadableEntries denied = UnreadableEntries.deny(root.resolve(directory + "/.gitignore"))) {
                String message = failedIndex("route");
                assertTrue(message.contains("Lecture impossible dans le projet : " + directory
                        + "/.gitignore (accès refusé)"), message);
                assertFalse(message.contains("[INTERNAL_PATH]"), message);
            }
            assertEquals(NexusCli.EXIT_SUCCESS, cli("project", "remove", "route"));
        }
    }

    @Test
    void anOversizedIgnoreFileKeepsThePathOfARouteDirectory() throws Exception {
        Path root = project("oversized", "app/[id]/.gitignore");
        Files.writeString(root.resolve("app/[id]/.gitignore"), "#".repeat(1024 * 1024 + 1));

        String message = failedIndex("oversized");

        assertTrue(message.contains("Fichier d'ignore trop volumineux : app/[id]/.gitignore"
                + " (maximum 1048576 octets)"), message);
    }

    /** Une région verrouillée laisse ouvrir le fichier, puis fait échouer sa lecture. */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void aFileThatOpensButCannotBeReadIsNamedWithoutAbsolutePath() throws Exception {
        Path root = project("locked", "app/[id]/A.txt");
        try (FileChannel channel = FileChannel.open(
                root.resolve("app/[id]/A.txt"), StandardOpenOption.READ, StandardOpenOption.WRITE);
             FileLock lock = channel.lock()) {
            assertTrue(lock.isValid());
            String message = failedIndex("locked");
            assertTrue(message.contains("Lecture impossible dans le projet : app/[id]/A.txt"), message);
            assertFalse(message.contains(temporary.getFileName().toString()), message);
        }
    }

    private Path project(String name, String file) throws Exception {
        Path root = Files.createDirectories(temporary.resolve(name));
        Files.createDirectories(root.resolve(file).getParent());
        Files.writeString(root.resolve(file), "x\n");
        assertEquals(NexusCli.EXIT_SUCCESS, cli("project", "add", root.toString(), name));
        return root;
    }

    /** Texte d'erreur d'une indexation qui échoue. */
    private static String failedIndex(String name) {
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        try (PrintStream err = new PrintStream(stderr, true, StandardCharsets.UTF_8)) {
            assertEquals(NexusCli.EXIT_RUNTIME_ERROR, NexusCli.execute(new String[]{"index", name}, err, err));
        }
        return stderr.toString(StandardCharsets.UTF_8);
    }

    @Test
    void inspectGivesTheNumberOfFilesByLanguageSortedByLanguage() throws Exception {
        Path root = Files.createDirectories(temporary.resolve("polyglot"));
        Files.writeString(root.resolve("ci.yml"), "name: ci\n");
        Files.writeString(root.resolve("release"), "#!/usr/bin/env bash\necho ok\n");
        Files.writeString(root.resolve("App.java"), "class App {}\n");
        Files.writeString(root.resolve("Main.java"), "class Main {}\n");
        assertEquals(NexusCli.EXIT_SUCCESS, cli("project", "add", root.toString(), "polyglot"));
        assertEquals(NexusCli.EXIT_SUCCESS, cli("index", "polyglot"));

        Map<?, ?> index = (Map<?, ?>) json("inspect", "polyglot").get("index");

        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.IndexStatistics.class, index, List.of()));
        assertEquals(4, index.get("files"));
        assertEquals("{java=2, shell=1, yaml=1}", index.get("filesByLanguage").toString());

        String text = text("inspect", "polyglot");
        assertTrue(text.contains("Index : 4 fichiers"), text);
        assertTrue(text.lines().toList().containsAll(List.of(
                "  java               2", "  shell              1", "  yaml               1")), text);
    }

    @Test
    void inspectRefusesAProjectThatIsNotReady() throws Exception {
        Path root = Files.createDirectories(temporary.resolve("never-indexed"));
        assertEquals(NexusCli.EXIT_SUCCESS, cli("project", "add", root.toString(), "never-indexed"));

        assertEquals(cli("search", "never-indexed", "order"), cli("inspect", "never-indexed"));
        assertNotEquals(NexusCli.EXIT_SUCCESS, cli("inspect", "never-indexed"));
    }

    /** Copie du JSON d'un contexte dont une clé de {@code metadata} est renommée sur place. */
    private static Map<String, Object> withRenamedMetadataKey(Map<?, ?> payload, String key) {
        Map<String, Object> copy = new java.util.LinkedHashMap<>();
        payload.forEach((name, value) -> copy.put(String.valueOf(name), value));
        Map<String, Object> metadata = new java.util.LinkedHashMap<>();
        ((Map<?, ?>) copy.get("metadata")).forEach((name, value) ->
                metadata.put(String.valueOf(name).equals(key) ? key + "Renamed" : String.valueOf(name), value));
        copy.put("metadata", metadata);
        return copy;
    }

    /** Chaque élément servi porte la provenance et la confiance (SEC-0094), clés posées par le cœur. */
    private static void assertProvenance(List<?> items) {
        assertFalse(items.isEmpty());
        for (Object item : items) {
            Map<?, ?> fields = (Map<?, ?>) item;
            assertEquals("repository", fields.get("origin"));
            assertEquals("untrusted", fields.get("trust"));
        }
    }

    /** Copie du premier élément sans sa clé {@code trust}, pour le cas négatif du contrat. */
    private static Map<String, Object> withoutTrust(Map<?, ?> payload) {
        Map<String, Object> copy = new java.util.LinkedHashMap<>();
        payload.forEach((name, value) -> copy.put(String.valueOf(name), value));
        List<Object> items = new java.util.ArrayList<>((List<?>) copy.get("items"));
        Map<String, Object> first = new java.util.LinkedHashMap<>();
        ((Map<?, ?>) items.getFirst()).forEach((name, value) -> first.put(String.valueOf(name), value));
        first.remove("trust");
        items.set(0, first);
        copy.put("items", items);
        return copy;
    }

    private Map<?, ?> json(String... args) throws Exception {
        String[] withJson = java.util.Arrays.copyOf(args, args.length + 1);
        withJson[args.length] = "--json";
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(stdout, true, StandardCharsets.UTF_8);
             PrintStream err = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8)) {
            assertEquals(NexusCli.EXIT_SUCCESS, NexusCli.execute(withJson, new ByteArrayInputStream(new byte[0]), out, err));
        }
        return JSON.readValue(stdout.toString(StandardCharsets.UTF_8), Map.class);
    }

    private static String text(String... args) {
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(stdout, true, StandardCharsets.UTF_8)) {
            assertEquals(NexusCli.EXIT_SUCCESS, NexusCli.execute(args, new ByteArrayInputStream(new byte[0]), out, out));
        }
        return stdout.toString(StandardCharsets.UTF_8);
    }

    private static int cli(String... args) {
        try (PrintStream out = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8)) {
            return NexusCli.execute(args, new ByteArrayInputStream(new byte[0]), out, out);
        }
    }
}
