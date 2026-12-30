package com.nexus.application;

import com.nexus.config.NexusPaths;
import com.nexus.exposure.ContextTrees;
import com.nexus.exposure.PublicOutput;
import com.nexus.exposure.PublicOutputProjection;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Le même contexte construit plusieurs fois, dépôt Git réel compris, ne sort jamais comme changé. */
class ContextComparisonRepeatabilityTest {

    private static final String QUERY = "OrderService process order";

    @TempDir
    Path temporary;

    @Test
    void identicalConstructionsAreEqualWhateverTheGitCacheAndTheRuntime() throws Exception {
        NexusPaths home = new NexusPaths(temporary.resolve("home"));
        List<UUID> projects = new ArrayList<>();
        List<Map<String, Object>> simple = new ArrayList<>();
        List<Map<String, Object>> federated = new ArrayList<>();
        try (NexusApplication server = NexusApplication.createLongLived(home)) {
            for (String name : List.of("first", "second")) {
                projects.add(server.registerProject(repository(name), name).id());
                server.index(projects.getLast(), true, false);
            }
            for (int construction = 0; construction < 2; construction++) {
                simple.add(context(server, projects.getFirst()));
            }
            for (int construction = 0; construction < 2; construction++) {
                federated.add(federated(server, projects));
            }
        }
        try (NexusApplication cli = NexusApplication.create(home)) {
            simple.add(context(cli, projects.getFirst()));
            federated.add(federated(cli, projects));
        }

        assertFalse(((List<?>) simple.getFirst().get("items")).isEmpty());
        for (List<Map<String, Object>> constructions : List.of(simple, federated)) {
            assertNotEquals(work(constructions.get(0)), work(constructions.get(1)),
                    "le cache Git doit changer le travail relevé");
            for (Map<String, Object> other : constructions.subList(1, 3)) {
                PublicOutput.ContextComparison comparison =
                        NexusApplication.compareContexts(constructions.getFirst(), other);
                assertFalse(comparison.changed(), ContextTrees.json(comparison));
                assertEquals(List.of(), comparison.notCompared());
                assertTrue(comparison.unchangedItems() > 0);
            }
        }
    }

    private static Object work(Map<String, Object> context) {
        Map<String, Object> work = ContextTrees.map(ContextTrees.metadata(context).get("nativeDiscoveryWork"));
        work.remove("elapsedMillis");
        return work;
    }

    private static Map<String, Object> context(NexusApplication application, UUID project) throws Exception {
        NexusApplication.ContextOperation operation =
                application.context(project, QUERY, 2000, Set.of(), Map.of(), true);
        return ContextTrees.map(PublicOutputProjection.context(operation.project(), operation.query(),
                operation.explain(), operation.durationMs(), operation.bundle()));
    }

    private static Map<String, Object> federated(NexusApplication application, List<UUID> projects) throws Exception {
        NexusApplication.FederatedContextOperation operation =
                application.contextAcrossProjects(projects, QUERY, 2000, Set.of(), Map.of(), true);
        return ContextTrees.map(PublicOutputProjection.federatedContext(operation.projects(), operation.query(),
                operation.explain(), operation.durationMs(), operation.bundle()));
    }

    private Path repository(String name) throws Exception {
        Path root = Files.createDirectories(temporary.resolve(name));
        Path source = root.resolve("OrderService.java");
        Files.writeString(source, "class OrderService { void process(String order) { } }\n");
        try (Git git = Git.init().setDirectory(root.toFile()).call()) {
            for (String version : List.of("", "// order\n")) {
                Files.writeString(source, Files.readString(source) + version);
                git.add().addFilepattern(".").call();
                git.commit().setMessage("process order" + version).setSign(false)
                        .setAuthor("Test", "test@example.invalid").setCommitter("Test", "test@example.invalid").call();
            }
        }
        return root;
    }
}
