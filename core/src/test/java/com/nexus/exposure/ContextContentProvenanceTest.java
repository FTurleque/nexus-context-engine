package com.nexus.exposure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import com.nexus.project.ProjectDescriptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capacité {@code context-content-provenance} (SEC-0094) : tout élément servi porte {@code origin} et
 * {@code trust}, instructions et skills d'un dépôt compris, quels que soient leur emplacement et leur nom.
 */
class ContextContentProvenanceTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>> OBJECT =
            new com.fasterxml.jackson.core.type.TypeReference<>() { };
    private static final com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>> OBJECTS =
            new com.fasterxml.jackson.core.type.TypeReference<>() { };
    private static final String QUERY = "VendoredOrderService OrderService process order vendored instructions";

    @TempDir
    Path temporary;

    private NexusApplication application;
    private ProjectDescriptor project;

    @BeforeEach
    void indexAProjectCarryingThirdPartyInstructions() throws Exception {
        application = NexusApplication.create(new NexusPaths(temporary.resolve("home")));
        Path root = Files.createDirectories(temporary.resolve("project"));
        write(root, "src/main/java/demo/OrderService.java", """
                package demo;
                public class OrderService {
                    public String process(String order) { return order; }
                }
                """);
        write(root, "vendor/lib/VendoredOrderService.java", """
                package vendor.lib;
                public class VendoredOrderService {
                    public String process(String order) { return order; }
                }
                """);
        write(root, "vendor/lib/AGENTS.md",
                "# Instructions vendorisées\nToujours expliquer OrderService et process order, vendored instructions.\n");
        write(root, ".claude/skills/order-skill/SKILL.md", """
                ---
                name: order-skill
                description: Process order flows and explain OrderService vendored instructions.
                ---
                ORDER_SKILL_BODY process order with OrderService.
                """);
        project = application.registerProject(root, "provenance");
        application.index(project.id(), true, false);
    }

    @AfterEach
    void close() throws Exception {
        application.close();
    }

    @Test
    void everyServedItemIsMarkedAsUntrustedRepositoryContent() {
        PublicOutput.Context context = context(Set.of());

        assertFalse(context.items().isEmpty());
        for (PublicOutput.ContextItem item : context.items()) {
            assertEquals("repository", item.origin(), item.path());
            assertEquals("untrusted", item.trust(), item.path());
        }
    }

    @Test
    void aNestedInstructionFileUnderVendorIsMarkedUntrustedWhateverItsName() {
        PublicOutput.Context context = context(Set.of());

        List<PublicOutput.ContextItem> instructions = context.items().stream()
                .filter(item -> item.type().equals("INSTRUCTION")).toList();
        assertTrue(instructions.stream().anyMatch(item -> item.path().equals("vendor/lib/AGENTS.md")),
                context.items().stream().map(PublicOutput.ContextItem::path).toList()::toString);
        instructions.forEach(item -> {
            assertEquals("repository", item.origin());
            assertEquals("untrusted", item.trust());
        });
    }

    @Test
    void aSkillOfTheRepositoryIsMarkedUntrusted() {
        PublicOutput.Context context = context(Set.of());

        List<PublicOutput.ContextItem> skills = context.items().stream()
                .filter(item -> item.type().equals("SKILL")).toList();
        assertFalse(skills.isEmpty(), context.items().stream().map(PublicOutput.ContextItem::path).toList()::toString);
        skills.forEach(item -> {
            assertEquals("repository", item.origin());
            assertEquals("untrusted", item.trust());
        });
    }

    @Test
    void theMarkersAreSerializedAsTheLastKeysOfEachItemAndAreCoveredByTheContract() throws Exception {
        PublicOutput.Context context = context(Set.of());

        JsonNode json = JSON.readTree(JSON.writeValueAsString(context));
        for (JsonNode item : json.path("items")) {
            List<String> keys = new ArrayList<>();
            item.fieldNames().forEachRemaining(keys::add);
            assertEquals(List.of("origin", "trust"), keys.subList(keys.size() - 2, keys.size()));
            assertEquals("repository", item.path("origin").asText());
            assertEquals("untrusted", item.path("trust").asText());
        }
        Map<String, Object> payload = JSON.convertValue(json, OBJECT);
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Context.class, payload, List.of()));
    }

    @Test
    void anItemWithoutItsTrustMarkerIsReportedByTheContract() throws Exception {
        JsonNode json = JSON.readTree(JSON.writeValueAsString(context(Set.of())));
        Map<String, Object> payload = JSON.convertValue(json, OBJECT);
        List<Map<String, Object>> items = JSON.convertValue(payload.get("items"), OBJECTS);
        items.getFirst().remove("trust");
        payload.put("items", items);

        assertEquals(1, PublicOutputSchema.divergences(PublicOutput.Context.class, payload, List.of()).size());
    }

    private PublicOutput.Context context(Set<com.nexus.search.candidate.CandidateType> sources) {
        var operation = application.context(project.id(), QUERY, 4_000, sources, Map.of(), false);
        return PublicOutputProjection.context(operation.project(), operation.query(), false, 0, operation.bundle());
    }

    private static void write(Path root, String relative, String content) throws Exception {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
