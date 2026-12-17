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
import static org.junit.jupiter.api.Assertions.assertSame;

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
        Class.forName("org.sqlite.JDBC");
        RuntimeException failure = new IllegalStateException("Lecture impossible : C:\\private\\nexus.db");
        try (NexusApplication application = NexusApplication.createLongLived(
                new NexusPaths(temporaryDirectory.resolve("nexus-home")),
                SemanticSearchConfiguration.disabled());
                InternalErrorLoggingTest.LogCapture capture =
                        InternalErrorLoggingTest.LogCapture.attach(NexusReadinessCheck.class.getName())) {
            NexusReadinessCheck check = new NexusReadinessCheck();
            check.service = new NexusApiApplicationService(new SimpleMeterRegistry(), application) {
                @Override
                public NexusApplication.ReadinessSnapshot readiness() {
                    throw failure;
                }
            };

            HealthCheckResponse response = check.call();

            assertEquals(HealthCheckResponse.Status.DOWN, response.getStatus());
            assertEquals("IllegalStateException", response.getData().orElseThrow().get("error"));
            List<LogRecord> records = capture.records();
            assertEquals(1, records.size());
            assertEquals(Level.WARNING, records.getFirst().getLevel());
            assertSame(failure, records.getFirst().getThrown());
        }
    }
}
