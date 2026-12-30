package com.nexus.index;

import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.project.IndexStatus;
import com.nexus.testsupport.DeeplyNestedJava;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Capacité {@code project-indexing-pipeline} : un fichier refusé par son analyseur reste indexé sans symboles. */
class AnalysisRefusalIndexingTest {

    private static final String INVALID = "class Casse { void motRepere( }\n";

    @TempDir
    Path temporaryDirectory;

    @Test
    void anInvalidFileKeepsItsTextAndTheOtherFilesKeepTheirSymbols() throws Exception {
        IndexedProjectFixture project = project(AnalysisLimits.defaults());
        project.write("A.java", "class Alpha {}\n");
        project.write("B.java", "class Beta {}\n");
        project.index();
        project.write("Casse.java", INVALID);

        IndexingReport report = project.index();

        assertEquals(IndexStatus.READY, project.status());
        assertEquals(List.of("Alpha", "Beta"), project.symbolNames());
        assertTrue(project.finds("motRepere"));
        assertEquals(List.of("INDEX_ANALYSIS_REFUSED: fichier indexé sans symboles : Casse.java"
                + " (syntaxe Java 21 invalide, 1 problème(s))"), project.published(report));
        assertEquals(List.of(), project.index().diagnostics(), "le fichier inchangé n'est pas analysé de nouveau");
    }

    @Test
    void aFileAtTheSymbolLimitKeepsItsSymbolsAndOneMoreLosesThemAll() throws Exception {
        IndexedProjectFixture project = project(new AnalysisLimits(2, 10));
        project.write("Dense.java", "class Dense { void first() {} }\n");
        assertEquals(List.of(), project.index().diagnostics());
        assertEquals(List.of("Dense", "first"), project.symbolNames());

        project.write("Dense.java", "class Dense { void first() {} void second() {} }\n");
        IndexingReport report = project.index();

        assertEquals(IndexStatus.READY, project.status());
        assertEquals(List.of(), project.symbolNames());
        assertEquals(List.of("Dense.java"), project.indexedPaths());
        assertEquals(List.of("INDEX_ANALYSIS_REFUSED: fichier indexé sans symboles : Dense.java"
                + " (plus de 2 symboles par fichier)"), project.published(report));
    }

    @Test
    void anExpressionThatExhaustsTheStackIsRefusedAloneAndTheNextFileIsAnalysed() throws Exception {
        IndexedProjectFixture project = project(AnalysisLimits.defaults());
        project.write("A.java", DeeplyNestedJava.source("Deep"));
        project.write("B.java", "class Beta {}\n");

        IndexingReport report = project.index();

        assertEquals(IndexStatus.READY, project.status());
        assertEquals(List.of("Beta"), project.symbolNames());
        assertEquals(List.of("INDEX_ANALYSIS_REFUSED: fichier indexé sans symboles : A.java"
                + " (imbrication trop profonde pour l'analyseur Java)"), project.published(report));
    }

    @Test
    void aValidFileThatBecomesInvalidLosesItsSymbolsInBothIndexingModes() throws Exception {
        IndexedProjectFixture project = project(AnalysisLimits.defaults());
        project.write("A.java", "import java.util.List;\nclass Alpha {}\n");
        project.write("B.java", "import java.util.Map;\nclass Beta {}\n");
        project.index();
        project.write("A.java", "import java.util.List;\nclass Alpha { void run( }\n");

        IndexingReport incremental = project.index();
        assertFalse(incremental.fullSearchRebuild());
        assertEquals(List.of("Beta"), project.symbolNames());
        String afterIncremental = project.content();
        project.rebuild();

        assertEquals(List.of("Beta"), project.symbolNames());
        assertEquals(afterIncremental, project.content());
        assertEquals(1, incremental.statistics().relations(), "les imports du fichier refusé sont retirés");
    }

    @Test
    void anyOtherAnalyzerErrorStillFailsTheProject() throws Exception {
        LanguageAnalyzer broken = new LanguageAnalyzer() {
            @Override
            public boolean supports(Path file) {
                return true;
            }

            @Override
            public AnalysisResult analyze(Path projectRoot, Path file) throws IOException {
                throw new IOException("analyseur en panne");
            }

            @Override
            public AnalysisResult analyze(Path projectRoot, Path file, String content) throws IOException {
                return analyze(projectRoot, file);
            }
        };
        IndexedProjectFixture project =
                new IndexedProjectFixture(temporaryDirectory, ProjectScanners.withDefaults(), broken);
        project.write("A.java", "class Alpha {}\n");

        assertEquals("analyseur en panne", assertThrows(IOException.class, project::index).getMessage());
        assertEquals(IndexStatus.FAILED, project.status());
    }

    private IndexedProjectFixture project(AnalysisLimits limits) throws Exception {
        return new IndexedProjectFixture(
                temporaryDirectory, ProjectScanners.withDefaults(), new JavaParserLanguageAnalyzer(limits));
    }
}
