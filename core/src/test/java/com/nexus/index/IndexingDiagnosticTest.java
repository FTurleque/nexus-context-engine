package com.nexus.index;

import com.nexus.exposure.PublicOutputProjection;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IndexingDiagnosticTest {

    @Test
    void anAggregateHasNeitherPathNorDetail() {
        IndexingDiagnostic diagnostic = new IndexingDiagnostic("INDEX_FILES_BINARY", "fichiers binaires non indexés : 3");

        assertNull(diagnostic.repositoryPath());
        assertNull(diagnostic.detail());
        assertEquals("INDEX_FILES_BINARY", diagnostic.code());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "index_entry", "INDEX ENTRY", "INDEX_", "_INDEX", "INDEX: X"})
    void refusesACodeThatIsNotAStableIdentifier(String code) {
        assertThrows(IllegalArgumentException.class, () -> new IndexingDiagnostic(code, "message"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/etc/passwd", "../voisin", "a//b"})
    void refusesAPathThatIsNotRelativeToTheRepository(String path) {
        assertThrows(IllegalArgumentException.class, () -> new IndexingDiagnostic("INDEX_X", "message", path, null));
    }

    @Test
    void codeAndMessageAreMandatory() {
        assertThrows(NullPointerException.class, () -> new IndexingDiagnostic(null, "message"));
        assertThrows(NullPointerException.class, () -> new IndexingDiagnostic("INDEX_X", null));
        assertThrows(IllegalArgumentException.class, () -> new IndexingDiagnostic("INDEX_X", " "));
    }

    @Test
    void theDetailedDiagnosticsOfACodeAreBoundedAndTheOthersCounted() {
        int limit = IndexingDiagnostic.MAX_DETAILED_PER_CODE;
        assertEquals(1_000, limit, "valeur documentée dans indexing-pipeline.md");
        IndexingDiagnostic aggregate = new IndexingDiagnostic("INDEX_FILES_BINARY", "fichiers binaires non indexés : 3");
        List<IndexingDiagnostic> atTheLimit = new ArrayList<>(entries("INDEX_X", limit));
        atTheLimit.add(aggregate);
        assertEquals(atTheLimit, report(atTheLimit).diagnostics());

        List<IndexingDiagnostic> beyond = new ArrayList<>(entries("INDEX_Y", limit + 2));
        beyond.addAll(entries("INDEX_X", limit + 1));
        beyond.add(aggregate);

        List<IndexingDiagnostic> expected = new ArrayList<>(entries("INDEX_Y", limit));
        expected.addAll(entries("INDEX_X", limit));
        expected.add(aggregate);
        expected.add(new IndexingDiagnostic("INDEX_X", "autres diagnostics non détaillés : 1"));
        expected.add(new IndexingDiagnostic("INDEX_Y", "autres diagnostics non détaillés : 2"));
        assertEquals(expected, report(beyond).diagnostics());
    }

    @Test
    void aReportBeyondThePublicLimitOfValuesIsStillPublished() {
        ProjectDescriptor project = new ProjectDescriptor(UUID.randomUUID(), "fixture",
                Path.of("project").toAbsolutePath(), ProjectSourceType.LOCAL, Set.of(), Set.of(), null, IndexStatus.READY);

        List<String> published = PublicOutputProjection.index(project, report(entries("INDEX_X", 100_001)))
                .report().diagnostics();

        assertEquals(IndexingDiagnostic.MAX_DETAILED_PER_CODE + 1, published.size());
        assertEquals("INDEX_X: autres diagnostics non détaillés : "
                + (100_001 - IndexingDiagnostic.MAX_DETAILED_PER_CODE), published.getLast());
    }

    private static List<IndexingDiagnostic> entries(String code, int count) {
        return IntStream.range(0, count)
                .mapToObj(index -> new IndexingDiagnostic(code, "entrée ignorée", "f" + index, null)).toList();
    }

    private static IndexingReport report(List<IndexingDiagnostic> diagnostics) {
        return new IndexingReport(UUID.randomUUID(), 0, 0, 0, false,
                IndexStatistics.of(Map.of(), 0, 0), Duration.ZERO, 0, diagnostics);
    }
}
