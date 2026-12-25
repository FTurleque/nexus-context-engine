package com.nexus.application;

import com.nexus.config.NexusPaths;
import com.nexus.index.lock.ProjectIndexLockManager;
import com.nexus.search.SearchIndex;
import com.nexus.testsupport.LogCapture;
import com.nexus.search.QueryPolicy;
import com.nexus.config.ResultLimitPolicy;
import com.nexus.search.semantic.SemanticSearchConfiguration;
import com.nexus.search.semantic.SemanticSearchIndex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NexusApplicationHardeningTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void distinguishesServiceReadinessFromProjectReadiness() throws Exception {
        NexusApplication application = NexusApplication.create(
                new NexusPaths(temporaryDirectory.resolve("nexus-home")),
                SemanticSearchConfiguration.disabled());

        NexusApplication.ReadinessSnapshot empty = application.readiness();
        assertTrue(empty.operational());
        assertFalse(empty.allProjectsReady());
        assertFalse(empty.degraded());
        assertEquals(0, empty.registeredProjects());

        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("project"));
        application.registerProject(projectRoot, "demo");

        NexusApplication.ReadinessSnapshot registered = application.readiness();
        assertTrue(registered.operational());
        assertFalse(registered.allProjectsReady());
        assertFalse(registered.degraded());
    }

    @Test
    void degradedReadinessLogsTheProjectAndTheCauseWhenTheDerivedIndexCannotBeRead() throws Exception {
        IOException failure = new IOException("Index Lucene illisible : C:\\private\\index");
        try (NexusApplication real = NexusApplication.create(
                new NexusPaths(temporaryDirectory.resolve("nexus-home")),
                SemanticSearchConfiguration.disabled());
                LogCapture capture = LogCapture.attach(NexusApplication.class)) {
            var project = readyProject(real);
            NexusApplication application = withSearchIndex(real, searchIndexWhosePresenceCheck(real, failure));

            NexusApplication.ReadinessSnapshot snapshot = application.readiness();

            assertTrue(snapshot.operational());
            assertTrue(snapshot.degraded());
            assertFalse(snapshot.allProjectsReady());
            List<LogRecord> records = capture.records();
            assertEquals(1, records.size());
            assertEquals(Level.WARNING, records.getFirst().getLevel());
            assertTrue(records.getFirst().getMessage().contains(project.id().toString()));
            assertEquals(failure.toString(), records.getFirst().getThrown().toString());
        }
    }

    @Test
    void degradedReadinessWithAMissingDerivedIndexLogsNoException() throws Exception {
        try (NexusApplication real = NexusApplication.create(
                new NexusPaths(temporaryDirectory.resolve("nexus-home")),
                SemanticSearchConfiguration.disabled());
                LogCapture capture = LogCapture.attach(NexusApplication.class)) {
            readyProject(real);
            NexusApplication application = withSearchIndex(real, searchIndexWhosePresenceCheck(real, null));

            NexusApplication.ReadinessSnapshot snapshot = application.readiness();

            assertTrue(snapshot.degraded());
            assertFalse(snapshot.allProjectsReady());
            assertTrue(capture.records().stream().noneMatch(entry -> entry.getThrown() != null));
            assertTrue(capture.records().isEmpty());
        }
    }

    private com.nexus.project.ProjectDescriptor readyProject(NexusApplication application) throws Exception {
        Path root = Files.createDirectories(temporaryDirectory.resolve("ready-project"));
        Files.writeString(root.resolve("README.md"), "# Démo\n");
        var registered = application.registerProject(root, "ready-demo");
        application.index(registered.id(), false, false);
        return application.getProject(registered.id());
    }

    @Test
    void aSustainedDerivedIndexFailureIsLoggedOnceAndItsRecoveryOnce() throws Exception {
        AtomicReference<IOException> failure = new AtomicReference<>(new IOException("Index Lucene illisible"));
        try (NexusApplication real = NexusApplication.create(
                new NexusPaths(temporaryDirectory.resolve("nexus-home")),
                SemanticSearchConfiguration.disabled());
                LogCapture capture = LogCapture.attach(NexusApplication.class)) {
            readyProject(real);
            NexusApplication application = withSearchIndex(real, searchIndexWithChangingFailure(real, failure::get));

            for (int probe = 0; probe < 5; probe++) {
                assertTrue(application.readiness().degraded());
            }
            assertEquals(1, capture.records().size());
            assertEquals(Level.WARNING, capture.records().getFirst().getLevel());

            failure.set(null);
            application.readiness();
            application.readiness();
            assertEquals(2, capture.records().size());
            assertEquals(Level.INFO, capture.records().get(1).getLevel());

            failure.set(new IOException("Index Lucene de nouveau illisible"));
            application.readiness();
            application.readiness();
            assertEquals(3, capture.records().size());
            assertEquals(Level.WARNING, capture.records().get(2).getLevel());
        }
    }

    /** Index dérivé dont la vérification de présence lève {@code failure}, ou rend « absent » si nul. */
    private static SearchIndex searchIndexWhosePresenceCheck(NexusApplication source, IOException failure)
            throws ReflectiveOperationException {
        return searchIndexWithChangingFailure(source, () -> failure);
    }

    /** Variante dont la panne change d'un appel à l'autre : l'échec courant est relu à chaque vérification. */
    private static SearchIndex searchIndexWithChangingFailure(
            NexusApplication source, java.util.function.Supplier<IOException> currentFailure)
            throws ReflectiveOperationException {
        SearchIndex delegate = field(source, "searchIndex", SearchIndex.class);
        return (SearchIndex) Proxy.newProxyInstance(
                SearchIndex.class.getClassLoader(),
                new Class<?>[] {SearchIndex.class},
                (proxy, method, arguments) -> {
                    if ("isPresent".equals(method.getName())) {
                        IOException failure = currentFailure.get();
                        if (failure != null) {
                            throw failure;
                        }
                        return false;
                    }
                    try {
                        return method.invoke(delegate, arguments);
                    } catch (InvocationTargetException exception) {
                        throw exception.getCause();
                    }
                });
    }

    private static NexusApplication withSearchIndex(NexusApplication source, SearchIndex searchIndex)
            throws ReflectiveOperationException {
        return new NexusApplication(
                field(source, "projectRepository", com.nexus.project.ProjectRepository.class),
                field(source, "indexRepository", com.nexus.index.IndexRepository.class),
                field(source, "projectRegistry", com.nexus.project.ProjectRegistry.class),
                field(source, "indexingService", com.nexus.index.service.ProjectIndexingService.class),
                field(source, "projectIndexLockManager", ProjectIndexLockManager.class),
                field(source, "searchService", com.nexus.search.SearchService.class),
                field(source, "federatedSearchService", com.nexus.search.FederatedSearchService.class),
                field(source, "contextBuilder", com.nexus.context.ContextBuilder.class),
                field(source, "federatedContextService", com.nexus.context.FederatedContextService.class),
                searchIndex,
                SemanticSearchIndex.disabled(),
                field(source, "derivedIndexStorage", DerivedIndexStorage.class));
    }

    private static <T> T field(NexusApplication application, String name, Class<T> type)
            throws ReflectiveOperationException {
        Field field = NexusApplication.class.getDeclaredField(name);
        field.setAccessible(true);
        return type.cast(field.get(application));
    }

    @Test
    void publicSearchSurfacesRejectExcessiveResultLimits() throws Exception {
        NexusApplication application = NexusApplication.create(
                new NexusPaths(temporaryDirectory.resolve("limit-home")),
                SemanticSearchConfiguration.disabled());
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("limit-project"));
        Files.writeString(projectRoot.resolve("App.java"), "class App {}\n");
        var project = application.registerProject(projectRoot, "limit-demo");
        application.index(project.id(), false, false);

        assertThrows(IllegalArgumentException.class, () ->
                application.search(project.id(), "App", ResultLimitPolicy.MAX_RESULT_LIMIT + 1, false));
        assertThrows(IllegalArgumentException.class, () ->
                application.findSymbols(project.id(), "App", ResultLimitPolicy.MAX_RESULT_LIMIT + 1));
        assertThrows(IllegalArgumentException.class, () ->
                application.findUsages(project.id(), "App", ResultLimitPolicy.MAX_RESULT_LIMIT + 1));
    }

    @Test
    void everyPublicQuerySurfaceRejectsOversizedUtf8BeforeProjectOrEngineResolution() throws Exception {
        NexusApplication application = NexusApplication.create(
                new NexusPaths(temporaryDirectory.resolve("query-home")),
                SemanticSearchConfiguration.disabled());
        UUID unknownProject = UUID.randomUUID();
        String oversized = "é".repeat(QueryPolicy.MAX_QUERY_UTF8_BYTES / 2 + 1);

        assertOversized(() -> application.search(unknownProject, oversized, 10, false));
        assertOversized(() -> application.searchAcrossProjects(List.of(unknownProject), oversized, 10, false));
        assertOversized(() -> application.context(unknownProject, oversized, 100, Set.of(), Map.of(), false));
        assertOversized(() -> application.contextAcrossProjects(
                List.of(unknownProject), oversized, 100, Set.of(), Map.of(), false));
        assertOversized(() -> application.findSymbols(unknownProject, oversized, 10));
        assertOversized(() -> application.findUsages(unknownProject, oversized, 10));
    }

    @Test
    void doesNotReinterpretAValidUnknownUuidAsAProjectName() throws Exception {
        NexusApplication application = NexusApplication.create(
                new NexusPaths(temporaryDirectory.resolve("uuid-home")),
                SemanticSearchConfiguration.disabled());
        UUID unknown = UUID.randomUUID();

        String unknownSelector = unknown.toString();
        IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class,
                () -> application.resolveProject(unknownSelector));

        assertTrue(failure.getMessage().contains(unknownSelector));
        assertTrue(failure.getMessage().contains("Projet NEXUS introuvable"));
    }

    @Test
    void minosImportCannotRaceAnotherProjectIndexMutation() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("minos-home"));
        NexusApplication application = NexusApplication.create(paths, SemanticSearchConfiguration.disabled());
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("minos-project"));
        Files.writeString(projectRoot.resolve("App.java"), "class App {}\n");
        var project = application.registerProject(projectRoot, "minos-demo");
        application.index(project.id(), false, false);

        ProjectIndexLockManager secondOwner = ProjectIndexLockManager.fileBacked(paths);
        UUID projectId = project.id();
        try (ProjectIndexLockManager.LockHandle ignored = secondOwner.acquire(projectId)) {
            IllegalStateException failure = assertThrows(
                    IllegalStateException.class,
                    () -> application.importMinos(projectId, "{}"));
            assertTrue(failure.getMessage().contains("mutation d'index"));
        }
    }

    private static void assertOversized(ThrowingCall call) {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, call::run);
        assertTrue(failure.getMessage().contains("octets UTF-8"), failure.getMessage());
    }

    @FunctionalInterface
    private interface ThrowingCall {
        void run() throws Exception;
    }
}
