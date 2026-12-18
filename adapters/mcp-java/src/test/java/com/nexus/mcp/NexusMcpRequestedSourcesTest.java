package com.nexus.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import com.nexus.project.ProjectDescriptor;
import com.nexus.search.candidate.RequestedSourcesPolicy;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capacité OpenSpec {@code query-parameter-normalization} côté MCP : mêmes sources retenues ou
 * mêmes refus que REST, limite par défaut de {@code find_usages} alignée sur la politique commune.
 */
class NexusMcpRequestedSourcesTest {

    private static final String QUERY = "OrderService process order instructions";
    private static final int USAGE_FILES = 14;

    @TempDir
    Path temporary;

    private final ObjectMapper json = new ObjectMapper();
    private NexusApplication application;
    private NexusMcpTools tools;

    @BeforeEach
    void indexAProject() throws Exception {
        application = NexusApplication.create(new NexusPaths(temporary.resolve("home")));
        tools = new NexusMcpTools(application, json);
        Path root = Files.createDirectories(temporary.resolve("project").resolve("src/main/java/demo"));
        Files.writeString(root.resolve("OrderService.java"), """
                package demo;
                public class OrderService {
                    public String process(String order) { return order; }
                }
                """);
        for (int index = 0; index < USAGE_FILES; index++) {
            Files.writeString(root.resolve("Consumer" + index + ".java"), """
                    package demo.consumer;
                    import demo.OrderService;
                    public class Consumer%d {
                        OrderService service;
                    }
                    """.formatted(index));
        }
        Files.writeString(temporary.resolve("project").resolve("AGENTS.md"),
                "# Instructions\nToujours expliquer OrderService et process order.\n");
        ProjectDescriptor project = application.registerProject(temporary.resolve("project"), "mcp-sources");
        application.index(project.id(), true, false);
    }

    @AfterEach
    void close() throws Exception {
        application.close();
    }

    @Test
    void anEmptyEntryIsIgnoredAndTheOtherValuesAreKept() throws Exception {
        McpSchema.CallToolResult result = call("build_context", sources(Arrays.asList("", "FILE")));
        assertNotEquals(Boolean.TRUE, result.isError(), result::toString);
        Set<String> types = itemTypes(body(result));
        assertFalse(types.isEmpty());
        assertEquals(Set.of("FILE"), types);
    }

    @Test
    void onlyEmptyEntriesMeanNoFilterLikeAnAbsentField() throws Exception {
        List<String> withoutField = itemSignature(body(call("build_context", sources(null))));
        List<String> withBlanks = itemSignature(body(call("build_context", sources(Arrays.asList("", "  ")))));
        assertFalse(withoutField.isEmpty());
        assertEquals(withoutField, withBlanks);
    }

    @Test
    void caseAndBlanksAreIgnoredAndMatchTheCoreRule() throws Exception {
        List<String> requested = List.of(" instruction ", "Skill");
        Set<String> expected = new LinkedHashSet<>();
        RequestedSourcesPolicy.parse(requested).forEach(type -> expected.add(type.name()));
        assertEquals(Set.of("INSTRUCTION", "SKILL"), expected);

        McpSchema.CallToolResult result = call("build_context", sources(requested));
        assertNotEquals(Boolean.TRUE, result.isError(), result::toString);
        Set<String> types = itemTypes(body(result));
        assertTrue(expected.containsAll(types), types::toString);
        assertTrue(types.contains("INSTRUCTION"), types::toString);
    }

    @Test
    void anUnknownValueIsRefusedAsAnInvalidRequest() throws Exception {
        McpSchema.CallToolResult result = call("build_context", sources(List.of("binary")));
        assertEquals(Boolean.TRUE, result.isError());
        JsonNode body = body(result);
        assertEquals("nexus_tool_error", body.path("error").asText());
        assertEquals("Source de contexte inconnue : binary", body.path("message").asText());
    }

    @Test
    void moreEntriesThanSourceTypesAreRefused() throws Exception {
        List<String> tooMany = new ArrayList<>();
        for (int index = 0; index <= RequestedSourcesPolicy.MAX_REQUESTED_SOURCES; index++) {
            tooMany.add("FILE");
        }
        McpSchema.CallToolResult result = call("build_context", sources(tooMany));
        assertEquals(Boolean.TRUE, result.isError());
        assertTrue(body(result).path("message").asText().startsWith("requestedSources doit contenir au plus"));
    }

    @Test
    void findUsagesWithoutLimitUsesTheCommonDefaultLimit() throws Exception {
        List<?> unlimited = application.findUsages(
                application.resolveProject("mcp-sources").id(), "OrderService", 500);
        assertTrue(unlimited.size() > com.nexus.config.ResultLimitPolicy.DEFAULT_RESULT_LIMIT,
                "la fixture doit dépasser la limite par défaut : " + unlimited.size());

        McpSchema.CallToolResult result = call("find_usages", Map.of("project", "mcp-sources", "symbol", "OrderService"));
        assertNotEquals(Boolean.TRUE, result.isError(), result::toString);
        assertEquals(com.nexus.config.ResultLimitPolicy.DEFAULT_RESULT_LIMIT, body(result).path("relations").size());
    }

    private static Map<String, Object> sources(List<String> requested) {
        Map<String, Object> arguments = new java.util.LinkedHashMap<>();
        arguments.put("project", "mcp-sources");
        arguments.put("query", QUERY);
        arguments.put("tokenBudget", 800);
        if (requested != null) {
            arguments.put("requestedSources", requested);
        }
        return arguments;
    }

    private McpSchema.CallToolResult call(String name, Map<String, Object> arguments) {
        var specification = tools.specifications().stream()
                .filter(candidate -> candidate.tool().name().equals(name)).findFirst().orElseThrow();
        return specification.callHandler().apply(null, McpSchema.CallToolRequest.builder(name).arguments(arguments).build());
    }

    private JsonNode body(McpSchema.CallToolResult result) throws Exception {
        return json.readTree(((McpSchema.TextContent) result.content().getFirst()).text());
    }

    private static Set<String> itemTypes(JsonNode body) {
        Set<String> types = new LinkedHashSet<>();
        body.path("items").forEach(item -> types.add(item.path("type").asText()));
        return types;
    }

    private static List<String> itemSignature(JsonNode body) {
        List<String> signature = new ArrayList<>();
        body.path("items").forEach(item -> signature.add(item.path("type").asText() + ":" + item.path("path").asText()));
        return signature;
    }
}
