package com.nexus.index;

import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.project.IndexStatus;
import com.nexus.testsupport.WindowsJunctions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Une jonction interne au projet est parcourue : chaque fichier porte le chemin parcouru, pas sa cible. */
@EnabledOnOs(OS.WINDOWS)
class JunctionIndexingTest {

    @TempDir
    Path temporaryDirectory;

    private IndexedProjectFixture project;

    @BeforeEach
    void linkADirectoryOfTheProject() throws Exception {
        project = new IndexedProjectFixture(temporaryDirectory, ProjectScanners.withDefaults(), new JavaParserLanguageAnalyzer());
        project.write("real/A.java", "import java.util.List;\nclass Alpha {}\n");
        WindowsJunctions.create(project.root.resolve("link"), project.root.resolve("real"));
    }

    @Test
    void eachPathIsIndexedOnce() throws Exception {
        project.index();

        assertEquals(IndexStatus.READY, project.status());
        assertEquals(List.of("link/A.java", "real/A.java"), project.indexedPaths());
        assertTrue(project.content().contains("link/A.java"));
        assertEquals(0, project.index().changedFiles());
    }

    @Test
    void theRulesApplyToTheTraversedPath() throws Exception {
        project.write(".nexusignore", "real/\n.nexusignore\n");
        project.index();
        assertEquals(List.of("link/A.java"), project.indexedPaths());

        project.write(".nexusignore", "link/\n.nexusignore\n");
        project.index();
        assertEquals(List.of("real/A.java"), project.indexedPaths());
    }

    @Test
    void anIgnoreFileBehindTheJunctionAppliesToTheTraversedPath() throws Exception {
        project.write("real/.nexusignore", "prive.txt\n.nexusignore\n");
        project.write("real/prive.txt", "FAKE");
        project.index();

        assertEquals(List.of("link/A.java", "real/A.java"), project.indexedPaths());
    }

    @Test
    void aDiagnosticNamesTheTraversedPath() throws Exception {
        project = new IndexedProjectFixture(temporaryDirectory, ProjectScanners.withMaxFileSize(10L));

        assertEquals(List.of("link/A.java", "real/A.java"),
                project.index().diagnostics().stream().map(IndexingDiagnostic::repositoryPath).toList());
    }

    @Test
    void aModifiedFileGivesTheSameIndexInBothIndexingModes() throws Exception {
        project.index();
        project.write("real/A.java", "import java.util.Map;\nclass Beta {}\n");

        IndexingReport incremental = project.index();

        assertFalse(incremental.fullSearchRebuild());
        assertEquals(2, incremental.changedFiles());
        String afterIncremental = project.content();
        project.rebuild();
        assertEquals(afterIncremental, project.content());
    }

    @Test
    void aJunctionThatLeavesTheProjectIsSkippedAlone() throws Exception {
        Path outside = Files.createDirectories(temporaryDirectory.resolve("outside"));
        Files.writeString(outside.resolve("b.txt"), "b");

        assertSkippedAlone("externe", outside);
    }

    @Test
    void aJunctionToOneOfItsAncestorsIsSkippedAlone() throws Exception {
        assertSkippedAlone("real/boucle", project.root.resolve("real"));
        assertSkippedAlone("real/racine", project.root);
    }

    @Test
    void aJunctionWhoseTargetNoLongerExistsIsSkippedAlone() throws Exception {
        Path target = Files.createDirectory(project.root.resolve("disparu"));
        Path junction = project.root.resolve("morte");
        WindowsJunctions.create(junction, target);
        Files.delete(target);
        try {
            IndexingReport report = project.index();

            assertEquals(IndexStatus.READY, project.status());
            assertEquals(List.of("link/A.java", "real/A.java"), project.indexedPaths());
            assertEquals(List.of("INDEX_ENTRY_UNSAFE: entrée ignorée, chemin refusé : morte"
                    + " (jonction sans répertoire cible accessible)"), project.published(report));

            project.write(".gitignore", "morte/\n.gitignore\n");
            assertEquals(List.of(), project.index().diagnostics());
        } finally {
            Files.delete(junction);
        }
    }

    @Test
    void aJunctionThatNeverReachesADirectoryIsSkippedAlone() throws Exception {
        Path itself = project.root.resolve("soi");
        Path first = project.root.resolve("un");
        Path second = project.root.resolve("deux");
        Path toFile = project.root.resolve("fichier");
        List<Path> junctions = List.of(itself, first, second, toFile);
        try {
            WindowsJunctions.create(itself, itself);
            WindowsJunctions.create(first, second);
            WindowsJunctions.create(second, first);
            WindowsJunctions.create(toFile, project.root.resolve("real/A.java"));

            IndexingReport report = project.index();

            assertEquals(IndexStatus.READY, project.status());
            assertEquals(List.of("link/A.java", "real/A.java"), project.indexedPaths());
            for (Path junction : junctions) {
                assertTrue(project.published(report).contains("INDEX_ENTRY_UNSAFE: entrée ignorée, chemin refusé : "
                        + junction.getFileName() + " (jonction sans répertoire cible accessible)"), project.published(report).toString());
            }
        } finally {
            for (Path junction : junctions) {
                Files.deleteIfExists(junction);
            }
        }
    }

    @Test
    void anIgnoredJunctionThatLeavesTheProjectIsNotReported() throws Exception {
        project.write(".gitignore", "externe/\n.gitignore\n");
        Path junction = project.root.resolve("externe");
        WindowsJunctions.create(junction, Files.createDirectories(temporaryDirectory.resolve("outside")));
        try {
            assertEquals(List.of(), project.index().diagnostics());
        } finally {
            Files.delete(junction);
        }
    }

    @Test
    void theBuiltInExclusionsAlsoApplyToTheRealPath() throws Exception {
        project.write(".kube/config.txt", "FAKE");
        project.write(".docker/config.json", "{}");
        project.write(".docker/notes.txt", "n");
        WindowsJunctions.create(project.root.resolve("k"), project.root.resolve(".kube"));
        WindowsJunctions.create(project.root.resolve("d"), project.root.resolve(".docker"));

        IndexingReport report = project.index();

        assertEquals(List.of(".docker/notes.txt", "d/notes.txt", "link/A.java", "real/A.java"), project.indexedPaths());
        assertEquals(List.of("INDEX_FILES_SENSITIVE: fichiers sensibles non indexés : 2"), project.published(report));
    }

    /** La jonction est retirée avant le nettoyage du dossier temporaire, qui la parcourrait. */
    private void assertSkippedAlone(String junctionPath, Path target) throws Exception {
        Path junction = project.root.resolve(junctionPath);
        WindowsJunctions.create(junction, target);
        try {
            IndexingReport report = project.index();

            assertEquals(IndexStatus.READY, project.status());
            assertTrue(project.indexedPaths().containsAll(List.of("link/A.java", "real/A.java")));
            assertTrue(project.indexedPaths().stream().noneMatch(path -> path.contains("externe/")
                    || path.contains("boucle/") || path.contains("racine/")), project.indexedPaths().toString());
            assertTrue(project.published(report).contains("INDEX_ENTRY_UNSAFE: entrée ignorée, chemin refusé : "
                    + junctionPath + " (répertoire hors du projet ou déjà parcouru)"), project.published(report).toString());
        } finally {
            Files.delete(junction);
        }
    }
}
