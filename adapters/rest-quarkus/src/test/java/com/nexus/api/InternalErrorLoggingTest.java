package com.nexus.api;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capacité OpenSpec {@code operational-logging} : une erreur interne REST laisse une trace côté
 * serveur et renvoie un identifiant de corrélation ; les erreurs d'utilisation n'en ont pas.
 */
class InternalErrorLoggingTest {

    private static final String TRACE_LOGGER = "com.nexus.application.InternalFailureTrace";
    private static final String PRIVATE_PATH = "C:\\private\\workspace\\secret.txt";
    // Jackson 3 ne lève plus sur un bean vide : FAIL_ON_EMPTY_BEANS évite une assertion d'absence vide.
    private static final ObjectMapper JSON = tools.jackson.databind.json.JsonMapper.builder()
            .enable(tools.jackson.databind.SerializationFeature.FAIL_ON_EMPTY_BEANS).build();

    @Test
    void ioExceptionIsLoggedAtErrorLevelWithItsCorrelationId() {
        IOException failure = new IOException(PRIVATE_PATH);

        try (LogCapture capture = LogCapture.attach(TRACE_LOGGER);
                Response response = new IOExceptionMapper().toResponse(failure)) {
            JsonNode body = body(response);
            assertEquals(500, response.getStatus());
            assertEquals("io_error", body.get("error").asText());
            String correlationId = correlationId(body);

            LogRecord entry = onlyRecord(capture);
            assertEquals(Level.SEVERE, entry.getLevel());
            assertTrue(entry.getMessage().contains(correlationId));
            assertEquals(failure.toString(), entry.getThrown().toString());
        }
    }

    @Test
    void unrecognisedIllegalStateIsLoggedAtErrorLevelWithItsCorrelationId() {
        IllegalStateException failure = new IllegalStateException(PRIVATE_PATH);

        try (LogCapture capture = LogCapture.attach(TRACE_LOGGER);
                Response response = new IllegalStateExceptionMapper().toResponse(failure)) {
            JsonNode body = body(response);
            assertEquals(500, response.getStatus());
            assertEquals("internal_state_error", body.get("error").asText());
            String correlationId = correlationId(body);

            LogRecord entry = onlyRecord(capture);
            assertEquals(Level.SEVERE, entry.getLevel());
            assertTrue(entry.getMessage().contains(correlationId));
            assertEquals(failure.toString(), entry.getThrown().toString());
        }
    }

    @Test
    void lifecycleConflictsKeepTheirBodyAndAreNotLoggedAsErrors() {
        try (LogCapture capture = LogCapture.attach(TRACE_LOGGER)) {
            try (Response notReady = new ProjectNotReadyExceptionMapper().toResponse(
                    new com.nexus.project.ProjectNotReadyException(
                            UUID.randomUUID(), com.nexus.project.IndexStatus.NOT_INDEXED))) {
                JsonNode body = body(notReady);
                assertEquals(409, notReady.getStatus());
                assertEquals("project_not_ready", body.get("error").asText());
                assertFalse(body.has("correlationId"));
            }
            try (Response busy = new ProjectIndexBusyExceptionMapper().toResponse(
                    new com.nexus.index.lock.ProjectIndexBusyException(UUID.randomUUID()))) {
                JsonNode body = body(busy);
                assertEquals(409, busy.getStatus());
                assertEquals("project_index_busy", body.get("error").asText());
                assertFalse(body.has("correlationId"));
            }
            assertTrue(capture.records().isEmpty(), "un conflit de cycle de vie n'est pas une erreur interne");
        }
    }

    @Test
    void invalidRequestHasNoCorrelationIdAndIsNotLogged() {
        try (LogCapture capture = LogCapture.attach(TRACE_LOGGER);
                Response response = new IllegalArgumentExceptionMapper()
                        .toResponse(new IllegalArgumentException(PRIVATE_PATH))) {
            JsonNode body = body(response);
            assertEquals(400, response.getStatus());
            assertFalse(body.has("correlationId"));
            assertTrue(capture.records().isEmpty(), "une erreur d'utilisation n'est pas une erreur interne");
        }
    }

    @Test
    void twoIdenticalErrorsGetTwoDistinctIdentifiersEachFoundInItsOwnRecord() {
        try (LogCapture capture = LogCapture.attach(TRACE_LOGGER)) {
            String first;
            String second;
            try (Response response = new IOExceptionMapper().toResponse(new IOException("même erreur"))) {
                first = correlationId(body(response));
            }
            try (Response response = new IOExceptionMapper().toResponse(new IOException("même erreur"))) {
                second = correlationId(body(response));
            }

            assertNotEquals(first, second);
            List<LogRecord> records = capture.records();
            assertEquals(2, records.size());
            assertTrue(records.get(0).getMessage().contains(first));
            assertFalse(records.get(0).getMessage().contains(second));
            assertTrue(records.get(1).getMessage().contains(second));
            assertFalse(records.get(1).getMessage().contains(first));
        }
    }

    static JsonNode body(Response response) {
        return JSON.valueToTree(response.getEntity());
    }

    static String correlationId(JsonNode body) {
        JsonNode node = body.get("correlationId");
        assertNotNull(node, "correlationId absent de la réponse : " + body);
        String value = node.asText();
        assertFalse(value.isBlank());
        return value;
    }

    private static LogRecord onlyRecord(LogCapture capture) {
        List<LogRecord> records = capture.records();
        assertEquals(1, records.size());
        return records.getFirst();
    }

    /** Capture les enregistrements {@code java.util.logging} d'un logger, retirée à la fermeture. */
    static final class LogCapture implements AutoCloseable {

        private final Logger logger;
        private final Handler handler;
        private final Level previousLevel;
        private final List<LogRecord> records = new ArrayList<>();

        private LogCapture(String loggerName) {
            this.logger = Logger.getLogger(loggerName);
            this.previousLevel = logger.getLevel();
            this.handler = new Handler() {
                @Override
                public void publish(LogRecord entry) {
                    synchronized (records) {
                        records.add(entry);
                    }
                }

                @Override
                public void flush() {
                    // rien à vider : les enregistrements sont conservés en mémoire
                }

                @Override
                public void close() {
                    // aucune ressource à libérer : la capture se retire par LogCapture#close
                }
            };
            this.handler.setLevel(Level.ALL);
            logger.setLevel(Level.ALL);
            logger.addHandler(handler);
        }

        static LogCapture attach(String loggerName) {
            return new LogCapture(loggerName);
        }

        List<LogRecord> records() {
            synchronized (records) {
                return List.copyOf(records);
            }
        }

        @Override
        public void close() {
            logger.removeHandler(handler);
            logger.setLevel(previousLevel);
        }
    }
}
