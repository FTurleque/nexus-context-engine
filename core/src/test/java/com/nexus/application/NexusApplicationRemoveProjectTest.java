package com.nexus.application;

import com.nexus.config.NexusPaths;
import com.nexus.index.lock.ProjectIndexBusyException;
import com.nexus.index.lock.ProjectIndexLockManager;
import com.nexus.persistence.PersistenceException;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRepository;
import com.nexus.search.SearchIndex;
import com.nexus.search.semantic.EmbeddingProvider;
import com.nexus.search.semantic.SemanticSearchConfiguration;
import com.nexus.search.semantic.SemanticSearchIndex;
import com.nexus.security.PublicDiagnosticPolicy;
import com.nexus.testsupport.LogCapture;
import com.nexus.testsupport.SymbolicLinks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Capacité OpenSpec {@code project-lifecycle-operations} : retrait d'un projet. */
class NexusApplicationRemoveProjectTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void removesTheProjectAndItsIndexesButNoRepositoryFileAndNoOtherProject() throws Exception {
        NexusPaths paths = paths();
        try (NexusApplication application = NexusApplication.createLongLived(paths, semantic())) {
            ProjectDescriptor removed = indexedProject(application, "removed");
            ProjectDescriptor kept = indexedProject(application, "kept");
            // Les deux recherches ouvrent les readers en cache que le retrait doit fermer.
            assertFalse(application.search(removed.id(), "cache", 5, false).results().isEmpty());
            var keptResults = application.search(kept.id(), "cache", 5, false).results();
            assertFalse(keptResults.isEmpty());
            assertTrue(Files.isDirectory(paths.projectLuceneIndex(removed.id())));
            assertTrue(Files.isDirectory(paths.projectSemanticLuceneIndex(removed.id())));
            Map<String, String> repositoryBefore = DirectorySnapshots.of(removed.rootPath());
            Map<String, String> keptIndexBefore = DirectorySnapshots.of(paths.projectIndexDirectory(kept.id()));

            assertEquals(removed, application.removeProject(removed.id()));

            assertEquals(List.of(kept), application.listProjects());
            assertFalse(Files.exists(paths.projectIndexDirectory(removed.id()), LinkOption.NOFOLLOW_LINKS));
            assertTrue(repositoryBefore.size() > 1);
            assertEquals(repositoryBefore, DirectorySnapshots.of(removed.rootPath()));
            assertEquals(keptIndexBefore, DirectorySnapshots.of(paths.projectIndexDirectory(kept.id())));
            assertEquals(keptResults, application.search(kept.id(), "cache", 5, false).results());
        }
    }

    @Test
    void aRemovedProjectIsUnknownToSearchesAndToASecondRemoval() throws Exception {
        try (NexusApplication application = application(paths())) {
            UUID id = indexedProject(application, "removed").id();
            application.removeProject(id);

            assertUnknown(() -> application.search(id, "cache", 5, false), id);
            assertUnknown(() -> application.removeProject(id), id);
            assertUnknown(() -> application.index(id, false, false), id);
        }
    }

    @Test
    void refusesWhileAnIndexingOrAReadHoldsTheProjectAndChangesNothing() throws Exception {
        NexusPaths paths = paths();
        try (NexusApplication application = application(paths)) {
            ProjectDescriptor project = indexedProject(application, "busy");
            UUID id = project.id();
            Map<String, String> indexBefore = DirectorySnapshots.of(paths.projectIndexDirectory(id));
            assertTrue(indexBefore.size() > 2);
            ProjectIndexLockManager owner = ProjectIndexLockManager.fileBacked(paths);

            try (ProjectIndexLockManager.LockHandle ignored = owner.acquire(id)) {
                assertThrows(ProjectIndexBusyException.class, () -> application.removeProject(id));
            }
            try (ProjectIndexLockManager.LockHandle ignored = owner.acquireRead(id)) {
                assertThrows(ProjectIndexBusyException.class, () -> application.removeProject(id));
            }

            assertEquals(project, application.getProject(id));
            assertEquals(indexBefore, DirectorySnapshots.of(paths.projectIndexDirectory(id)));
            assertFalse(application.search(id, "cache", 5, false).results().isEmpty());

            // Les refus n'ont gardé aucun verrou.
            application.removeProject(id);
            assertEquals(List.of(), application.listProjects());
        }
    }

    @Test
    void removesProjectsLeftInAnyStatusWhenNoLockIsHeld() throws Exception {
        try (NexusApplication application = application(paths())) {
            ProjectRepository projects = field(application, "projectRepository", ProjectRepository.class);
            for (IndexStatus status : IndexStatus.values()) {
                ProjectDescriptor project = application.registerProject(sources(status.name()), status.name());
                projects.save(new ProjectDescriptor(project.id(), project.name(), project.rootPath(),
                        project.sourceType(), project.languages(), project.technologies(), null, status));

                application.removeProject(project.id());

                assertEquals(List.of(), application.listProjects(), status.name());
            }
        }
    }

    @Test
    void refusesASymbolicIndexDirectoryBeforeDeletingAnything() throws Exception {
        NexusPaths paths = paths();
        Path outside = Files.createDirectories(temporaryDirectory.resolve("outside"));
        Files.createDirectories(outside.resolve("lucene"));
        Files.writeString(outside.resolve("lucene/precious.txt"), "precious");
        Map<String, String> outsideBefore = DirectorySnapshots.of(outside);
        try (NexusApplication application = application(paths)) {
            ProjectDescriptor wholeDirectory = application.registerProject(sources("whole"), "whole");
            SymbolicLinks.createOrSkip(paths.projectIndexDirectory(wholeDirectory.id()), outside);
            ProjectDescriptor lexicalOnly = application.registerProject(sources("lexical"), "lexical");
            Files.createDirectories(paths.projectIndexDirectory(lexicalOnly.id()));
            SymbolicLinks.createOrSkip(paths.projectLuceneIndex(lexicalOnly.id()), outside.resolve("lucene"));
            ProjectDescriptor semanticOnly = application.registerProject(sources("semantic"), "semantic");
            Files.createDirectories(paths.projectIndexDirectory(semanticOnly.id()));
            SymbolicLinks.createOrSkip(
                    paths.projectSemanticLuceneIndex(semanticOnly.id()), outside.resolve("lucene"));

            for (ProjectDescriptor project : List.of(wholeDirectory, lexicalOnly, semanticOnly)) {
                UUID id = project.id();
                IOException refusal = assertThrows(IOException.class, () -> application.removeProject(id));
                assertTrue(refusal.getMessage().contains("symbolique"), refusal.getMessage());
                assertTrue(refusal.getMessage().contains("NEXUS_HOME/indexes/" + id), refusal.getMessage());
                assertTrue(refusal.getMessage().contains("rien n'est supprimé"), refusal.getMessage());
                assertEquals(refusal.getMessage(), PublicDiagnosticPolicy.internal().text(refusal.getMessage()));
                assertEquals(project, application.getProject(id));
            }
            assertEquals(outsideBefore, DirectorySnapshots.of(outside));
        }
    }

    @Test
    void anInterruptionAfterTheRegistryLeavesAnOrphanReportedAtTheNextStart() throws Exception {
        NexusPaths paths = paths();
        UUID id;
        ProjectDescriptor kept;
        try (NexusApplication application = application(paths)) {
            id = indexedProject(application, "interrupted").id();
            kept = indexedProject(application, "kept");
            // Arrêt simulé entre la transaction SQLite et la suppression des répertoires.
            assertTrue(field(application, "projectRepository", ProjectRepository.class).delete(id));
        }
        try (LogCapture capture = LogCapture.attach(DerivedIndexStorage.class);
                NexusApplication restarted = application(paths)) {
            assertEquals(1, capture.records().size());
            var warning = capture.records().getFirst();
            assertEquals(Level.WARNING, warning.getLevel());
            assertTrue(warning.getMessage().startsWith("1 répertoire(s)"), warning.getMessage());
            assertTrue(warning.getMessage().contains(id.toString()), warning.getMessage());
            assertFalse(warning.getMessage().contains(kept.id().toString()), warning.getMessage());
            assertFalse(warning.getMessage().contains(temporaryDirectory.toString()), warning.getMessage());

            assertEquals(List.of(kept), restarted.listProjects());
            assertFalse(restarted.readiness().degraded());
            assertNotEquals(id, indexedProject(restarted, "interrupted").id());
        }
    }

    @Test
    void theOrphanReportNamesAtMostTenIdentifiers() throws Exception {
        NexusPaths paths = paths();
        application(paths).close();
        for (int index = 1; index <= DerivedIndexStorage.MAX_REPORTED_ORPHANS; index++) {
            Files.createDirectories(paths.projectIndexDirectory(new UUID(0, index)));
        }
        Files.createDirectories(paths.indexesDirectory().resolve("not-an-identifier"));
        assertFalse(orphanWarning(paths).contains("…"));

        Files.createDirectories(paths.projectIndexDirectory(new UUID(0, 11)));
        String overBound = orphanWarning(paths);
        assertTrue(overBound.startsWith("11 répertoire(s)"), overBound);
        assertTrue(overBound.contains(new UUID(0, 10).toString()), overBound);
        assertFalse(overBound.contains(new UUID(0, 11).toString()), overBound);
        assertTrue(overBound.endsWith("…"), overBound);
    }

    private static String orphanWarning(NexusPaths paths) throws IOException {
        try (LogCapture capture = LogCapture.attach(DerivedIndexStorage.class);
                NexusApplication ignored = application(paths)) {
            assertEquals(1, capture.records().size());
            return capture.records().getFirst().getMessage();
        }
    }

    @Test
    void aDerivedIndexThatCannotBeDeletedIsReportedAndTheOthersAreStillRemoved() throws Exception {
        NexusPaths paths = paths();
        try (NexusApplication real = NexusApplication.create(paths, semantic())) {
            UUID id = indexedProject(real, "locked").id();
            SearchIndex failing = failingOn(SearchIndex.class, field(real, "searchIndex", SearchIndex.class),
                    new IOException("fichier encore ouvert"));
            NexusApplication application = with(real, field(real, "projectRepository", ProjectRepository.class),
                    new DerivedIndexStorage(paths, failing,
                            field(real, "semanticSearchIndex", SemanticSearchIndex.class)));

            IOException failure = assertThrows(IOException.class, () -> application.removeProject(id));

            assertTrue(failure.getMessage().contains("Le projet " + id + " est retiré"), failure.getMessage());
            assertTrue(failure.getMessage().contains("NEXUS_HOME/indexes/" + id), failure.getMessage());
            assertFalse(failure.getMessage().matches("(?s).*NEXUS_HOME/indexes(?!/" + id + ").*"),
                    failure.getMessage());
            assertFalse(failure.getMessage().contains(temporaryDirectory.toString()), failure.getMessage());
            assertEquals("fichier encore ouvert", failure.getCause().getMessage());
            assertEquals(List.of(), real.listProjects());
            assertFalse(Files.exists(paths.projectIndexDirectory(id)));
        }
    }

    /** Sans registre lisible, nul ne sait si le workspace est partagé : il est gardé et nommé. */
    @Test
    void aRegistryThatCannotBeReadAfterTheRemovalKeepsOnlyTheJdtWorkspaceAndNamesIt() throws Exception {
        NexusPaths paths = paths();
        try (NexusApplication real = application(paths)) {
            ProjectDescriptor project = indexedProject(real, "unreadable-registry");
            UUID id = project.id();
            Path workspace = jdtWorkspace(paths, project);
            ProjectRepository failing = failingOn("findAll", ProjectRepository.class,
                    field(real, "projectRepository", ProjectRepository.class),
                    new PersistenceException("base verrouillée", null));
            NexusApplication application =
                    with(real, failing, field(real, "derivedIndexStorage", DerivedIndexStorage.class));

            IOException failure = assertThrows(IOException.class, () -> application.removeProject(id));

            assertTrue(failure.getMessage().contains("Le projet " + id + " est retiré"), failure.getMessage());
            assertTrue(failure.getMessage().contains("NEXUS_HOME/jdtls-workspaces/" + workspace.getFileName()),
                    failure.getMessage());
            assertFalse(failure.getMessage().contains("NEXUS_HOME/indexes"), failure.getMessage());
            assertEquals(List.of(), real.listProjects());
            assertFalse(Files.exists(paths.projectIndexDirectory(id), LinkOption.NOFOLLOW_LINKS));
            assertTrue(Files.isRegularFile(workspace.resolve(".metadata/state")));
        }
    }

    @Test
    void aRegistryFailureKeepsTheProjectAndItsIndexes() throws Exception {
        NexusPaths paths = paths();
        try (NexusApplication real = application(paths)) {
            ProjectDescriptor project = indexedProject(real, "registry-failure");
            UUID id = project.id();
            Map<String, String> indexBefore = DirectorySnapshots.of(paths.projectIndexDirectory(id));
            ProjectRepository failing = failingOn(ProjectRepository.class,
                    field(real, "projectRepository", ProjectRepository.class),
                    new PersistenceException("base verrouillée", null));
            NexusApplication application =
                    with(real, failing, field(real, "derivedIndexStorage", DerivedIndexStorage.class));

            assertThrows(PersistenceException.class, () -> application.removeProject(id));

            assertEquals(project, real.getProject(id));
            assertEquals(indexBefore, DirectorySnapshots.of(paths.projectIndexDirectory(id)));
            real.removeProject(id);
        }
    }

    @Test
    void removesASemanticIndexBuiltBeforeSemanticSearchWasDisabled() throws Exception {
        NexusPaths paths = paths();
        UUID id;
        try (NexusApplication application = NexusApplication.create(paths, semantic())) {
            id = indexedProject(application, "formerly-semantic").id();
        }
        assertTrue(Files.isDirectory(paths.projectSemanticLuceneIndex(id)));
        try (NexusApplication application = application(paths)) {
            application.removeProject(id);
        }
        assertFalse(Files.exists(paths.projectIndexDirectory(id)));
    }

    @Test
    void removesTheJdtWorkspaceOfTheProjectOnly() throws Exception {
        NexusPaths paths = paths();
        try (NexusApplication application = application(paths)) {
            ProjectDescriptor removed = indexedProject(application, "removed");
            ProjectDescriptor kept = indexedProject(application, "kept");
            Path removedWorkspace = jdtWorkspace(paths, removed);
            Path keptWorkspace = jdtWorkspace(paths, kept);

            application.removeProject(removed.id());

            assertFalse(Files.exists(removedWorkspace, LinkOption.NOFOLLOW_LINKS));
            assertTrue(Files.isRegularFile(keptWorkspace.resolve(".metadata/state")));
        }
    }

    /** Une racine déplacée après l'enregistrement peut faire coïncider deux projets sur un même dépôt. */
    @Test
    void keepsAJdtWorkspaceSharedWithAnotherProjectOfTheSameCanonicalRoot() throws Exception {
        NexusPaths paths = paths();
        try (NexusApplication application = application(paths)) {
            ProjectDescriptor kept = indexedProject(application, "shared");
            ProjectDescriptor moved = indexedProject(application, "moved");
            try (var children = Files.list(moved.rootPath())) {
                for (Path child : children.toList()) {
                    Files.delete(child);
                }
            }
            Files.delete(moved.rootPath());
            SymbolicLinks.createOrSkip(moved.rootPath(), kept.rootPath());
            Path shared = jdtWorkspace(paths, kept);

            application.removeProject(moved.id());
            assertTrue(Files.isRegularFile(shared.resolve(".metadata/state")));

            application.removeProject(kept.id());
            assertFalse(Files.exists(shared, LinkOption.NOFOLLOW_LINKS));
        }
    }

    @Test
    void refusesASymbolicJdtWorkspaceBeforeDeletingAnything() throws Exception {
        NexusPaths paths = paths();
        Path outside = Files.createDirectories(temporaryDirectory.resolve("outside"));
        Files.writeString(outside.resolve("precious.txt"), "precious");
        try (NexusApplication application = application(paths)) {
            ProjectDescriptor project = indexedProject(application, "linked-workspace");
            Path workspace = jdtWorkspacePath(paths, project);
            Files.createDirectories(workspace.getParent());
            SymbolicLinks.createOrSkip(workspace, outside);

            IOException refusal =
                    assertThrows(IOException.class, () -> application.removeProject(project.id()));

            assertTrue(refusal.getMessage().contains("NEXUS_HOME/jdtls-workspaces/"), refusal.getMessage());
            assertEquals(project, application.getProject(project.id()));
            assertFalse(application.search(project.id(), "cache", 5, false).results().isEmpty());
            assertEquals("precious", Files.readString(outside.resolve("precious.txt")));
        }
    }

    private static Path jdtWorkspacePath(NexusPaths paths, ProjectDescriptor project) throws IOException {
        // Même identifiant que le lanceur JDT LS : UUID du chemin réel de la racine.
        return paths.home().resolve("jdtls-workspaces").resolve(UUID.nameUUIDFromBytes(
                project.rootPath().toRealPath().toString().getBytes(StandardCharsets.UTF_8)).toString());
    }

    private static Path jdtWorkspace(NexusPaths paths, ProjectDescriptor project) throws IOException {
        Path workspace = jdtWorkspacePath(paths, project);
        Files.createDirectories(workspace.resolve(".metadata"));
        Files.writeString(workspace.resolve(".metadata/state"), "workspace");
        return workspace;
    }

    private static void assertUnknown(ThrowingCall call, UUID id) {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, call::run);
        assertEquals("Projet NEXUS introuvable : " + id, failure.getMessage());
    }

    @FunctionalInterface
    private interface ThrowingCall {
        void run() throws Exception;
    }

    /** Délègue tout à {@code delegate}, sauf {@code delete} qui échoue. */
    private static <T> T failingOn(Class<T> port, T delegate, Exception failure) {
        return failingOn("delete", port, delegate, failure);
    }

    private static <T> T failingOn(String operation, Class<T> port, T delegate, Exception failure) {
        return port.cast(Proxy.newProxyInstance(port.getClassLoader(), new Class<?>[] {port},
                (proxy, method, arguments) -> {
                    if (operation.equals(method.getName())) {
                        throw failure;
                    }
                    try {
                        return method.invoke(delegate, arguments);
                    } catch (InvocationTargetException exception) {
                        throw exception.getCause();
                    }
                }));
    }

    private static NexusApplication with(
            NexusApplication source, ProjectRepository projects, DerivedIndexStorage storage)
            throws ReflectiveOperationException {
        return new NexusApplication(
                projects,
                field(source, "indexRepository", com.nexus.index.IndexRepository.class),
                field(source, "projectRegistry", com.nexus.project.ProjectRegistry.class),
                field(source, "indexingService", com.nexus.index.service.ProjectIndexingService.class),
                field(source, "projectIndexLockManager", ProjectIndexLockManager.class),
                field(source, "searchService", com.nexus.search.SearchService.class),
                field(source, "federatedSearchService", com.nexus.search.FederatedSearchService.class),
                field(source, "contextBuilder", com.nexus.context.ContextBuilder.class),
                field(source, "federatedContextService", com.nexus.context.FederatedContextService.class),
                field(source, "searchIndex", SearchIndex.class),
                field(source, "semanticSearchIndex", SemanticSearchIndex.class),
                storage);
    }

    private static <T> T field(NexusApplication application, String name, Class<T> type)
            throws ReflectiveOperationException {
        Field field = NexusApplication.class.getDeclaredField(name);
        field.setAccessible(true);
        return type.cast(field.get(application));
    }

    private NexusPaths paths() {
        return new NexusPaths(temporaryDirectory.resolve("nexus-home"));
    }

    private static NexusApplication application(NexusPaths paths) throws IOException {
        return NexusApplication.create(paths, SemanticSearchConfiguration.disabled());
    }

    private static SemanticSearchConfiguration semantic() {
        return SemanticSearchConfiguration.enabled(new ConstantEmbeddingProvider());
    }

    private Path sources(String name) throws IOException {
        Path root = Files.createDirectories(temporaryDirectory.resolve("repositories").resolve(name));
        Files.writeString(root.resolve("cache.md"), "# Cache\n\nCoordination du cache.\n");
        Files.writeString(root.resolve("CacheLoader.java"), "class CacheLoader { void load() { } }\n");
        return root;
    }

    private ProjectDescriptor indexedProject(NexusApplication application, String name) throws IOException {
        ProjectDescriptor registered = application.registerProject(sources(name), name);
        application.index(registered.id(), false, false);
        return application.getProject(registered.id());
    }

    private static final class ConstantEmbeddingProvider implements EmbeddingProvider {
        @Override
        public String modelId() {
            return "test/remove-project";
        }

        @Override
        public int dimensions() {
            return 2;
        }

        @Override
        public float[] embed(String text) {
            return new float[] {1.0f, 0.0f};
        }
    }
}
