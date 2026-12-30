package com.nexus.index.scan;

import com.nexus.config.NexusPaths;
import com.nexus.index.IndexRepository;
import com.nexus.index.IndexingReport;
import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.index.service.ProjectIndexingService;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRegistry;
import com.nexus.project.ProjectRepository;
import com.nexus.search.lucene.LuceneSearchIndex;
import com.nexus.security.ProjectFileLimits;
import com.nexus.security.ProjectTextDecoder.TextKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Un projet déjà indexé avec un scanner limité à {@code .java} reçoit les autres fichiers sans reconstruction. */
class ScanWideningIncrementalIndexingTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void anIncrementalIndexingAddsNewlyRecognizedFilesAndARebuildGoesBack() throws Exception {
        Path root = Files.createDirectory(temporaryDirectory.resolve("project"));
        Files.writeString(root.resolve("App.java"), "class App {}\n");
        Files.writeString(root.resolve("ci.yml"), "name: widening_marker\n");
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projects = new SqliteProjectRepository(database);
        IndexRepository index = new SqliteIndexRepository(database);
        LuceneSearchIndex searchIndex = new LuceneSearchIndex(paths);
        ProjectDescriptor project = new ProjectRegistry(projects).register(root, "widening");
        ProjectIndexingService javaOnly = service(projects, index, searchIndex, new ProjectScanner(
                ProjectFileLimits.DEFAULT_MAX_FILE_SIZE_BYTES, ProjectScanLimits.defaults(),
                ScanWideningIncrementalIndexingTest::readJavaOnly));
        ProjectIndexingService delivered = service(projects, index, searchIndex, ProjectScanners.withDefaults());

        assertEquals("{java=1}", javaOnly.index(project.id()).statistics().filesByLanguage().toString());

        IndexingReport widened = delivered.index(project.id());

        assertEquals(1, widened.changedFiles(), "App.java, inchangé, n'est pas réécrit");
        assertEquals(0, widened.removedFiles());
        assertFalse(widened.fullSearchRebuild());
        assertEquals("{java=1, yaml=1}", widened.statistics().filesByLanguage().toString());
        assertFalse(searchIndex.search(project.id(), "widening_marker", 5).isEmpty());

        IndexingReport rolledBack = javaOnly.rebuild(project.id());

        assertTrue(rolledBack.fullSearchRebuild());
        assertEquals(Set.of("App.java"), index.findFiles(project.id()).keySet());
        assertTrue(searchIndex.search(project.id(), "widening_marker", 5).isEmpty());
    }

    @Test
    void aFileWhoseLanguageChangesIsRewrittenWithoutAContentChange() throws Exception {
        Path root = Files.createDirectory(temporaryDirectory.resolve("project"));
        Files.writeString(root.resolve("tool"), "#!/usr/bin/env python3\nprint('a')\n");
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projects = new SqliteProjectRepository(database);
        IndexRepository index = new SqliteIndexRepository(database);
        LuceneSearchIndex searchIndex = new LuceneSearchIndex(paths);
        ProjectDescriptor project = new ProjectRegistry(projects).register(root, "language");
        ProjectIndexingService withoutShebang = service(projects, index, searchIndex, new ProjectScanner(
                ProjectFileLimits.DEFAULT_MAX_FILE_SIZE_BYTES, ProjectScanLimits.defaults(),
                (file, maxBytes, debit) -> {
                    ScannedContent content = ProjectScanner.readContent(file, maxBytes, debit);
                    return new ScannedContent(content.kind(), content.sha256(), "");
                }));
        ProjectIndexingService delivered = service(projects, index, searchIndex, ProjectScanners.withDefaults());
        assertEquals(Set.of("text"), withoutShebang.index(project.id()).statistics().filesByLanguage().keySet());

        assertEquals("{python=1}", delivered.index(project.id()).statistics().filesByLanguage().toString());
        assertEquals(0, delivered.index(project.id()).changedFiles());
    }

    private static ProjectIndexingService service(ProjectRepository projects, IndexRepository index,
            LuceneSearchIndex searchIndex, ProjectScanner scanner) {
        return ProjectIndexingServices.of(
                projects, index, scanner, List.of(new JavaParserLanguageAnalyzer()), searchIndex);
    }

    private static ScannedContent readJavaOnly(Path file, long maxBytes, ProjectScanner.ReadDebit debit)
            throws IOException {
        return file.toString().endsWith(".java")
                ? ProjectScanner.readContent(file, maxBytes, debit)
                : new ScannedContent(TextKind.BINARY, "", "");
    }
}
