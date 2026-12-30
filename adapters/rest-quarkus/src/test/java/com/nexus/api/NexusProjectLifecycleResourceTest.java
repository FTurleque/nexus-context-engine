package com.nexus.api;

import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import com.nexus.config.ResultLimitPolicy;
import com.nexus.exposure.PublicOutput;
import com.nexus.exposure.PublicOutputSchema;
import com.nexus.index.IndexingCapacityExceededException;
import com.nexus.index.lock.ProjectIndexLockManager;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import jakarta.ws.rs.HttpMethod;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Endpoints symbols, usages, freshness et DELETE d'un projet : contrat, limites, erreurs et non-fuite. */
@QuarkusTest
class NexusProjectLifecycleResourceTest {

    private static final String PROJECT = "/api/v1/projects/{projectId}";
    private static final ObjectMapper JSON = new JsonMapper();

    @TempDir
    Path temporary;

    private Path root;
    private Path source;
    private String projectId;

    @BeforeEach
    void registerProject() throws Exception {
        root = temporary.resolve("lifecycle-root");
        source = Files.createDirectories(root.resolve("src/main/java/demo")).resolve("OrderService.java");
        Files.writeString(source, """
                package demo;

                import java.util.List;

                public class OrderService {
                    public List<String> process(String order) {
                        return List.of(order);
                    }
                }
                """);
        projectId = given().contentType(ContentType.JSON)
                .body(Map.of("rootPath", root.toString(), "name", "lifecycle-" + UUID.randomUUID()))
                .when().post("/api/v1/projects")
                .then().statusCode(201).extract().path("id");
    }

    @Test
    void symbolsMatchThePublicContract() throws Exception {
        index();
        String body = post("symbols", Map.of("query", "OrderService", "limit", 5)).then().statusCode(200)
                .extract().asString();

        Map<?, ?> payload = JSON.readValue(body, Map.class);
        assertFalse(((List<?>) payload.get("symbols")).isEmpty());
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.SymbolSearch.class, payload, List.of()));
        assertNoLeak(body);
    }

    @Test
    void usagesMatchThePublicContract() throws Exception {
        index();
        String body = post("usages", Map.of("symbol", "java.util.List")).then().statusCode(200).extract().asString();

        Map<?, ?> payload = JSON.readValue(body, Map.class);
        assertFalse(((List<?>) payload.get("relations")).isEmpty(), body);
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Usages.class, payload, List.of()));
        assertNoLeak(body);
    }

    @Test
    void usagesReturnTenRelationsByDefault() throws Exception {
        for (int index = 1; index <= 12; index++) {
            Files.writeString(source.resolveSibling("Importer" + index + ".java"),
                    "package demo;\n\nimport java.util.List;\n\nclass Importer" + index + " { }\n");
        }
        index();

        post("usages", Map.of("symbol", "java.util.List")).then().statusCode(200)
                .body("relations.size()", equalTo(10));
        post("usages", Map.of("symbol", "java.util.List", "limit", 20)).then().statusCode(200)
                .body("relations.size()", greaterThan(10));
    }

    /** CLI et MCP vérifient la même égalité : la liste ordonnée du cœur est donc commune aux trois canaux. */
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
        index();
        List<String> expected;
        try (NexusApplication core = NexusApplication.create(home())) {
            expected = core.findSymbols(UUID.fromString(projectId), "OrderService", 10).stream()
                    .map(symbol -> symbol.relativePath() + " " + symbol.symbol().qualifiedName()).toList();
        }

        List<Map<String, Object>> symbols = post("symbols", Map.of("query", "OrderService")).then()
                .statusCode(200).extract().path("symbols");

        assertTrue(expected.size() >= 3, expected.toString());
        assertEquals(expected, symbols.stream()
                .map(symbol -> symbol.get("path") + " " + ((Map<?, ?>) symbol.get("symbol")).get("qualifiedName"))
                .toList());
    }

    /** Le verrou exclusif tenu bloque la première vérification : la seconde est refusée sans attendre. */
    @Test
    void aSecondFreshnessCheckOfTheSameProjectIsRefusedAsBusy() throws Exception {
        index();
        CompletableFuture<Response> one;
        CompletableFuture<Response> other;
        Response refused;
        try (ProjectIndexLockManager.LockHandle ignored =
                ProjectIndexLockManager.fileBacked(home()).acquire(UUID.fromString(projectId))) {
            one = CompletableFuture.supplyAsync(this::freshness);
            other = CompletableFuture.supplyAsync(this::freshness);
            refused = (Response) CompletableFuture.anyOf(one, other).get(60, TimeUnit.SECONDS);
        }

        refused.then().statusCode(503).header("Retry-After", equalTo("1"))
                .body("error", equalTo("indexing_busy"))
                .body("message", equalTo(IndexingCapacityExceededException.PUBLIC_MESSAGE));
        assertEquals(List.of(200, 503), Stream.of(
                one.get(60, TimeUnit.SECONDS).statusCode(), other.get(60, TimeUnit.SECONDS).statusCode())
                .sorted().toList());
        assertEquals(200, freshness().statusCode());
    }

    private Response freshness() {
        return given().when().get(PROJECT + "/freshness", projectId);
    }

    @Test
    void symbolAndUsageBoundsAreThoseOfSearch() {
        index();
        int maximum = ResultLimitPolicy.MAX_RESULT_LIMIT;
        String refusal = post("search", Map.of("query", "x", "limit", maximum + 1)).then().statusCode(400)
                .extract().path("message");
        String blank = post("search", Map.of("query", " ")).then().statusCode(400).extract().path("message");
        for (Map.Entry<String, String> operation : Map.of("symbols", "query", "usages", "symbol").entrySet()) {
            String path = operation.getKey();
            String field = operation.getValue();
            post(path, Map.of(field, "x", "limit", maximum)).then().statusCode(200);
            post(path, Map.of(field, "x", "limit", maximum + 1)).then().statusCode(400)
                    .body("error", equalTo("bad_request")).body("message", equalTo(refusal));
            post(path, Map.of(field, " ")).then().statusCode(400).body("message", equalTo(blank));
            given().contentType(ContentType.JSON).when().post(PROJECT + "/" + path, projectId)
                    .then().statusCode(400).body("error", equalTo("bad_request"));
        }
    }

    @Test
    void freshnessCountsTheChangesWithoutNamingAFile() throws Exception {
        index();
        given().when().get(PROJECT + "/freshness", projectId).then().statusCode(200).body("stale", equalTo(false));

        Files.writeString(source, "package demo; class OrderService { int changed; }");
        Files.writeString(root.resolve("Added.java"), "class Added {}");
        String body = given().when().get(PROJECT + "/freshness", projectId).then().statusCode(200)
                .body("stale", equalTo(true)).body("changedFiles", equalTo(1)).body("addedFiles", equalTo(1))
                .body("removedFiles", equalTo(0)).extract().asString();

        assertEquals(List.of(), PublicOutputSchema.divergences(
                PublicOutput.Freshness.class, JSON.readValue(body, Map.class), List.of()));
        assertFalse(body.contains(".java"), body);
        assertNoLeak(body);
    }

    @Test
    void indexedReadsOfANotReadyProjectAreRefused() {
        for (Response response : List.of(
                given().when().get(PROJECT + "/freshness", projectId),
                post("symbols", Map.of("query", "x")),
                post("usages", Map.of("symbol", "x")))) {
            response.then().statusCode(409).body("error", equalTo("project_not_ready"));
        }
    }

    @Test
    void deleteRemovesTheProjectAndKeepsItsFiles() throws Exception {
        index();
        String before = Files.readString(source);

        assertEquals("", given().when().delete(PROJECT, projectId).then().statusCode(204).extract().asString());

        assertEquals(before, Files.readString(source));
        given().when().get(PROJECT, projectId).then().statusCode(400);
        given().when().delete(PROJECT, projectId).then().statusCode(400).body("error", equalTo("bad_request"));
        assertFalse(Files.exists(home().projectIndexDirectory(UUID.fromString(projectId))));
    }

    @Test
    void deleteIsRefusedWhileAnIndexMutationHoldsTheProject() throws Exception {
        index();
        ProjectIndexLockManager owner = ProjectIndexLockManager.fileBacked(home());
        try (ProjectIndexLockManager.LockHandle ignored = owner.acquire(UUID.fromString(projectId))) {
            given().when().delete(PROJECT, projectId).then().statusCode(409)
                    .header("Retry-After", equalTo("1")).body("error", equalTo("project_index_busy"));
        }
        given().when().get(PROJECT, projectId).then().statusCode(200).body("indexStatus", equalTo("READY"));
    }

    @Test
    void deleteWithoutTheConfiguredTokenIsUnauthorizedAndChangesNothing() {
        String previous = System.getProperty(NexusRestSecurity.TOKEN_PROPERTY);
        System.setProperty(NexusRestSecurity.TOKEN_PROPERTY, NexusRestLoopbackTransportTokenTest.STRONG_TOKEN);
        try {
            given().when().delete(PROJECT, projectId).then().statusCode(401);
        } finally {
            if (previous == null) {
                System.clearProperty(NexusRestSecurity.TOKEN_PROPERTY);
            } else {
                System.setProperty(NexusRestSecurity.TOKEN_PROPERTY, previous);
            }
        }
        given().when().get(PROJECT, projectId).then().statusCode(200);
    }

    @Test
    void theEndpointsAreExactlyTheDeclaredOperations() {
        List<String> endpoints = new ArrayList<>();
        for (Class<?> resource : List.of(NexusResource.class, FederatedResource.class,
                ContextComparisonResource.class)) {
            String base = resource.getAnnotation(jakarta.ws.rs.Path.class).value();
            for (Method method : resource.getDeclaredMethods()) {
                jakarta.ws.rs.Path path = method.getAnnotation(jakarta.ws.rs.Path.class);
                for (Annotation annotation : method.getAnnotations()) {
                    HttpMethod verb = annotation.annotationType().getAnnotation(HttpMethod.class);
                    if (verb != null) {
                        endpoints.add(verb.value() + " " + base + (path == null ? "" : path.value()));
                    }
                }
            }
        }

        assertTrue(endpoints.contains("DELETE " + PROJECT), endpoints.toString());
        assertEquals(List.of(),
                PublicOutputSchema.undeclaredOperations(PublicOutputSchema.Channel.REST, endpoints));
    }

    private void index() {
        given().when().post(PROJECT + "/index", projectId).then().statusCode(200);
    }

    private Response post(String operation, Map<String, Object> body) {
        return given().contentType(ContentType.JSON).body(body).when().post(PROJECT + "/" + operation, projectId);
    }

    /** Home isolée par Surefire ({@code nexus.home} sous {@code target/}). */
    private static NexusPaths home() {
        return new NexusPaths(Path.of(System.getProperty(NexusPaths.HOME_PROPERTY)));
    }

    private void assertNoLeak(String body) {
        assertFalse(body.contains("lifecycle-root"), body);
        assertFalse(body.contains("com.nexus."), body);
    }
}
