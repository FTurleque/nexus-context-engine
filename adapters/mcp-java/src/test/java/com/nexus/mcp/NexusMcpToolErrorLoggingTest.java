package com.nexus.mcp;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capacité OpenSpec {@code operational-logging} : une erreur interne d'outil MCP laisse une trace
 * côté serveur et renvoie un identifiant de corrélation ; une erreur d'argument n'en a pas.
 */
class NexusMcpToolErrorLoggingTest {

    private static final String TRACE_LOGGER = "com.nexus.application.InternalFailureTrace";
    private static final String PRIVATE_PATH = "C:\\private\\workspace\\secret.txt";

    @TempDir
    Path temporary;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void unexpectedRuntimeFailureIsLoggedAtErrorLevelAndReturnsACorrelationId() throws Exception {
        RuntimeException failure = new RuntimeException(PRIVATE_PATH);

        try (var app = NexusApplication.create(new NexusPaths(temporary.resolve("home")));
                LogCapture capture = LogCapture.attach(TRACE_LOGGER)) {
            var result = call(toolsFailingOnce(app, failure), "list_projects", Map.of());

            JsonNode body = body(result);
            assertEquals(Boolean.TRUE, result.isError());
            assertEquals("nexus_tool_error", body.path("error").asText());
            assertEquals("Erreur interne NEXUS", body.path("message").asText());
            String correlationId = correlationId(body);
            assertPublicBody(result);

            LogRecord entry = onlyRecord(capture);
            assertEquals(Level.SEVERE, entry.getLevel());
            assertTrue(entry.getMessage().contains(correlationId));
            assertEquals(failure.toString(), entry.getThrown().toString());
        }
    }

    @Test
    void illegalStateFailureIsLoggedAtWarningLevelAndReturnsACorrelationId() throws Exception {
        IllegalStateException failure = new IllegalStateException(PRIVATE_PATH);

        try (var app = NexusApplication.create(new NexusPaths(temporary.resolve("home")));
                LogCapture capture = LogCapture.attach(TRACE_LOGGER)) {
            var result = call(toolsFailingOnce(app, failure), "list_projects", Map.of());

            JsonNode body = body(result);
            assertEquals(Boolean.TRUE, result.isError());
            assertEquals("nexus_tool_error", body.path("error").asText());
            assertEquals("Opération NEXUS indisponible dans l'état courant", body.path("message").asText());
            String correlationId = correlationId(body);
            assertPublicBody(result);

            LogRecord entry = onlyRecord(capture);
            assertEquals(Level.WARNING, entry.getLevel());
            assertTrue(entry.getMessage().contains(correlationId));
            assertEquals(failure.toString(), entry.getThrown().toString());
        }
    }

    @Test
    void unknownPropertyHasNoCorrelationIdAndIsNotLogged() throws Exception {
        try (var app = NexusApplication.create(new NexusPaths(temporary.resolve("home")));
                LogCapture capture = LogCapture.attach(TRACE_LOGGER)) {
            var result = call(new NexusMcpTools(app, json), "list_projects", Map.of("unknown", true));

            JsonNode body = body(result);
            assertEquals(Boolean.TRUE, result.isError());
            assertEquals("nexus_tool_error", body.path("error").asText());
            assertFalse(body.has("correlationId"));
            assertTrue(capture.records().isEmpty(), "une erreur d'argument n'est pas une erreur interne");
        }
    }

    @Test
    void unserialisableResponseReturnsSerializationErrorWithACorrelationIdAndLogsTheCause() throws Exception {
        JsonProcessingException failure = JsonMappingException.from((com.fasterxml.jackson.core.JsonParser) null, PRIVATE_PATH);

        try (var app = NexusApplication.create(new NexusPaths(temporary.resolve("home")));
                LogCapture capture = LogCapture.attach(TRACE_LOGGER)) {
            var result = call(toolsFailingOnce(app, failure), "list_projects", Map.of());

            JsonNode body = body(result);
            assertEquals(Boolean.TRUE, result.isError());
            assertEquals("serialization_error", body.path("error").asText());
            assertEquals("Impossible de sérialiser la réponse NEXUS", body.path("message").asText());
            String correlationId = correlationId(body);
            assertPublicBody(result);

            LogRecord entry = onlyRecord(capture);
            assertEquals(Level.SEVERE, entry.getLevel());
            assertTrue(entry.getMessage().contains(correlationId));
            assertEquals(failure.toString(), entry.getThrown().toString());
        }
    }

    @Test
    void twoIdenticalFailuresGetDistinctIdentifiersEachFoundInItsOwnRecord() throws Exception {
        try (var app = NexusApplication.create(new NexusPaths(temporary.resolve("home")));
                LogCapture capture = LogCapture.attach(TRACE_LOGGER)) {
            String first = correlationId(body(call(
                    toolsFailingOnce(app, new RuntimeException("même erreur")), "list_projects", Map.of())));
            String second = correlationId(body(call(
                    toolsFailingOnce(app, new RuntimeException("même erreur")), "list_projects", Map.of())));

            assertNotEquals(first, second);
            List<LogRecord> records = capture.records();
            assertEquals(2, records.size());
            assertTrue(records.get(0).getMessage().contains(first));
            assertFalse(records.get(0).getMessage().contains(second));
            assertTrue(records.get(1).getMessage().contains(second));
            assertFalse(records.get(1).getMessage().contains(first));
        }
    }

    /** Outils dont la première sérialisation lève {@code failure} : la réponse d'erreur passe ensuite. */
    private NexusMcpTools toolsFailingOnce(NexusApplication app, Throwable failure) {
        var mapper = new ObjectMapper() {
            private boolean first = true;

            @Override
            public String writeValueAsString(Object value) throws JsonProcessingException {
                if (first) {
                    first = false;
                    if (failure instanceof JsonProcessingException processing) {
                        throw processing;
                    }
                    if (failure instanceof RuntimeException runtime) {
                        throw runtime;
                    }
                    throw new IllegalStateException(failure);
                }
                return super.writeValueAsString(value);
            }
        };
        return new NexusMcpTools(app, mapper);
    }

    private McpSchema.CallToolResult call(NexusMcpTools tools, String name, Map<String, Object> args) {
        var specification = tools.specifications().stream()
                .filter(s -> s.tool().name().equals(name)).findFirst().orElseThrow();
        return specification.callHandler().apply(null, McpSchema.CallToolRequest.builder(name).arguments(args).build());
    }

    private JsonNode body(McpSchema.CallToolResult result) throws Exception {
        return json.readTree(((McpSchema.TextContent) result.content().getFirst()).text());
    }

    private static String correlationId(JsonNode body) {
        assertTrue(body.has("correlationId"), "correlationId absent de la réponse : " + body);
        String value = body.path("correlationId").asText();
        assertEquals(value, UUID.fromString(value).toString());
        return value;
    }

    /** La réponse ne gagne que l'identifiant : ni chemin, ni pile, ni nom de classe d'exception. */
    private void assertPublicBody(McpSchema.CallToolResult result) throws Exception {
        String payload = json.writeValueAsString(result);
        for (String forbidden : List.of(PRIVATE_PATH.replace("\\", "\\\\"), "secret.txt", "stackTrace",
                "RuntimeException", "IllegalStateException", "JsonMappingException")) {
            assertFalse(payload.contains(forbidden), forbidden + " dans " + payload);
        }
    }

    private static LogRecord onlyRecord(LogCapture capture) {
        List<LogRecord> records = capture.records();
        assertEquals(1, records.size());
        return records.getFirst();
    }
}
