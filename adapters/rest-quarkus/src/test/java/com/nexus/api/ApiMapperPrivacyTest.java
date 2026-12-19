package com.nexus.api;

import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;


class ApiMapperPrivacyTest {

    /**
     * Jackson 3 ne lève plus sur un bean vide : sans {@code FAIL_ON_EMPTY_BEANS}, une projection
     * vide donnerait {@code {}} et les assertions d'absence passeraient à vide.
     */
    private static final tools.jackson.databind.json.JsonMapper MAPPER = tools.jackson.databind.json.JsonMapper.builder()
            .enable(tools.jackson.databind.SerializationFeature.FAIL_ON_EMPTY_BEANS)
            .findAndAddModules()
            .build();

    @org.junit.jupiter.api.io.TempDir Path temporary;


    @Test
    void serializesCompleteRestResponseWithoutWhitespacePathSuffixes() throws Exception {
        var project = new ProjectDescriptor(UUID.randomUUID(), "test", temporary,
                ProjectSourceType.LOCAL, Set.of(), Set.of(), null, IndexStatus.READY);
        var diagnostics = java.util.List.of("/home/alice/My Project/src/App.java", "/tmp/Build Secret/cache/file.txt",
                "/var/lib/nexus/private data/index", "C:\\Users\\Alice Smith\\Nexus Project\\src\\App.java",
                "D:\\Private Build\\cache\\data.bin", "\\\\server\\Private Share\\Nexus Project\\file.java",
                "file:///home/alice/My%20Project/src/App.java", "file:///C:/Users/Alice%20Smith/Nexus/file.java");
        var bundle = new com.nexus.context.ContextBundle(java.util.List.of(), 50, 0, diagnostics,
                java.util.Map.of("providerDiagnostics", java.util.List.of(java.util.Map.of("cause", diagnostics))));
        var response = ApiMapper.context(new com.nexus.application.NexusApplication.ContextOperation(project, "query", true, 0, bundle));
        String payload = MAPPER.writeValueAsString(response);
        for (String secret : java.util.List.of("alice", "Alice", "Build Secret", "Private", "cache", "file.java", "file:", "data/index")) {
            org.junit.jupiter.api.Assertions.assertFalse(payload.contains(secret), payload);
        }
        org.junit.jupiter.api.Assertions.assertTrue(payload.contains("[INTERNAL_PATH]"));
    }

    @Test
    void completeRestPayloadsHideRootsAfterIndexedFilesDisappear() throws Exception {
        // Le classloader de test Quarkus ne charge pas toujours automatiquement
        // le driver JDBC transitif lors de la construction directe du core.
        // Ce chargement explicite reste valide : le pilote est enregistré par le chargeur applicatif,
        // et `quarkus.class-loading.parent-first-artifacts` (application.properties de test) donne la
        // même classe de pilote au QuarkusClassLoader, quel que soit l'ordre d'exécution des classes.
        Class.forName("org.sqlite.JDBC");
        try (var app = com.nexus.application.NexusApplication.create(
                new com.nexus.config.NexusPaths(temporary.resolve("home")))) {
            var first = app.registerProject(java.nio.file.Files.createDirectory(temporary.resolve("first")), "first");
            var second = app.registerProject(java.nio.file.Files.createDirectory(temporary.resolve("second")), "second");
            for (var project : java.util.List.of(first, second)) {
                Path file = java.nio.file.Files.writeString(project.rootPath().resolve("Needle.java"), "class Needle {}");
                app.index(project.id(), true, false);
                java.nio.file.Files.delete(file);
            }
            var local = app.context(first.id(), "Needle", 500, Set.of(), java.util.Map.of(), true);
            var multi = app.contextAcrossProjects(java.util.List.of(first.id(), second.id()),
                    "Needle", 1000, Set.of(), java.util.Map.of(), true);
                        for (Object response : java.util.List.of(
                    ApiMapper.context(new com.nexus.application.NexusApplication.ContextOperation(local.project(), local.query(),
                            true, 0, local.bundle())),
                    ApiMapper.federatedContext(new com.nexus.application.NexusApplication.FederatedContextOperation(
                            multi.projects(), multi.query(), true, 0, multi.bundle())))) {
                String payload = MAPPER.writeValueAsString(response);
                org.junit.jupiter.api.Assertions.assertFalse(payload.contains(temporary.toString().replace("\\", "\\\\")), payload);
                org.junit.jupiter.api.Assertions.assertFalse(payload.contains(temporary.toString().replace('\\', '/')), payload);
            }
        }
    }

    @Test
    void boundaryProtectsFutureNestedMetadataProducersAndPreservesClientQuery() throws Exception {
        var project = new ProjectDescriptor(UUID.randomUUID(), "test", temporary,
                ProjectSourceType.LOCAL, Set.of(), Set.of(), null, IndexStatus.READY);
        String clientQuery = "client /home/client/request";
        var bundle = new com.nexus.context.ContextBundle(java.util.List.of(), 50, 0, java.util.List.of(),
                java.util.Map.of("nested", java.util.List.of(java.util.Map.of("reason",
                        temporary.resolve("missing").toString() + " password=12345678")), "query", clientQuery));
        var response = ApiMapper.context(new com.nexus.application.NexusApplication.ContextOperation(project, clientQuery, true, 0, bundle));
        String json = MAPPER.writeValueAsString(response);
        org.junit.jupiter.api.Assertions.assertFalse(json.contains("12345678"));
        org.junit.jupiter.api.Assertions.assertFalse(json.contains(temporary.toString().replace("\\", "\\\\")));
        org.junit.jupiter.api.Assertions.assertEquals(clientQuery, response.query());
        org.junit.jupiter.api.Assertions.assertEquals(clientQuery, response.metadata().query());
    }

    @Test
    void omitsAbsoluteProjectRootFromPublicProjectRepresentation() throws Exception {
        ProjectDescriptor project = new ProjectDescriptor(
                UUID.randomUUID(),
                "private-project",
                Path.of("/home/alice/private-project"),
                ProjectSourceType.LOCAL,
                Set.of("java"),
                Set.of(),
                null,
                IndexStatus.READY);

        String json = MAPPER.writeValueAsString(ApiMapper.project(project));
        org.junit.jupiter.api.Assertions.assertFalse(json.contains("rootPath"), json);
        org.junit.jupiter.api.Assertions.assertFalse(json.contains("alice"), json);
    }
}
