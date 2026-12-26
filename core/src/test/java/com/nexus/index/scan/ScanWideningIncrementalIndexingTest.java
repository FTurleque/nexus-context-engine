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
        ProjectIndexingService delivered = service(projects, index, searchIndex, new ProjectScanner());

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

    private static ProjectIndexingService service(ProjectRepository projects, IndexRepository index,
            LuceneSearchIndex searchIndex, ProjectScanner scanner) {
        return ProjectIndexingServices.of(
                projects, index, scanner, List.of(new JavaParserLanguageAnalyzer()), searchIndex);
    }

    private static ScannedContent readJavaOnly(Path file, long maxBytes) throws IOException {
        return file.toString().endsWith(".java")
                ? ProjectScanner.readContent(file, maxBytes)
                : new ScannedContent(TextKind.BINARY, "", "", 0L);
    }
}
