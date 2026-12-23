package com.nexus.api;

import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import com.nexus.search.semantic.SemanticSearchConfiguration;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Capacité OpenSpec {@code operational-logging} : la sonde de disponibilité REST qui échoue répond
 * {@code DOWN} et journalise l'exception.
 */
class NexusReadinessCheckTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void failingReadinessReportsDownAndLogsTheException() throws Exception {
        // Le chargeur de classes des tests de ce module ne découvre pas le pilote JDBC transitif.
        // Ce chargement explicite reste valide : le pilote est enregistré par le chargeur applicatif,
        // et `quarkus.class-loading.parent-first-artifacts` (application.properties de test) donne la
        // même classe de pilote au QuarkusClassLoader, quel que soit l'ordre d'exécution des classes.
        Class.forName("org.sqlite.JDBC");
        RuntimeException failure = new IllegalStateException("Lecture impossible : C:\\private\\nexus.db");
        try (NexusApplication application = NexusApplication.createLongLived(
                new NexusPaths(temporaryDirectory.resolve("nexus-home")),
                SemanticSearchConfiguration.disabled());
                InternalErrorLoggingTest.LogCapture capture =
                        InternalErrorLoggingTest.LogCapture.attach(NexusReadinessCheck.class.getName())) {
            NexusApiApplicationService service = new NexusApiApplicationService(new SimpleMeterRegistry(), application) {
                @Override
                public NexusApplication.ReadinessSnapshot readiness() {
                    throw failure;
                }
            };
            NexusReadinessCheck check = new NexusReadinessCheck(service);

            HealthCheckResponse response = check.call();
            // Sonde périodique (HEALTHCHECK) : les appels suivants pendant la même panne ne journalisent rien.
            check.call();
            check.call();

            assertEquals(HealthCheckResponse.Status.DOWN, response.getStatus());
            assertEquals("IllegalStateException", response.getData().orElseThrow().get("error"));
            List<LogRecord> records = capture.records();
            assertEquals(1, records.size());
            assertEquals(Level.WARNING, records.getFirst().getLevel());
            assertEquals(failure.toString(), records.getFirst().getThrown().toString());
        }
    }

    @Test
    void theRecoveryIsLoggedOnceAndANewFailureIsLoggedAgain() throws Exception {
        // Ce chargement explicite reste valide : le pilote est enregistré par le chargeur applicatif,
        // et `quarkus.class-loading.parent-first-artifacts` (application.properties de test) donne la
        // même classe de pilote au QuarkusClassLoader, quel que soit l'ordre d'exécution des classes.
        Class.forName("org.sqlite.JDBC");
        java.util.concurrent.atomic.AtomicReference<RuntimeException> failure =
                new java.util.concurrent.atomic.AtomicReference<>(new IllegalStateException("panne"));
        try (NexusApplication application = NexusApplication.createLongLived(
                new NexusPaths(temporaryDirectory.resolve("nexus-home-recovery")),
                SemanticSearchConfiguration.disabled());
                InternalErrorLoggingTest.LogCapture capture =
                        InternalErrorLoggingTest.LogCapture.attach(NexusReadinessCheck.class.getName())) {
            NexusApiApplicationService service = new NexusApiApplicationService(new SimpleMeterRegistry(), application) {
                @Override
                public NexusApplication.ReadinessSnapshot readiness() {
                    RuntimeException current = failure.get();
                    if (current != null) {
                        throw current;
                    }
                    return super.readiness();
                }
            };
            NexusReadinessCheck check = new NexusReadinessCheck(service);

            check.call();
            check.call();
            assertEquals(1, capture.records().size());

            failure.set(null);
            assertEquals(HealthCheckResponse.Status.UP, check.call().getStatus());
            check.call();
            assertEquals(2, capture.records().size());
            assertEquals(Level.INFO, capture.records().get(1).getLevel());

            failure.set(new IllegalStateException("nouvelle panne"));
            check.call();
            check.call();
            assertEquals(3, capture.records().size());
            assertEquals(Level.WARNING, capture.records().get(2).getLevel());
        }
    }
}
