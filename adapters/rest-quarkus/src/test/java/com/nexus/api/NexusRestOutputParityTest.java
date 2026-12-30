package com.nexus.api;

import tools.jackson.databind.ObjectMapper;
import com.nexus.exposure.PublicOutput;
import com.nexus.exposure.PublicOutputSchema;
import com.sun.nio.file.ExtendedOpenOption;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Parité des endpoints REST avec le contrat de {@link PublicOutputSchema}, sur la même fixture que
 * {@code CliOutputParityTest} et {@code NexusMcpOutputParityTest}. REST n'a aucune clé d'enveloppe.
 */
@QuarkusTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NexusRestOutputParityTest {

    private static final ObjectMapper JSON = new tools.jackson.databind.json.JsonMapper();
    private static final String QUERY = "OrderService process order";

    @TempDir
    static Path classDirectory;

    private final List<String> projectIds = new ArrayList<>();

    @jakarta.inject.Inject
    ObjectMapper objectMapper;

    /** Initialisation paresseuse : le port RestAssured n'est fixé qu'avant chaque test Quarkus. */
    @BeforeEach
    void indexFixtureOnce() throws Exception {
        if (!projectIds.isEmpty()) {
            return;
        }
        for (String name : List.of("first", "second")) {
            Path root = Files.createDirectories(classDirectory.resolve(name).resolve("src/main/java/demo"));
            Files.writeString(root.resolve("OrderService.java"), """
                    package demo;

                    public class OrderService {
                        public String process(String order) {
                            return order;
                        }
                    }
                    """);
            String id = given().contentType(ContentType.JSON)
                    .body(Map.of("rootPath", classDirectory.resolve(name).toString(),
                            "name", "parity-" + name + "-" + UUID.randomUUID()))
                    .when().post("/api/v1/projects")
                    .then().statusCode(201).extract().path("id");
            given().when().post("/api/v1/projects/{projectId}/index", id).then().statusCode(200);
            projectIds.add(id);
        }
    }

    @Test
    void searchMatchesThePublicContract() throws Exception {
        Map<?, ?> payload = post("/api/v1/projects/" + projectIds.getFirst() + "/explain/search", Map.of("query", QUERY));
        assertFalse(((List<?>) payload.get("results")).isEmpty());
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Search.class, payload, List.of()));
    }

    @Test
    void federatedSearchMatchesThePublicContract() throws Exception {
        Map<?, ?> payload = post("/api/v1/federated/search",
                Map.of("projectIds", projectIds, "query", QUERY, "explain", true));
        assertFalse(((List<?>) payload.get("results")).isEmpty());
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.FederatedSearch.class, payload, List.of()));
    }

    @Test
    void contextMatchesThePublicContract() throws Exception {
        Map<?, ?> payload = post("/api/v1/projects/" + projectIds.getFirst() + "/explain/context", Map.of("query", QUERY));
        assertFalse(((List<?>) payload.get("items")).isEmpty());
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Context.class, payload, List.of()));
    }

    @Test
    void aRenamedContextMetadataKeyIsReportedByTheContract() throws Exception {
        Map<?, ?> payload = post("/api/v1/projects/" + projectIds.getFirst() + "/explain/context", Map.of("query", QUERY));
        assertEquals(1, PublicOutputSchema.divergences(
                PublicOutput.Context.class, withRenamedMetadataKey(payload, "rankedCandidates"), List.of()).size());
        Map<?, ?> federated = post("/api/v1/federated/context",
                Map.of("projectIds", projectIds, "query", QUERY, "explain", true));
        assertEquals(1, PublicOutputSchema.divergences(
                PublicOutput.FederatedContext.class, withRenamedMetadataKey(federated, "refillItems"), List.of()).size());
    }

    @Test
    void contextItemsCarryTheirProvenanceAndTheContractReportsAMissingMarker() throws Exception {
        Map<?, ?> payload = post("/api/v1/projects/" + projectIds.getFirst() + "/explain/context", Map.of("query", QUERY));
        assertProvenance((List<?>) payload.get("items"));
        assertEquals(1, PublicOutputSchema.divergences(PublicOutput.Context.class, withoutTrust(payload), List.of()).size());
        Map<?, ?> federated = post("/api/v1/federated/context",
                Map.of("projectIds", projectIds, "query", QUERY, "explain", true));
        for (Object entry : (List<?>) federated.get("items")) {
            assertProvenance(List.of(((Map<?, ?>) entry).get("item")));
        }
    }

    @Test
    void federatedContextMatchesThePublicContract() throws Exception {
        Map<?, ?> payload = post("/api/v1/federated/context",
                Map.of("projectIds", projectIds, "query", QUERY, "explain", true));
        assertFalse(((List<?>) payload.get("items")).isEmpty());
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.FederatedContext.class, payload, List.of()));
    }

    /** La CLI et MCP comparent la même paire de documents et rendent le même texte. */
    @Test
    void contextComparisonGivesTheReferenceAnswerSharedByTheThreeChannels() throws Exception {
        Path references = Path.of("../../core/src/test/resources/exposure");
        String body = "{\"before\":" + Files.readString(references.resolve("comparison-before.json"))
                + ",\"after\":" + Files.readString(references.resolve("comparison-after.json")) + "}";

        String answer = given().contentType(ContentType.JSON).body(body).when().post("/api/v1/context/compare")
                .then().statusCode(200).extract().asString();

        assertEquals(Files.readString(references.resolve("comparison.json")).strip(), answer);
        assertEquals(List.of(), PublicOutputSchema.divergences(
                PublicOutput.ContextComparison.class, JSON.readValue(answer, Map.class), List.of()));
    }

    @Test
    void aContextProducedByRestIsAcceptedByTheComparison() throws Exception {
        Map<?, ?> context = post("/api/v1/projects/" + projectIds.getFirst() + "/explain/context", Map.of("query", QUERY));

        Map<?, ?> comparison = post("/api/v1/context/compare", Map.of("before", context, "after", context));

        assertEquals(false, comparison.get("changed"));
        assertEquals(0, ((Map<?, ?>) comparison.get("before")).get("unknownFields"));
    }

    @Test
    void indexAndProjectMatchThePublicContract() throws Exception {
        String index = given().when().post("/api/v1/projects/{projectId}/index", projectIds.getFirst())
                .then().statusCode(200).extract().asString();
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Index.class,
                JSON.readValue(index, Map.class), List.of()));
        String project = given().when().get("/api/v1/projects/{projectId}", projectIds.getFirst())
                .then().statusCode(200).extract().asString();
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Project.class,
                JSON.readValue(project, Map.class), List.of()));
    }

    @Test
    void anUnreadableFileIsReportedWithTheSharedDiagnostic() throws Exception {
        Path root = Files.createDirectories(classDirectory.resolve("unreadable"));
        Path file = Files.writeString(root.resolve("dump.data"), "x");
        String id = given().contentType(ContentType.JSON)
                .body(Map.of("rootPath", root.toString(), "name", "unreadable-" + UUID.randomUUID()))
                .when().post("/api/v1/projects")
                .then().statusCode(201).extract().path("id");
        try (var denied = deny(file)) {
            Map<?, ?> payload = JSON.readValue(given().when().post("/api/v1/projects/{projectId}/index", id)
                    .then().statusCode(200).extract().asString(), Map.class);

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
    void indexStatisticsGiveTheNumberOfFilesByLanguage() throws Exception {
        Path root = Files.createDirectories(classDirectory.resolve("polyglot"));
        Files.writeString(root.resolve("ci.yml"), "name: ci\n");
        Files.writeString(root.resolve("release"), "#!/usr/bin/env bash\necho ok\n");
        Files.writeString(root.resolve("App.java"), "class App {}\n");
        Files.writeString(root.resolve("Main.java"), "class Main {}\n");
        String id = given().contentType(ContentType.JSON)
                .body(Map.of("rootPath", root.toString(), "name", "polyglot-" + UUID.randomUUID()))
                .when().post("/api/v1/projects")
                .then().statusCode(201).extract().path("id");
        given().when().get("/api/v1/projects/{projectId}/index", id).then().statusCode(409);
        given().when().post("/api/v1/projects/{projectId}/index", id).then().statusCode(200);

        String json = given().when().get("/api/v1/projects/{projectId}/index", id)
                .then().statusCode(200).extract().asString();

        Map<?, ?> statistics = JSON.readValue(json, Map.class);
        assertEquals(List.of(),
                PublicOutputSchema.divergences(PublicOutput.IndexStatistics.class, statistics, List.of()));
        assertEquals(4, statistics.get("files"));
        assertEquals("{java=2, shell=1, yaml=1}", statistics.get("filesByLanguage").toString());
    }

    @Test
    void searchResponseRedactsExternalSymbolSignatures() throws Exception {
        String token = "ghp_" + "d".repeat(36);
        Path root = classDirectory.resolve("first");
        var project = new com.nexus.project.ProjectDescriptor(UUID.randomUUID(), "redaction", root,
                com.nexus.project.ProjectSourceType.LOCAL, java.util.Set.of(), java.util.Set.of(), null,
                com.nexus.project.IndexStatus.READY);
        var symbol = new com.nexus.index.CodeSymbol(com.nexus.index.SymbolKind.TYPE, "TOKEN",
                "demo.TOKEN password = \"hunter2-rest-secret\"", "String TOKEN = \"" + token + "\"", 1, 1, "scip");
        var ranked = new com.nexus.ranking.RankedCandidate(new com.nexus.search.candidate.SearchCandidate(
                "symbol:src/main/java/demo/OrderService.java:demo.TOKEN", com.nexus.search.candidate.CandidateType.SYMBOL,
                root.resolve("src/main/java/demo/OrderService.java"), symbol, "TOKEN", Map.of()),
                1.0d, Map.of("symbol", 1.0d), List.of());
        String json = objectMapper.writeValueAsString(ApiMapper.search(
                new com.nexus.application.NexusApplication.SearchOperation(project, "TOKEN", 5, true, 0, List.of(ranked))));

        assertFalse(json.contains(token), json);
        assertFalse(json.contains("hunter2-rest-secret"), json);
    }

    private static Map<?, ?> post(String path, Map<String, Object> body) throws Exception {
        String json = given().contentType(ContentType.JSON).body(body)
                .when().post(path)
                .then().statusCode(200).extract().asString();
        return JSON.readValue(json, Map.class);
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
