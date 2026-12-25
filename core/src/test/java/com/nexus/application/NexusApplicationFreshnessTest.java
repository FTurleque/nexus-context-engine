package com.nexus.application;

import com.nexus.config.NexusPaths;
import com.nexus.index.IndexFreshness;
import com.nexus.index.IndexRepository;
import com.nexus.index.IndexingCapacityExceededException;
import com.nexus.index.scan.ProjectScanLimits;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectNotReadyException;
import com.nexus.project.ProjectRepository;
import com.nexus.search.semantic.SemanticSearchConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Capacité OpenSpec {@code project-lifecycle-operations} : fraîcheur d'un index, sans écriture. */
class NexusApplicationFreshnessTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void anUnchangedProjectIsUpToDate() throws Exception {
        try (NexusApplication application = application(paths())) {
            ProjectDescriptor project = indexedProject(application);

            NexusApplication.FreshnessOperation operation = application.freshness(project.id());

            assertEquals(new IndexFreshness(false, 0, 0, 0, project.lastIndexedAt()), operation.freshness());
            assertNotNull(operation.freshness().lastIndexedAt());
            assertEquals(project, operation.project());
            assertTrue(operation.durationMs() >= 0);
        }
    }

    @Test
    void countsAddedChangedAndRemovedFilesWithoutWritingAnything() throws Exception {
        NexusPaths paths = paths();
        try (NexusApplication application = application(paths)) {
            ProjectDescriptor project = indexedProject(application);
            Files.writeString(root().resolve("Added.java"), "class Added {}\n");
            Files.writeString(root().resolve("Changed.java"), "class Changed { int value; }\n");
            Files.delete(root().resolve("Removed.java"));
            IndexRepository index = field(application, "indexRepository", IndexRepository.class);
            long generation = index.generation(project.id());
            Map<String, String> indexesBefore = DirectorySnapshots.of(paths.indexesDirectory());
            Map<String, String> repositoryBefore = DirectorySnapshots.of(root());
            assertTrue(indexesBefore.size() > 3, "le relevé doit contenir les segments Lucene : " + indexesBefore);
            assertTrue(generation > 0);

            IndexFreshness freshness = application.freshness(project.id()).freshness();

            assertEquals(new IndexFreshness(true, 1, 1, 1, project.lastIndexedAt()), freshness);
            assertEquals(project, application.getProject(project.id()));
            assertEquals(generation, index.generation(project.id()));
            assertEquals(indexesBefore, DirectorySnapshots.of(paths.indexesDirectory()));
            assertEquals(repositoryBefore, DirectorySnapshots.of(root()));

            application.index(project.id(), false, false);
            assertFalse(application.freshness(project.id()).freshness().stale());
        }
    }

    @Test
    void refusesEveryStatusOtherThanReady() throws Exception {
        try (NexusApplication application = application(paths())) {
            ProjectDescriptor project = application.registerProject(sources(), "not-ready");
            ProjectRepository projects = field(application, "projectRepository", ProjectRepository.class);
            UUID id = project.id();
            for (IndexStatus status : IndexStatus.values()) {
                if (status == IndexStatus.READY) {
                    continue;
                }
                projects.save(new ProjectDescriptor(id, project.name(), project.rootPath(), project.sourceType(),
                        project.languages(), project.technologies(), null, status));

                assertThrows(ProjectNotReadyException.class, () -> application.freshness(id), status.name());
            }
            projects.delete(id);
            assertThrows(IllegalArgumentException.class, () -> application.freshness(id));
        }
    }

    @Test
    void appliesTheScanEntryBoundAtTheLimitAndRefusesOneMoreEntry() throws Exception {
        NexusPaths paths = paths();
        NexusConfiguration defaults = NexusApplicationFactory.configuration(paths, Map.of());
        NexusConfiguration threeEntries = new NexusConfiguration(
                defaults.maxFileSizeBytes(),
                new ProjectScanLimits(3, ProjectScanLimits.DEFAULT_MAX_TOTAL_BYTES),
                defaults.contextMaterializationLimits(),
                defaults.contextDiscoveryLimits(),
                defaults.federationDeadlinePolicy(),
                defaults.maxScipIndexBytes(),
                defaults.maxScipMessageBytes(),
                defaults.maxConcurrentIndexing(),
                defaults.codeIntelligenceTimeout(),
                defaults.jdtConfiguration(),
                defaults.securityPosture());
        try (NexusApplication application = NexusApplicationFactory.create(
                paths, SemanticSearchConfiguration.disabled(), threeEntries, false)) {
            ProjectDescriptor project = indexedProject(application);
            assertFalse(application.freshness(project.id()).freshness().stale());
            Map<String, String> indexesBefore = DirectorySnapshots.of(paths.indexesDirectory());

            Files.writeString(root().resolve("Fourth.java"), "class Fourth {}\n");

            UUID id = project.id();
            IOException failure = assertThrows(IOException.class, () -> application.freshness(id));
            assertTrue(failure.getMessage().startsWith("Corpus d'indexation trop volumineux"), failure.getMessage());
            assertEquals(project, application.getProject(id));
            assertEquals(indexesBefore, DirectorySnapshots.of(paths.indexesDirectory()));
        }
    }

    @Test
    void refusesOneMoreCheckThanTheCapacityAndASecondCheckOfTheSameProject() throws Exception {
        try (NexusApplication application = application(paths())) {
            UUID id = indexedProject(application).id();
            FreshnessCapacityGate gate = field(application, "freshnessCapacityGate", FreshnessCapacityGate.class);

            try (FreshnessCapacityGate.Permit first = gate.acquire(UUID.randomUUID())) {
                assertFalse(application.freshness(id).freshness().stale(), "une place reste libre");
                try (FreshnessCapacityGate.Permit second = gate.acquire(UUID.randomUUID())) {
                    assertThrows(IndexingCapacityExceededException.class, () -> application.freshness(id));
                }
                assertFalse(application.freshness(id).freshness().stale(), "la place est rendue");
            }
            try (FreshnessCapacityGate.Permit sameProject = gate.acquire(id)) {
                assertThrows(IndexingCapacityExceededException.class, () -> application.freshness(id));
                // Les places de fraîcheur ne consomment pas celles de l'indexation.
                application.index(id, false, false);
            }
            assertFalse(application.freshness(id).freshness().stale());
        }
    }

    @Test
    void aFailedCheckReturnsItsPlace() throws Exception {
        try (NexusApplication application = application(paths())) {
            ProjectDescriptor project = indexedProject(application);
            Files.move(root(), temporaryDirectory.resolve("moved"));
            for (int attempt = 0; attempt <= FreshnessCapacityGate.MAX_CONCURRENT_CHECKS; attempt++) {
                assertThrows(IOException.class, () -> application.freshness(project.id()));
            }
            Files.move(temporaryDirectory.resolve("moved"), root());
            assertFalse(application.freshness(project.id()).freshness().stale());
        }
    }

    private NexusPaths paths() {
        return new NexusPaths(temporaryDirectory.resolve("nexus-home"));
    }

    private static NexusApplication application(NexusPaths paths) throws IOException {
        return NexusApplication.create(paths, SemanticSearchConfiguration.disabled());
    }

    private Path root() {
        return temporaryDirectory.resolve("project");
    }

    private Path sources() throws IOException {
        Files.createDirectories(root());
        for (String name : new String[] {"Changed", "Kept", "Removed"}) {
            Files.writeString(root().resolve(name + ".java"), "class " + name + " {}\n");
        }
        return root();
    }

    private ProjectDescriptor indexedProject(NexusApplication application) throws IOException {
        ProjectDescriptor registered = application.registerProject(sources(), "freshness");
        application.index(registered.id(), false, false);
        return application.getProject(registered.id());
    }

    private static <T> T field(NexusApplication application, String name, Class<T> type)
            throws ReflectiveOperationException {
        Field field = NexusApplication.class.getDeclaredField(name);
        field.setAccessible(true);
        return type.cast(field.get(application));
    }
}
