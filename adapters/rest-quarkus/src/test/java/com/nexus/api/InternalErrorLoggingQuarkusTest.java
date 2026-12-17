package com.nexus.api;

import com.nexus.api.InternalErrorLoggingTest.LogCapture;
import com.nexus.application.NexusApplication;
import com.nexus.project.ProjectDescriptor;
import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.enterprise.inject.Alternative;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.LogRecord;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bout en bout : une 500 produite par le conteneur Quarkus atteint le journal de l'application,
 * avec l'identifiant renvoyé au client (capacité OpenSpec {@code operational-logging}).
 */
@QuarkusTest
@TestProfile(InternalErrorLoggingQuarkusTest.FailingServiceProfile.class)
class InternalErrorLoggingQuarkusTest {

    private static final String PRIVATE_PATH = "C:\\private\\workspace\\secret.txt";

    @Test
    void internalStateFailureReachesTheQuarkusLogWithTheReturnedCorrelationId() {
        try (LogCapture capture = LogCapture.attach("com.nexus.application.InternalFailureTrace")) {
            String body = given()
                    .when()
                    .get("/api/v1/projects")
                    .then()
                    .statusCode(500)
                    .extract()
                    .asString();

            assertReturnedIdentifierIsLogged(capture, body, "internal_state_error");
        }
    }

    @Test
    void ioFailureReachesTheQuarkusLogWithTheReturnedCorrelationId() {
        try (LogCapture capture = LogCapture.attach("com.nexus.application.InternalFailureTrace")) {
            String body = given()
                    .when()
                    .post("/api/v1/projects/{id}/index", UUID.randomUUID())
                    .then()
                    .statusCode(500)
                    .extract()
                    .asString();

            assertReturnedIdentifierIsLogged(capture, body, "io_error");
        }
    }

    private static void assertReturnedIdentifierIsLogged(LogCapture capture, String body, String code) {
        String correlationId = InternalErrorLoggingTest.correlationId(parse(body));
        assertFalse(body.contains(PRIVATE_PATH));
        assertFalse(body.contains("stackTrace"));
        List<LogRecord> records = capture.records();
        assertEquals(1, records.size());
        LogRecord record = records.getFirst();
        assertTrue(record.getMessage().contains(correlationId));
        assertTrue(record.getMessage().contains(code));
        assertTrue(record.getThrown().getMessage().contains(PRIVATE_PATH));
    }

    private static com.fasterxml.jackson.databind.JsonNode parse(String body) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readTree(body);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static final class FailingServiceProfile implements QuarkusTestProfile {
        @Override
        public Set<Class<?>> getEnabledAlternatives() {
            return Set.of(FailingApiService.class);
        }
    }

    /** Service de test dont les lectures échouent ; actif uniquement avec {@link FailingServiceProfile} ; singleton, donc sans mandataire
     * (le service de base n'a pas de constructeur sans argument). */
    @Alternative
    @Singleton
    public static class FailingApiService extends NexusApiApplicationService {

        @Inject
        public FailingApiService(MeterRegistry meterRegistry) {
            super(meterRegistry);
        }

        @Override
        public List<ProjectDescriptor> listProjects() {
            throw new IllegalStateException(PRIVATE_PATH);
        }

        @Override
        public NexusApplication.IndexOperation index(UUID projectId, boolean rebuild, boolean deepJava)
                throws IOException {
            throw new IOException(PRIVATE_PATH);
        }
    }
}
