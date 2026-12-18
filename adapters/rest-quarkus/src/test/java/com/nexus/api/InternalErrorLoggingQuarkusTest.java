package com.nexus.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.api.InternalErrorLoggingTest.LogCapture;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.LogRecord;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bout en bout : une 500 produite dans le conteneur Quarkus atteint le journal de l'application, avec
 * l'identifiant renvoyé au client (capacité OpenSpec {@code operational-logging}). La panne est réelle :
 * la racine d'un projet enregistré disparaît avant son indexation. Le test ne change pas la configuration
 * Quarkus (pas de profil) : un second démarrage de l'application dans la JVM de test perd le pilote JDBC
 * SQLite (« No suitable driver »).
 */
@QuarkusTest
class InternalErrorLoggingQuarkusTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void anInternalFailureReachesTheQuarkusLogWithTheReturnedCorrelationId() throws Exception {
        Path root = Files.createDirectories(temporaryDirectory.resolve("vanishing-" + UUID.randomUUID()));
        Files.writeString(root.resolve("README.md"), "# disparait\n");
        String projectId = given()
                .contentType(ContentType.JSON)
                .body(Map.of("rootPath", root.toString(), "name", "vanishing-" + UUID.randomUUID()))
                .when()
                .post("/api/v1/projects")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
        Files.delete(root.resolve("README.md"));
        Files.delete(root);

        try (LogCapture capture = LogCapture.attach("com.nexus.application.InternalFailureTrace")) {
            String body = given()
                    .when()
                    .post("/api/v1/projects/{id}/index", projectId)
                    .then()
                    .statusCode(500)
                    .extract()
                    .asString();

            JsonNode json = parse(body);
            assertEquals("io_error", json.path("error").asText());
            String correlationId = InternalErrorLoggingTest.correlationId(json);
            assertFalse(body.contains(temporaryDirectory.toString()), body);
            assertFalse(body.contains("stackTrace"), body);
            List<LogRecord> records = capture.records();
            assertEquals(1, records.size());
            assertTrue(records.getFirst().getMessage().contains(correlationId));
            assertTrue(records.getFirst().getMessage().contains("io_error"));
            assertTrue(records.getFirst().getThrown().getMessage().startsWith("java."),
                    records.getFirst().getThrown().getMessage());
            assertTrue(records.getFirst().getThrown().getStackTrace().length > 0);
        }
    }

    @Test
    void aMissingProjectRootIsABadRequestWithoutAnyErrorLogRecord() {
        String missing = temporaryDirectory.resolve("absent-" + UUID.randomUUID()).toString();

        try (LogCapture capture = LogCapture.attach("com.nexus.application.InternalFailureTrace")) {
            String body = given()
                    .contentType(ContentType.JSON)
                    .body(Map.of("rootPath", missing, "name", "absent"))
                    .when()
                    .post("/api/v1/projects")
                    .then()
                    .statusCode(400)
                    .extract()
                    .asString();

            assertEquals("bad_request", parse(body).path("error").asText());
            assertFalse(body.contains(missing), body);
            assertTrue(capture.records().isEmpty(), () -> "journal inattendu : " + capture.records());
        }
    }

    @Test
    void aProjectRootThatIsAFileIsABadRequestWithoutAnyErrorLogRecord() throws IOException {
        Path file = Files.writeString(temporaryDirectory.resolve("fichier-" + UUID.randomUUID() + ".txt"), "pas un dossier\n");

        try (LogCapture capture = LogCapture.attach("com.nexus.application.InternalFailureTrace")) {
            String body = given()
                    .contentType(ContentType.JSON)
                    .body(Map.of("rootPath", file.toString(), "name", "fichier"))
                    .when()
                    .post("/api/v1/projects")
                    .then()
                    .statusCode(400)
                    .extract()
                    .asString();

            assertEquals("bad_request", parse(body).path("error").asText());
            assertFalse(body.contains(file.toString()), body);
            assertTrue(capture.records().isEmpty(), () -> "journal inattendu : " + capture.records());
        }
    }

    private static JsonNode parse(String body) {
        try {
            return new ObjectMapper().readTree(body);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
