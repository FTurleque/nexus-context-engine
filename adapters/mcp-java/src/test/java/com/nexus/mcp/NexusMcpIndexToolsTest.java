package com.nexus.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import com.nexus.index.IndexingCapacityExceededException;
import com.nexus.index.lock.ProjectIndexLockManager;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Outils {@code index_project}, {@code inspect_index} et {@code check_index_freshness}. */
class NexusMcpIndexToolsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> TOOLS = List.of("index_project", "inspect_index", "check_index_freshness");

    @TempDir
    Path temporary;

    private NexusPaths paths;
    private Path source;
    private NexusApplication application;
    private ProjectDescriptor project;

    @BeforeEach
    void registerProject() throws Exception {
        paths = new NexusPaths(temporary.resolve("home"));
        Path root = Files.createDirectories(temporary.resolve("private-root"));
        source = Files.writeString(root.resolve("OrderService.java"), "class OrderService {}");
        application = NexusApplication.create(paths);
        project = application.registerProject(root, "demo");
    }

    @AfterEach
    void close() throws Exception {
        application.close();
    }

    @Test
    void anAssistantDetectsAndRefreshesAStaleIndex() throws Exception {
        assertEquals(1, ok("index_project", Map.of("project", "demo")).at("/report/changedFiles").asInt());
        assertFalse(ok("check_index_freshness", Map.of("project", "demo")).path("stale").asBoolean());
        assertEquals(1, ok("inspect_index", Map.of("project", project.id().toString())).path("files").asInt());

        Files.writeString(source, "class OrderService { int changed; }");
        JsonNode stale = ok("check_index_freshness", Map.of("project", "demo"));
        assertTrue(stale.path("stale").asBoolean());
        assertEquals(1, stale.path("changedFiles").asInt());
        assertFalse(stale.toString().contains("OrderService.java"), stale.toString());

        assertEquals("READY", ok("index_project", Map.of("project", "demo")).at("/project/indexStatus").asText());
        assertFalse(ok("check_index_freshness", Map.of("project", "demo")).path("stale").asBoolean());
    }

    @Test
    void readsOfANotReadyProjectAreRefused() throws Exception {
        for (String tool : List.of("inspect_index", "check_index_freshness")) {
            assertEquals("project_not_ready", refused(tool, Map.of("project", "demo")).path("error").asText(), tool);
        }
        assertEquals(IndexStatus.NOT_INDEXED, application.getProject(project.id()).indexStatus());
    }

    @Test
    void unknownProjectsAndInvalidArgumentsAreRefusedWithoutEchoingAPath() throws Exception {
        for (String tool : TOOLS) {
            JsonNode refusal = refused(tool, Map.of("project", "/home/alice/private-project"));
            assertEquals("nexus_tool_error", refusal.path("error").asText(), tool);
            assertFalse(refusal.toString().contains("alice"), refusal.toString());
            refused(tool, Map.of());
        }
        for (String option : List.of("rebuild", "deepJava")) {
            assertTrue(refused("index_project", Map.of("project", "demo", option, "yes"))
                    .path("message").asText().startsWith(option));
        }
    }

    @Test
    void indexingAProjectUnderMutationIsRefusedAsBusy() throws Exception {
        ProjectIndexLockManager owner = ProjectIndexLockManager.fileBacked(paths);
        try (ProjectIndexLockManager.LockHandle ignored = owner.acquire(project.id())) {
            assertEquals("project_index_busy",
                    refused("index_project", Map.of("project", "demo")).path("error").asText());
        }
        ok("index_project", Map.of("project", "demo"));
    }

    @Test
    void indexingBeyondTheCapacityIsRefusedWithTheCapacityMessage() throws Exception {
        ProjectIndexLockManager owner = ProjectIndexLockManager.fileBacked(paths);
        try (ProjectIndexLockManager.LockHandle first = owner.acquire(UUID.randomUUID());
             ProjectIndexLockManager.LockHandle second = owner.acquire(UUID.randomUUID())) {
            JsonNode refusal = refused("index_project", Map.of("project", "demo"));
            assertEquals("nexus_tool_error", refusal.path("error").asText());
            assertEquals(IndexingCapacityExceededException.PUBLIC_MESSAGE, refusal.path("message").asText());
        }
    }

    /** {@code deepJava} dépend de la configuration de l'opérateur : aucun argument ne la remplace. */
    @Test
    void deepJavaWithoutAConfiguredServerIsRefusedAndTheStandardIndexingStaysAvailable() throws Exception {
        assertEquals("nexus_tool_error",
                refused("index_project", Map.of("project", "demo", "deepJava", true)).path("error").asText());
        assertEquals("READY", ok("index_project", Map.of("project", "demo")).at("/project/indexStatus").asText());
    }

    private JsonNode ok(String tool, Map<String, Object> arguments) throws Exception {
        McpSchema.CallToolResult result = invoke(tool, arguments);
        assertFalse(Boolean.TRUE.equals(result.isError()), () -> text(result));
        return JSON.readTree(text(result));
    }

    private JsonNode refused(String tool, Map<String, Object> arguments) throws Exception {
        McpSchema.CallToolResult result = invoke(tool, arguments);
        assertEquals(Boolean.TRUE, result.isError(), tool);
        assertFalse(text(result).contains("private-root"), text(result));
        return JSON.readTree(text(result));
    }

    private McpSchema.CallToolResult invoke(String tool, Map<String, Object> arguments) {
        return new NexusMcpTools(application, JSON).specifications().stream()
                .filter(specification -> specification.tool().name().equals(tool)).findFirst().orElseThrow()
                .callHandler().apply(null, new McpSchema.CallToolRequest(tool, arguments));
    }

    private static String text(McpSchema.CallToolResult result) {
        return ((McpSchema.TextContent) result.content().getFirst()).text();
    }
}
