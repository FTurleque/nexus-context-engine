package com.nexus.search;

import com.nexus.config.NexusPaths;
import com.nexus.index.IndexRepository;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRegistry;
import com.nexus.project.ProjectRepository;
import com.nexus.ranking.graph.GraphCandidateEnricher;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.search.candidate.SearchSignals;
import com.nexus.search.lucene.LuceneFileSearchStrategy;
import com.nexus.search.lucene.LuceneSearchIndex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Chaque source de candidats marque ceux d'un fichier de test, et eux seuls (BE-0101). */
class TestFileMarkingTest {

    private static final String SOURCE = "src/main/java/demo/OrderService.java";
    private static final String TEST = "src/test/java/demo/checks/OrderServiceTest.java";

    @TempDir
    Path temporaryDirectory;

    @Test
    void lexicalSymbolAndGraphCandidatesCarryTheTestMark() throws Exception {
        Path root = Files.createDirectories(temporaryDirectory.resolve("project"));
        write(root, SOURCE, """
                package demo;

                public class OrderService {
                }
                """);
        write(root, TEST, """
                package demo.checks;

                import demo.OrderService;

                class OrderServiceTest {
                    OrderService service;
                }
                """);
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projects = new SqliteProjectRepository(database);
        IndexRepository index = new SqliteIndexRepository(database);
        ProjectRegistry registry = new ProjectRegistry(projects);
        ProjectDescriptor registered = registry.register(root, "demo");
        LuceneSearchIndex lucene = new LuceneSearchIndex(paths);
        ProjectIndexingServices.of(projects, index, ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer()), lucene).index(registered.id());
        ProjectDescriptor project = registry.get(registered.id());

        assertMarks(new LuceneFileSearchStrategy(lucene).search(project, "OrderService", 10));
        assertMarks(new SymbolSearchStrategy(index).search(project, "OrderService", 10));

        SearchCandidate seed = new LuceneFileSearchStrategy(lucene).search(project, "OrderService", 10).stream()
                .filter(candidate -> candidate.path().endsWith(SOURCE))
                .findFirst()
                .orElseThrow();
        List<SearchCandidate> reached = new GraphCandidateEnricher(index).enrich(project, List.of(
                new SearchCandidate(seed.id(), seed.type(), seed.path(), null, seed.excerpt(),
                        Map.of(SearchSignals.LEXICAL, 1.0d))));
        assertTrue(reached.stream()
                .anyMatch(candidate -> candidate.signals().containsKey(SearchSignals.GRAPH) && candidate.testFile()));
        assertMarks(reached);
    }

    private static void assertMarks(List<SearchCandidate> candidates) {
        assertTrue(candidates.stream().anyMatch(candidate -> candidate.path().endsWith(TEST)));
        assertTrue(candidates.stream().anyMatch(candidate -> candidate.path().endsWith(SOURCE)));
        candidates.forEach(candidate -> {
            if (candidate.path().endsWith(TEST)) {
                assertTrue(candidate.testFile(), candidate.id());
            } else {
                assertFalse(candidate.testFile(), candidate.id());
            }
        });
    }

    private static void write(Path root, String relativePath, String content) throws Exception {
        Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
