package com.nexus.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import com.nexus.exposure.PublicOutput;
import com.nexus.exposure.PublicOutputSchema;
import com.sun.nio.file.ExtendedOpenOption;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Parité des outils MCP avec le contrat de {@link PublicOutputSchema}, sur la même fixture que
 * {@code CliOutputParityTest} et {@code NexusRestOutputParityTest}. MCP n'a aucune clé d'enveloppe et
 * aucun outil sans équivalent CLI et REST ; l'ajout et le retrait d'un projet n'y sont pas exposés.
 */
class NexusMcpOutputParityTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String QUERY = "OrderService process order";

    @TempDir
    Path temporary;

    private NexusApplication application;
    private NexusMcpTools tools;

    @BeforeEach
    void indexFixture() throws Exception {
        application = NexusApplication.create(new NexusPaths(temporary.resolve("home")));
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
            var project = application.registerProject(temporary.resolve(name), name);
            application.index(project.id(), true, false);
        }
        tools = new NexusMcpTools(application, JSON);
    }

    @AfterEach
    void close() throws Exception {
        application.close();
    }

    @Test
    void searchCodeMatchesThePublicContract() throws Exception {
        Map<?, ?> payload = call("search_code", Map.of("project", "first", "query", QUERY, "explain", true));
        assertFalse(((List<?>) payload.get("results")).isEmpty());
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Search.class, payload, List.of()));
    }

    @Test
    void searchAcrossProjectsMatchesThePublicContract() throws Exception {
        Map<?, ?> payload = call("search_across_projects",
                Map.of("projects", List.of("first", "second"), "query", QUERY, "explain", true));
        assertFalse(((List<?>) payload.get("results")).isEmpty());
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.FederatedSearch.class, payload, List.of()));
    }

    @Test
    void contextToolsMatchThePublicContract() throws Exception {
        for (String tool : List.of("build_context", "explain_context")) {
            Map<?, ?> payload = call(tool, Map.of("project", "first", "query", QUERY));
            assertFalse(((List<?>) payload.get("items")).isEmpty(), tool);
            assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Context.class, payload, List.of()), tool);
        }
    }

    @Test
    void aRenamedContextMetadataKeyIsReportedByTheContract() throws Exception {
        Map<?, ?> payload = call("explain_context", Map.of("project", "first", "query", QUERY));
        assertEquals(1, PublicOutputSchema.divergences(
                PublicOutput.Context.class, withRenamedMetadataKey(payload, "rankedCandidates"), List.of()).size());
        Map<?, ?> federated = call("explain_context_across_projects",
                Map.of("projects", List.of("first", "second"), "query", QUERY));
        assertEquals(1, PublicOutputSchema.divergences(
                PublicOutput.FederatedContext.class, withRenamedMetadataKey(federated, "refillItems"), List.of()).size());
    }

    @Test
    void contextItemsCarryTheirProvenanceAndTheContractReportsAMissingMarker() throws Exception {
        for (String tool : List.of("build_context", "explain_context")) {
            Map<?, ?> payload = call(tool, Map.of("project", "first", "query", QUERY));
            assertProvenance((List<?>) payload.get("items"));
            assertEquals(1, PublicOutputSchema.divergences(
                    PublicOutput.Context.class, withoutTrust(payload), List.of()).size(), tool);
        }
        Map<?, ?> federated = call("build_context_across_projects",
                Map.of("projects", List.of("first", "second"), "query", QUERY));
        for (Object entry : (List<?>) federated.get("items")) {
            assertProvenance(List.of(((Map<?, ?>) entry).get("item")));
        }
    }

    @Test
    void federatedContextToolsMatchThePublicContract() throws Exception {
        for (String tool : List.of("build_context_across_projects", "explain_context_across_projects")) {
            Map<?, ?> payload = call(tool, Map.of("projects", List.of("first", "second"), "query", QUERY));
            assertFalse(((List<?>) payload.get("items")).isEmpty(), tool);
            assertEquals(List.of(),
                    PublicOutputSchema.divergences(PublicOutput.FederatedContext.class, payload, List.of()), tool);
        }
    }

    /** La CLI et REST comparent la même paire de documents, d'un projet que rien n'enregistre, et rendent le même texte. */
    @Test
    void contextComparisonGivesTheReferenceAnswerSharedByTheThreeChannels() throws Exception {
        Path references = Path.of("../../core/src/test/resources/exposure");
        List<String> home = files();

        String answer = text(invoke("compare_contexts", Map.of(
                "before", JSON.readValue(references.resolve("comparison-before.json").toFile(), Map.class),
                "after", JSON.readValue(references.resolve("comparison-after.json").toFile(), Map.class))));

        assertEquals(Files.readString(references.resolve("comparison.json")).strip(), answer);
        assertEquals(home, files());
        assertEquals(List.of(), PublicOutputSchema.divergences(
                PublicOutput.ContextComparison.class, JSON.readValue(answer, Map.class), List.of()));
    }

    /** Fichiers de la home, avec leur taille et leur date. */
    private List<String> files() throws Exception {
        List<String> files = new java.util.ArrayList<>();
        try (var walk = Files.walk(temporary.resolve("home"))) {
            for (Path file : walk.filter(Files::isRegularFile).sorted().toList()) {
                files.add(file + " " + Files.size(file) + " " + Files.getLastModifiedTime(file));
            }
        }
        return files;
    }

    @Test
    void symbolToolsMatchThePublicContract() throws Exception {
        Map<?, ?> symbols = call("find_symbol", Map.of("project", "first", "query", "OrderService"));
        assertFalse(((List<?>) symbols.get("symbols")).isEmpty());
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.SymbolSearch.class, symbols, List.of()));
        Map<?, ?> usages = call("find_usages", Map.of("project", "first", "symbol", "OrderService"));
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Usages.class, usages, List.of()));
    }

    @Test
    void theToolsAreExactlyTheDeclaredOperationsWithoutRegistrationNorRemoval() {
        List<String> names = tools.specifications().stream().map(spec -> spec.tool().name()).toList();
        assertEquals(List.of(), PublicOutputSchema.undeclaredOperations(PublicOutputSchema.Channel.MCP, names));
        assertTrue(names.containsAll(List.of("index_project", "inspect_index", "check_index_freshness")));
        for (String name : names) {
            assertFalse(name.contains("remove") || name.contains("add") || name.contains("register")
                    || name.contains("delete"), name);
        }
    }

    @Test
    void indexToolsMatchThePublicContract() throws Exception {
        Map<?, ?> index = call("index_project", Map.of("project", "first"));
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Index.class, index, List.of()));
        assertEquals(0, ((Map<?, ?>) index.get("report")).get("changedFiles"));
        Map<?, ?> rebuilt = call("index_project", Map.of("project", "first", "rebuild", true));
        assertEquals(1, ((Map<?, ?>) rebuilt.get("report")).get("changedFiles"));
        Map<?, ?> statistics = call("inspect_index", Map.of("project", "first"));
        assertEquals(List.of(),
                PublicOutputSchema.divergences(PublicOutput.IndexStatistics.class, statistics, List.of()));
        assertEquals("{java=1}", statistics.get("filesByLanguage").toString());
        Map<?, ?> freshness = call("check_index_freshness", Map.of("project", "first"));
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Freshness.class, freshness, List.of()));
    }

    @Test
    void anUnreadableFileIsReportedWithTheSharedDiagnostic() throws Exception {
        Path root = Files.createDirectories(temporary.resolve("unreadable"));
        Path file = Files.writeString(root.resolve("dump.data"), "x");
        application.registerProject(root, "unreadable");
        try (var denied = deny(file)) {
            Map<?, ?> payload = call("index_project", Map.of("project", "unreadable"));

            assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Index.class, payload, List.of()));
            assertTrue(((List<?>) ((Map<?, ?>) payload.get("report")).get("diagnostics"))
                    .contains("INDEX_ENTRY_UNREADABLE: entrée ignorée, accès refusé : dump.data"), payload.toString());
        }
    }

    /** Fichier que le compte de test ne peut plus ouvrir : aucun droit sous POSIX, ouverture exclusive sous Windows. */
    private static java.io.Closeable deny(Path file) throws java.io.IOException {
        if (Files.getFileStore(file).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(file, java.util.Set.of());
            // Un compte privilégié lit malgré tout : la CLI, elle, exige ce refus en CI.
            org.junit.jupiter.api.Assumptions.assumeFalse(Files.isReadable(file), "le compte de test lit un fichier sans droits");
            return () -> Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        }
        return FileChannel.open(file, StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_READ);
    }

    @Test
    void externalSymbolSignaturesAreRedactedBySymbolAndSearchTools() throws Exception {
        String token = "ghp_" + "c".repeat(36);
        var project = application.listProjects().stream()
                .filter(candidate -> candidate.name().equals("first")).findFirst().orElseThrow();
        Map<String, Object> symbol = new java.util.LinkedHashMap<>();
        symbol.put("id", "order-service");
        symbol.put("symbolKey", "demo.OrderService");
        symbol.put("filePath", "src/main/java/demo/OrderService.java");
        symbol.put("kind", "CLASS");
        symbol.put("name", "OrderService");
        symbol.put("qualifiedName", "demo.OrderService");
        symbol.put("signature", "OrderService TOKEN = \"" + token + "\" password = \"hunter2-minos-secret\"");
        symbol.put("language", "java");
        symbol.put("startLine", 3);
        symbol.put("endLine", 7);
        symbol.put("resolutionStatus", "RESOLVED");
        symbol.put("identityQuality", "CANONICAL");
        symbol.put("generated", false);
        Map<String, Object> document = new java.util.LinkedHashMap<>();
        document.put("contractVersion", "1");
        document.put("producer", "MINOS");
        document.put("project", Map.of("id", "minos-project", "name", "first",
                "rootPath", project.rootPath().toRealPath().toString(), "snapshotId", "parity"));
        document.put("symbols", List.of(symbol));
        document.put("relations", List.of());
        document.put("limitations", List.of());
        application.importMinos(project.id(), JSON.writeValueAsString(document));
        assertTrue(text(invoke("find_symbol", Map.of("project", "first", "query", "OrderService")))
                .contains("OrderService TOKEN = \\\"[REDACTED]\\\""));

        for (var output : List.of(
                text(invoke("find_symbol", Map.of("project", "first", "query", "OrderService"))),
                text(invoke("search_code", Map.of("project", "first", "query", "OrderService", "explain", true))))) {
            assertFalse(output.contains(token), output);
            assertFalse(output.contains("hunter2-minos-secret"), output);
        }
    }

    @Test
    void listProjectsMatchesThePublicContract() throws Exception {
        String json = text(invoke("list_projects", Map.of()));
        for (Object project : JSON.readValue(json, List.class)) {
            assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Project.class, project, List.of()));
        }
    }

    private Map<?, ?> call(String tool, Map<String, Object> arguments) throws Exception {
        return JSON.readValue(text(invoke(tool, arguments)), Map.class);
    }

    private McpSchema.CallToolResult invoke(String tool, Map<String, Object> arguments) {
        McpServerFeatures.SyncToolSpecification specification = tools.specifications().stream()
                .filter(spec -> spec.tool().name().equals(tool))
                .findFirst()
                .orElseThrow();
        McpSchema.CallToolResult result = specification.callHandler()
                .apply(null, new McpSchema.CallToolRequest(tool, arguments));
        org.junit.jupiter.api.Assertions.assertNotEquals(Boolean.TRUE, result.isError(), () -> text(result));
        return result;
    }

    private static String text(McpSchema.CallToolResult result) {
        return ((McpSchema.TextContent) result.content().getFirst()).text();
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
}
