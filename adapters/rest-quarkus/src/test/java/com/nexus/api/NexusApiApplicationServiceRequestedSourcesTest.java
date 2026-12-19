package com.nexus.api;

import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import com.nexus.context.model.ContextItem;
import com.nexus.project.ProjectDescriptor;
import com.nexus.search.candidate.CandidateType;
import com.nexus.search.semantic.SemanticSearchConfiguration;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Capacité OpenSpec {@code query-parameter-normalization} côté REST : les sources demandées sont
 * converties par la règle du cœur ({@code RequestedSourcesPolicy}), comme sur MCP.
 */
class NexusApiApplicationServiceRequestedSourcesTest {

    private static final String QUERY = "OrderService process order instructions";

    @TempDir
    Path temporaryDirectory;

    private NexusApplication application;
    private NexusApiApplicationService service;
    private ProjectDescriptor project;
    private ProjectDescriptor second;

    @BeforeEach
    void indexAProjectWithCodeAndInstructions() throws Exception {
        // Ce chargement explicite reste valide : le pilote est enregistré par le chargeur applicatif,
        // et `quarkus.class-loading.parent-first-artifacts` (application.properties de test) donne la
        // même classe de pilote au QuarkusClassLoader, quel que soit l'ordre d'exécution des classes.
        Class.forName("org.sqlite.JDBC");
        application = NexusApplication.createLongLived(
                new NexusPaths(temporaryDirectory.resolve("home")), SemanticSearchConfiguration.disabled());
        service = new NexusApiApplicationService(new SimpleMeterRegistry(), application);
        Path root = Files.createDirectories(temporaryDirectory.resolve("project").resolve("src/main/java/demo"));
        Files.writeString(root.resolve("OrderService.java"), """
                package demo;
                public class OrderService {
                    public String process(String order) { return order; }
                }
                """);
        Files.writeString(temporaryDirectory.resolve("project").resolve("AGENTS.md"),
                "# Instructions\nToujours expliquer OrderService et process order.\n");
        project = application.registerProject(temporaryDirectory.resolve("project"), "requested-sources");
        application.index(project.id(), true, false);
        Path other = Files.createDirectories(temporaryDirectory.resolve("other"));
        Files.writeString(other.resolve("OrderService.java"), "class OrderService {}");
        second = application.registerProject(other, "other");
        application.index(second.id(), true, false);
    }

    @AfterEach
    void close() throws Exception {
        application.close();
    }

    @Test
    void anEmptyEntryIsIgnoredAndTheOtherValuesAreKept() {
        Set<CandidateType> types = contextTypes(List.of("", "FILE"));
        assertFalse(types.isEmpty());
        assertEquals(Set.of(CandidateType.FILE), types);
    }

    @Test
    void onlyEmptyEntriesMeanNoFilterLikeAnAbsentField() {
        assertEquals(contextSignature(List.of()), contextSignature(List.of("", "  ")));
        assertEquals(contextSignature(null), contextSignature(List.of("", "  ")));
    }

    @Test
    void caseAndBlanksAreIgnored() {
        Set<CandidateType> types = contextTypes(List.of(" instruction ", "Skill"));
        assertTrue(Set.of(CandidateType.INSTRUCTION, CandidateType.SKILL).containsAll(types), types::toString);
        assertTrue(types.contains(CandidateType.INSTRUCTION));
    }

    @Test
    void anUnknownValueIsRefusedAsAnInvalidRequest() {
        UUID projectId = project.id();
        List<String> unknown = List.of("binary");
        Map<String, String> noConstraints = Map.of();
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> service.context(projectId, QUERY, 500, unknown, noConstraints, false));
        assertEquals("Source de contexte inconnue : binary", refused.getMessage());
    }

    @Test
    void moreEntriesThanSourceTypesAreRefusedBeforeConversion() {
        List<String> tooMany = java.util.stream.IntStream.rangeClosed(0, CandidateType.values().length)
                .mapToObj(index -> "unknown" + index)
                .toList();
        assertEquals(CandidateType.values().length + 1, tooMany.size());
        UUID projectId = project.id();
        List<UUID> both = List.of(projectId, second.id());
        Map<String, String> noConstraints = Map.of();
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> service.context(projectId, QUERY, 500, tooMany, noConstraints, false));
        assertTrue(refused.getMessage().startsWith("requestedSources doit contenir au plus"), refused::getMessage);
        assertThrows(IllegalArgumentException.class, () -> service.contextAcrossProjects(
                both, QUERY, 500, tooMany, noConstraints, false));
    }

    @Test
    void identicalEntriesAreCountedLikeOnMcpInsteadOfBeingDeduplicatedBeforeTheBound() {
        List<String> repeated = java.util.Collections.nCopies(CandidateType.values().length + 1, "FILE");
        UUID projectId = project.id();
        List<UUID> both = List.of(projectId, second.id());
        Map<String, String> noConstraints = Map.of();
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> service.context(projectId, QUERY, 500, repeated, noConstraints, false));
        assertTrue(refused.getMessage().startsWith("requestedSources doit contenir au plus"), refused::getMessage);
        assertThrows(IllegalArgumentException.class, () -> service.contextAcrossProjects(
                both, QUERY, 500, repeated, noConstraints, false));
    }

    @Test
    void theFederatedContextUsesTheSameRule() {
        var operation = service.contextAcrossProjects(
                List.of(project.id(), second.id()), QUERY, 500, List.of("", "FILE"), Map.of(), false);
        Set<CandidateType> types = operation.bundle().items().stream()
                .map(federated -> federated.item().type()).collect(Collectors.toSet());
        assertEquals(Set.of(CandidateType.FILE), types);
        List<UUID> only = List.of(project.id());
        List<String> unknown = List.of("binary");
        Map<String, String> noConstraints = Map.of();
        assertThrows(IllegalArgumentException.class, () -> service.contextAcrossProjects(
                only, QUERY, 500, unknown, noConstraints, false));
    }

    private Set<CandidateType> contextTypes(List<String> sources) {
        return service.context(project.id(), QUERY, 500, sources, Map.of(), false)
                .bundle().items().stream().map(ContextItem::type).collect(Collectors.toSet());
    }

    private List<String> contextSignature(List<String> sources) {
        return service.context(project.id(), QUERY, 500, sources, Map.of(), false)
                .bundle().items().stream().map(item -> item.type() + ":" + item.path()).toList();
    }
}
