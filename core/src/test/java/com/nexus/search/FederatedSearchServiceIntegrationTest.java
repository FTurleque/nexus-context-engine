package com.nexus.search;

import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import com.nexus.index.IndexRepository;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.index.service.ProjectIndexingService;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRegistry;
import com.nexus.project.ProjectRepository;
import com.nexus.ranking.DeterministicContextRanker;
import com.nexus.ranking.graph.GraphCandidateEnricher;
import com.nexus.search.lucene.LuceneFileSearchStrategy;
import com.nexus.search.lucene.LuceneSearchIndex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FederatedSearchServiceIntegrationTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void searchesExplicitProjectsPreservesProvenanceAndDiversifiesPaths() throws Exception {
        Path projectARoot = Files.createDirectories(temporaryDirectory.resolve("project-a"));
        Path projectBRoot = Files.createDirectories(temporaryDirectory.resolve("project-b"));
        write(projectARoot, "src/main/java/demo/a/BillingService.java", """
                package demo.a;
                public class BillingService {
                    public void reconcileInvoice() {}
                }
                """);
        write(projectBRoot, "src/main/java/demo/b/InvoiceRepository.java", """
                package demo.b;
                public class InvoiceRepository {
                    public void reconcileInvoice() {}
                }
                """);

        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectRegistry projectRegistry = new ProjectRegistry(projectRepository);
        ProjectDescriptor projectA = projectRegistry.register(projectARoot, "project-a");
        ProjectDescriptor projectB = projectRegistry.register(projectBRoot, "project-b");
        LuceneSearchIndex searchIndex = new LuceneSearchIndex(paths);
        ProjectIndexingService indexingService = ProjectIndexingServices.of(
                projectRepository,
                indexRepository,
                ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer()),
                searchIndex);
        indexingService.index(projectA.id());
        indexingService.index(projectB.id());

        SearchService searchService = new SearchService(
                List.of(
                        new LuceneFileSearchStrategy(searchIndex),
                        new SymbolSearchStrategy(indexRepository)),
                List.of(new GraphCandidateEnricher(indexRepository)),
                new DeterministicContextRanker());
        FederatedSearchService federatedSearchService = FederatedSearchServices.of(searchService);

        List<FederatedSearchHit> results = federatedSearchService.search(
                List.of(projectRegistry.get(projectA.id()), projectRegistry.get(projectB.id())),
                "reconcileInvoice",
                10,
                true);

        assertFalse(results.isEmpty());
        Set<java.util.UUID> projectIds = results.stream()
                .map(hit -> hit.project().id())
                .collect(Collectors.toSet());
        assertEquals(Set.of(projectA.id(), projectB.id()), projectIds);
        assertTrue(results.stream().allMatch(hit -> hit.rankedCandidate().candidate().path()
                .startsWith(hit.project().rootPath())));

        Set<String> projectPaths = results.stream()
                .map(hit -> hit.project().id() + ":" + hit.rankedCandidate().candidate().path().toAbsolutePath().normalize())
                .collect(Collectors.toSet());
        assertEquals(results.size(), projectPaths.size());

        List<FederatedSearchHit> projectAOnly = federatedSearchService.search(
                List.of(projectRegistry.get(projectA.id())),
                "reconcileInvoice",
                10,
                false);
        assertFalse(projectAOnly.isEmpty());
        assertTrue(projectAOnly.stream().allMatch(hit -> hit.project().id().equals(projectA.id())));

        List<FederatedSearchHit> deduplicatedScope = federatedSearchService.search(
                List.of(projectRegistry.get(projectA.id()), projectRegistry.get(projectA.id())),
                "reconcileInvoice",
                10,
                false);
        assertEquals(projectAOnly, deduplicatedScope);
    }

    @Test
    void theFallbackIsDecidedAndExplainedPerProject() throws Exception {
        Path fallbackRoot = Files.createDirectories(temporaryDirectory.resolve("fallback"));
        Path coordinatedRoot = Files.createDirectories(temporaryDirectory.resolve("coordinated"));
        write(fallbackRoot, "one.md", "order\n");
        write(coordinatedRoot, "both.md", "order timeout\n");
        write(coordinatedRoot, "one.md", "order\n");

        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        try (NexusApplication application = NexusApplication.create(paths)) {
            ProjectDescriptor fallback = application.registerProject(fallbackRoot, "fallback");
            ProjectDescriptor coordinated = application.registerProject(coordinatedRoot, "coordinated");
            application.index(fallback.id(), false, false);
            application.index(coordinated.id(), false, false);

            List<FederatedSearchHit> hits = application.searchAcrossProjects(
                    List.of(coordinated.id(), fallback.id()), "order timeout", 10, true).results();

            assertEquals(List.of("coordinated:both.md:false", "fallback:one.md:true"), hits.stream()
                    .map(hit -> hit.project().name()
                            + ":" + hit.rankedCandidate().candidate().path().getFileName()
                            + ":" + hit.rankedCandidate().reasons().stream()
                                    .anyMatch(reason -> reason.startsWith("repli lexical")))
                    .toList());
        }
    }

    @Test
    void rejectsAnEmptyProjectScope() {
        SearchService searchService = new SearchService(
                List.of(),
                List.of(),
                new DeterministicContextRanker());
        FederatedSearchService federatedSearchService = FederatedSearchServices.of(searchService);

        IllegalArgumentException exception = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> federatedSearchService.search(List.of(), "query", 10, false));

        assertEquals("La liste des projets ne peut pas être vide", exception.getMessage());
    }

    private static void write(Path root, String relativePath, String content) throws Exception {
        Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
