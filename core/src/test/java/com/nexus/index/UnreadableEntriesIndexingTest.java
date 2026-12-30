package com.nexus.index;

import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.index.scan.ProjectScanner;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.project.IndexStatus;
import com.nexus.security.ProjectReadException;
import com.nexus.security.PublicDiagnosticPolicy;
import com.nexus.testsupport.UnreadableEntries;
import com.sun.nio.file.ExtendedOpenOption;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Capacités {@code project-indexing-pipeline} et {@code project-indexing-exclusions} : entrées illisibles. */
class UnreadableEntriesIndexingTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void anUnreadableFileIsSkippedAlone() throws Exception {
        IndexedProjectFixture project = project(ProjectScanners.withDefaults());
        project.write("A.java", "class Alpha {}\n");
        project.write("b.txt", "voisin\n");
        project.write("dump.data", "motInterdit\n");
        try (UnreadableEntries denied = UnreadableEntries.deny(project.root.resolve("dump.data"))) {
            IndexingReport report = project.index();

            assertEquals(IndexStatus.READY, project.status());
            assertEquals(2, report.scannedFiles());
            assertEquals(1, report.skippedFiles());
            assertEquals(List.of("A.java", "b.txt"), project.indexedPaths());
            assertEquals(List.of("INDEX_ENTRY_UNREADABLE: entrée ignorée, accès refusé : dump.data"),
                    project.published(report));
        }
    }

    @Test
    void anUnreadableDirectoryIsNamedOnce() throws Exception {
        IndexedProjectFixture project = project(ProjectScanners.withDefaults());
        project.write("A.java", "class Alpha {}\n");
        project.write("pgdata/base/1", "x");
        project.write("pgdata/base/2", "x");
        try (UnreadableEntries denied = UnreadableEntries.deny(project.root.resolve("pgdata"))) {
            IndexingReport report = project.index();

            assertEquals(IndexStatus.READY, project.status());
            assertEquals(List.of("A.java"), project.indexedPaths());
            assertEquals(1, report.skippedFiles());
            assertEquals(List.of("INDEX_ENTRY_UNREADABLE: entrée ignorée, accès refusé : pgdata"),
                    project.published(report));
        }
    }

    @Test
    void anIgnoredUnreadableEntryIsNotReported() throws Exception {
        IndexedProjectFixture project = project(ProjectScanners.withDefaults());
        project.write("A.java", "class Alpha {}\n");
        project.write(".gitignore", "pgdata/\n");
        project.write("pgdata/base", "x");
        try (UnreadableEntries denied = UnreadableEntries.deny(project.root.resolve("pgdata"))) {
            IndexingReport report = project.index();

            assertEquals(IndexStatus.READY, project.status());
            assertEquals(0, report.skippedFiles());
            assertEquals(List.of(), report.diagnostics());
        }
    }

    @Test
    void anUnreadableSensitiveFileIsCountedAsSensitive() throws Exception {
        IndexedProjectFixture project = project(ProjectScanners.withDefaults());
        project.write(".pgpass", "FAKE");
        try (UnreadableEntries denied = UnreadableEntries.deny(project.root.resolve(".pgpass"))) {
            assertEquals(List.of("INDEX_FILES_SENSITIVE: fichiers sensibles non indexés : 1"),
                    project.published(project.index()));
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void aFileOpenedWithoutSharingIsSkippedOnWindows() throws Exception {
        IndexedProjectFixture project = project(ProjectScanners.withDefaults());
        project.write("A.java", "class Alpha {}\n");
        project.write("ouvert.txt", "x");
        try (FileChannel exclusive = FileChannel.open(project.root.resolve("ouvert.txt"),
                Set.of(StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_READ, ExtendedOpenOption.NOSHARE_WRITE,
                        ExtendedOpenOption.NOSHARE_DELETE))) {
            assertTrue(exclusive.isOpen());
            IndexingReport report = project.index();

            assertEquals(IndexStatus.READY, project.status());
            assertEquals(List.of("INDEX_ENTRY_UNREADABLE: entrée ignorée, accès refusé : ouvert.txt"),
                    project.published(report));
        }
    }

    @Test
    void anIndexedFileThatBecomesUnreadableIsRemovedThenIndexedAgain() throws Exception {
        IndexedProjectFixture project = project(ProjectScanners.withDefaults());
        project.write("A.java", "class Alpha {}\n");
        project.write("notes.txt", "motRepere\n");
        project.index();
        assertTrue(project.finds("motRepere"));

        try (UnreadableEntries denied = UnreadableEntries.deny(project.root.resolve("notes.txt"))) {
            IndexFreshness before = project.freshness();
            assertEquals(new IndexFreshness(true, 0, 0, 1, before.lastIndexedAt()), before);

            IndexingReport report = project.index();

            assertFalse(report.fullSearchRebuild());
            assertFalse(project.finds("motRepere"));
            assertEquals(1, report.removedFiles());
            assertEquals(List.of("INDEX_ENTRY_UNREADABLE: entrée ignorée, accès refusé : notes.txt",
                    "INDEX_UNREADABLE_REMOVED: fichiers indexés retirés, entrée illisible : notes.txt (1 fichier(s))"),
                    project.published(report));
            assertFalse(project.freshness().stale());
            assertEquals(List.of("INDEX_ENTRY_UNREADABLE: entrée ignorée, accès refusé : notes.txt"),
                    project.published(project.index()));
        }

        IndexingReport restored = project.index();
        assertTrue(project.finds("motRepere"));
        assertEquals(List.of(), restored.diagnostics());
    }

    @Test
    void anUnreadableDirectoryRemovesOnlyTheFilesItContains() throws Exception {
        IndexedProjectFixture project = project(ProjectScanners.withDefaults());
        project.write("data/a.txt", "a");
        project.write("data/sub/b.txt", "b");
        project.write("data-old/c.txt", "c");
        project.write("database.txt", "d");
        project.index();

        try (UnreadableEntries denied = UnreadableEntries.deny(project.root.resolve("data"))) {
            IndexingReport report = project.index();

            assertEquals(List.of("data-old/c.txt", "database.txt"), project.indexedPaths());
            assertEquals(List.of("INDEX_ENTRY_UNREADABLE: entrée ignorée, accès refusé : data",
                    "INDEX_UNREADABLE_REMOVED: fichiers indexés retirés, entrée illisible : data (2 fichier(s))"),
                    project.published(report));
            String afterIncremental = project.content();
            project.rebuild();
            assertEquals(afterIncremental, project.content());
        }
    }

    @Test
    void anUnreadableEntryCountsInTheEntryLimit() throws Exception {
        IndexedProjectFixture project = project(ProjectScanners.withLimits(1024L, 2, 1024L));
        project.write("a.txt", "a");
        project.write("data/b.txt", "b");
        try (UnreadableEntries denied = UnreadableEntries.deny(project.root.resolve("data"))) {
            assertEquals(1, project.index().skippedFiles());
            assertEquals(IndexStatus.READY, project.status());

            project.write("c.txt", "c");
            IOException failure = assertThrows(IOException.class, project::index);

            assertEquals("Corpus d'indexation trop volumineux : 3 entrées visitées > limite 2", failure.getMessage());
            assertEquals(IndexStatus.FAILED, project.status());
        }
    }

    @Test
    void aReadErrorFailsTheProjectAndNamesTheFile() throws Exception {
        IndexedProjectFixture project = project(ProjectScanners.failingOn(
                "A.txt", 1024L, file -> new IOException("Input/output error")));
        project.write("A.txt", "a");

        IOException failure = assertThrows(IOException.class, project::index);

        assertEquals("Lecture impossible dans le projet : A.txt (Input/output error)",
                PublicDiagnosticPolicy.internal().text(failure.getMessage()));
        assertEquals(IndexStatus.FAILED, project.status());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void aLockedRegionFailsTheProjectAndNamesTheFileOnWindows() throws Exception {
        IndexedProjectFixture project = project(ProjectScanners.withDefaults());
        project.write("A.txt", "a");
        try (FileChannel channel = FileChannel.open(
                project.root.resolve("A.txt"), StandardOpenOption.READ, StandardOpenOption.WRITE);
             FileLock lock = channel.lock()) {
            assertTrue(lock.isValid());
            IOException failure = assertThrows(IOException.class, project::index);

            assertTrue(PublicDiagnosticPolicy.internal().text(failure.getMessage())
                    .startsWith("Lecture impossible dans le projet : A.txt"), failure.getMessage());
            assertEquals(IndexStatus.FAILED, project.status());
        }
    }

    @Test
    void anUnreadableIgnoreFileFailsTheProjectAndIsNamed() throws Exception {
        IndexedProjectFixture project = project(ProjectScanners.withDefaults());
        project.write("sub/.gitignore", "prive.txt\n");
        project.write("sub/prive.txt", "x");
        try (UnreadableEntries denied = UnreadableEntries.deny(project.root.resolve("sub/.gitignore"))) {
            IOException failure = assertThrows(IOException.class, project::index);

            assertEquals("Lecture impossible dans le projet : sub/.gitignore (accès refusé)", failure.getMessage());
            assertEquals(IndexStatus.FAILED, project.status());
        }
    }

    @Test
    void anUnreadableRootFailsTheProject() throws Exception {
        IndexedProjectFixture project = project(ProjectScanners.withDefaults());
        project.write("A.txt", "a");
        project.index();
        try (UnreadableEntries denied = UnreadableEntries.deny(project.root)) {
            assertEquals("Racine du projet illisible",
                    assertThrows(IOException.class, project::index).getMessage());
            assertEquals(IndexStatus.FAILED, project.status());
        }
    }

    @Test
    void anAccessLostBetweenTheTwoScansFailsTheProject() throws Exception {
        try (DenyingAnalyzer analyzer = new DenyingAnalyzer()) {
            IndexedProjectFixture project =
                    new IndexedProjectFixture(temporaryDirectory, ProjectScanners.withDefaults(), analyzer);
            // Le fichier perdu précède, dans l'ordre de publication, celui dont l'analyse retire les droits.
            project.write("a.txt", "a");
            project.write("b.java", "class Beta {}\n");
            analyzer.target = project.root.resolve("a.txt");

            IOException failure = assertThrows(IOException.class, project::index);

            assertEquals("Le repository a changé pendant l'indexation ; un rebuild est requis", failure.getMessage());
            assertEquals(IndexStatus.FAILED, project.status());
        }
    }

    @Test
    void aFileModifiedBetweenItsScanAndItsPublicationFailsTheProjectAndIsNamed() throws Exception {
        Path[] target = new Path[1];
        IndexedProjectFixture project = new IndexedProjectFixture(temporaryDirectory, ProjectScanners.withDefaults(),
                new ModifyingAnalyzer(target));
        project.write("a.java", "class Alpha {}\n");
        project.write("app/[id]/b.txt", "b");
        target[0] = project.root.resolve("app/[id]/b.txt");

        ProjectReadException failure = assertThrows(ProjectReadException.class, project::index);

        assertEquals("Le fichier a changé pendant l'indexation : app/[id]/b.txt", failure.publicMessage());
        assertEquals(IndexStatus.FAILED, project.status());
    }

    /** Modifie un fichier pendant l'analyse d'un autre, qui le précède. */
    private record ModifyingAnalyzer(Path[] target) implements LanguageAnalyzer {
        @Override
        public boolean supports(Path file) {
            return file.toString().endsWith(".java");
        }

        @Override
        public AnalysisResult analyze(Path projectRoot, Path file) throws IOException {
            Files.writeString(target[0], "modifié");
            return new AnalysisResult(file, "java", List.of(), List.of());
        }

        @Override
        public AnalysisResult analyze(Path projectRoot, Path file, String content) throws IOException {
            return analyze(projectRoot, file);
        }
    }

    @Test
    void anotherLanguageOrCategoryAloneMakesTheIndexStale() throws Exception {
        IndexedProjectFixture project = project(ProjectScanners.withDefaults());
        project.write("a.yml", "nom: a\n");
        project.write("b.txt", "b\n");
        project.write("c.txt", "c\n");
        project.index();
        String expected = project.content();
        project.overwriteIndexedFile("a.yml", "language", "text");
        project.overwriteIndexedFile("b.txt", "category", "OTHER");

        IndexFreshness freshness = project.freshness();
        assertEquals(new IndexFreshness(true, 0, 2, 0, freshness.lastIndexedAt()), freshness);

        assertEquals(2, project.index().changedFiles());
        assertEquals(expected, project.content());
        assertFalse(project.freshness().stale());
    }

    private IndexedProjectFixture project(ProjectScanner scanner) throws Exception {
        return new IndexedProjectFixture(temporaryDirectory, scanner, new JavaParserLanguageAnalyzer());
    }

    /** Retire l'accès à un fichier pendant l'analyse d'un autre, donc entre les deux scans. */
    private static final class DenyingAnalyzer implements LanguageAnalyzer, AutoCloseable {
        private Path target;
        private UnreadableEntries denied;

        @Override
        public boolean supports(Path file) {
            return file.toString().endsWith(".java");
        }

        @Override
        public AnalysisResult analyze(Path projectRoot, Path file) throws IOException {
            denied = UnreadableEntries.deny(target);
            return new AnalysisResult(file, "java", List.of(), List.of());
        }

        @Override
        public AnalysisResult analyze(Path projectRoot, Path file, String content) throws IOException {
            return analyze(projectRoot, file);
        }

        @Override
        public void close() throws IOException {
            if (denied != null) {
                denied.close();
            }
        }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void aRootThatCanBeListedButNotTraversedFailsTheProject() throws Exception {
        IndexedProjectFixture project = project(ProjectScanners.withDefaults());
        project.write("A.txt", "a");
        project.index();
        try (UnreadableEntries denied = UnreadableEntries.denyTraversal(project.root)) {
            assertEquals("Racine du projet illisible",
                    assertThrows(IOException.class, project::index).getMessage());
            assertEquals(IndexStatus.FAILED, project.status());
            assertEquals(List.of("A.txt"), project.indexedPaths());
        }
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void aDirectoryThatCanBeListedButNotTraversedIsSkippedOnce() throws Exception {
        IndexedProjectFixture project = project(ProjectScanners.withDefaults());
        project.write("A.txt", "a");
        project.write("data/b.txt", "b");
        project.write("data/c.txt", "c");
        project.write("data/.gitignore", "c.txt\n");
        try (UnreadableEntries denied = UnreadableEntries.denyTraversal(project.root.resolve("data"))) {
            IndexingReport report = project.index();

            assertEquals(List.of("A.txt"), project.indexedPaths());
            assertEquals(1, report.skippedFiles());
            assertEquals(List.of("INDEX_ENTRY_UNREADABLE: entrée ignorée, accès refusé : data"),
                    project.published(report));
        }
    }

    @Test
    void anErrorOfTheVirtualMachineLeavesTheProjectFailedAndIsRethrown() throws Exception {
        OutOfMemoryError exhausted = new OutOfMemoryError("mémoire épuisée (essai)");
        IndexedProjectFixture project = new IndexedProjectFixture(
                temporaryDirectory, ProjectScanners.withDefaults(), new ErrorAnalyzer(exhausted));
        project.write("A.java", "class Alpha {}\n");

        assertSame(exhausted, assertThrows(OutOfMemoryError.class, project::index));
        assertEquals(IndexStatus.FAILED, project.status());
    }

    private record ErrorAnalyzer(Error error) implements LanguageAnalyzer {
        @Override
        public boolean supports(Path file) {
            return true;
        }

        @Override
        public AnalysisResult analyze(Path projectRoot, Path file) {
            throw error;
        }

        @Override
        public AnalysisResult analyze(Path projectRoot, Path file, String content) {
            throw error;
        }
    }
}
