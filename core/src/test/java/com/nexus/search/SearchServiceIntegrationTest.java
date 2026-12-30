package com.nexus.search;

import com.nexus.config.NexusPaths;
import com.nexus.index.IndexRepository;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.index.markdown.MarkdownLanguageAnalyzer;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRegistry;
import com.nexus.project.ProjectRepository;
import com.nexus.ranking.DeterministicContextRanker;
import com.nexus.ranking.RankedCandidate;
import com.nexus.ranking.SemanticHybridContextRanker;
import com.nexus.ranking.graph.GraphCandidateEnricher;
import com.nexus.search.candidate.SearchSignals;
import com.nexus.search.lucene.LuceneFileSearchStrategy;
import com.nexus.search.lucene.LuceneSearchIndex;
import com.nexus.search.semantic.EmbeddingProvider;
import com.nexus.search.semantic.EmbeddingProviderUnavailableException;
import com.nexus.search.semantic.SemanticIndexingServices;
import com.nexus.search.semantic.SemanticSearchStrategies;
import com.nexus.search.semantic.lucene.LuceneSemanticSearchIndex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchServiceIntegrationTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void combinesLexicalSymbolAndGraphSignalsDeterministically() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("project"));
        write(projectRoot, "src/main/java/demo/pdf/PdfUploadService.java", """
                package demo.pdf;

                import demo.storage.DocumentRepository;

                public class PdfUploadService {
                    private final DocumentRepository repository = new DocumentRepository();

                    public void uploadPdf(byte[] content) {
                        repository.saveDocument(content);
                    }
                }
                """);
        write(projectRoot, "src/main/java/demo/storage/DocumentRepository.java", """
                package demo.storage;

                public class DocumentRepository {
                    public void saveDocument(byte[] content) {
                    }
                }
                """);
        write(projectRoot, "src/main/java/demo/web/UnrelatedController.java", """
                package demo.web;

                public class UnrelatedController {
                    public void health() {
                    }
                }
                """);

        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectDescriptor project = new ProjectRegistry(projectRepository).register(projectRoot, "demo");
        LuceneSearchIndex searchIndex = new LuceneSearchIndex(paths);

        ProjectIndexingServices.of(
                projectRepository,
                indexRepository,
                ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer()),
                searchIndex).index(project.id());

        SearchService service = new SearchService(
                List.of(
                        new LuceneFileSearchStrategy(searchIndex),
                        new SymbolSearchStrategy(indexRepository)),
                List.of(new GraphCandidateEnricher(indexRepository)),
                new DeterministicContextRanker());

        List<RankedCandidate> first = service.search(projectRepository.findById(project.id()).orElseThrow(), "upload PDF", 10, true);
        List<RankedCandidate> second = service.search(projectRepository.findById(project.id()).orElseThrow(), "upload PDF", 10, true);

        assertFalse(first.isEmpty());
        assertTrue(first.getFirst().candidate().path().endsWith("PdfUploadService.java"));
        assertEquals(
                first.stream().map(candidate -> candidate.candidate().id()).toList(),
                second.stream().map(candidate -> candidate.candidate().id()).toList());
        assertEquals(
                first.stream().map(RankedCandidate::score).toList(),
                second.stream().map(RankedCandidate::score).toList());

        RankedCandidate repositoryCandidate = first.stream()
                .filter(candidate -> candidate.candidate().path().endsWith("DocumentRepository.java"))
                .findFirst()
                .orElseThrow();
        assertTrue(repositoryCandidate.candidate().signals().getOrDefault(SearchSignals.GRAPH, 0.0d) > 0.0d);
        assertTrue(repositoryCandidate.reasons().stream().anyMatch(reason -> reason.contains("graphe")));

        List<RankedCandidate> fuzzy = service.search(projectRepository.findById(project.id()).orElseThrow(), "DocumntRepository", 5, true);
        assertFalse(fuzzy.isEmpty());
        assertNotNull(fuzzy.getFirst().candidate().symbol());
        assertEquals("DocumentRepository", fuzzy.getFirst().candidate().symbol().name());
        assertTrue(fuzzy.getFirst().candidate().signals().getOrDefault(SearchSignals.SYMBOL_FUZZY, 0.0d) >= 0.62d);
    }

    @Test
    void explainsTheFallbackToASingleTerm() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("fallback"));
        write(projectRoot, "docs/orders.md", "Le service OrderService traite les commandes.\n");
        write(projectRoot, "docs/other.md", "Page sans rapport.\n");
        IndexedProject indexed = indexed(projectRoot);

        List<RankedCandidate> explained = indexed.search("OrderService timeout", true);

        assertEquals(1, explained.size());
        assertTrue(explained.getFirst().candidate().path().endsWith("orders.md"));
        List<String> fallbackReasons = fallbackReasons(explained);
        assertEquals(List.of("repli lexical : un seul terme de la requête trouvé"), fallbackReasons);
        List<RankedCandidate> plain = indexed.search("OrderService timeout", false);
        assertEquals(List.of(), plain.getFirst().reasons());
        assertEquals(explained.getFirst().score(), plain.getFirst().score());
        assertEquals(plain.getFirst().components(), explained.getFirst().components(),
                "le repli n'ajoute aucune composante de score");
    }

    @Test
    void doesNotExplainAFallbackWhenADocumentHoldsTwoTerms() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("coordinated"));
        write(projectRoot, "docs/both.md", "order timeout\n");
        write(projectRoot, "docs/one.md", "order\n");

        List<RankedCandidate> results = indexed(projectRoot).search("order timeout", true);

        assertFalse(results.isEmpty());
        assertEquals(List.of(), fallbackReasons(results));
    }

    @Test
    void aSymbolFoundBesideASingleTermFallbackDoesNotCarryItsReason() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("fallback-symbol"));
        write(projectRoot, "docs/delays.md", "Le timeout est de 30 secondes.\n");
        write(projectRoot, "src/OrderService.java", "class OrderService {}\n");

        List<RankedCandidate> results = indexed(projectRoot).search("OrderServise timeout", true);

        assertEquals(List.of("delays.md", "OrderService.java"),
                results.stream().map(result -> result.candidate().path().getFileName().toString()).toList());
        RankedCandidate lexical = results.getFirst();
        RankedCandidate symbol = results.getLast();
        assertEquals("repli lexical : un seul terme de la requête trouvé", lexical.reasons().getLast());
        assertEquals(Map.of(SearchSignals.LEXICAL, 0.40d), lexical.components());
        assertEquals(0.40d, lexical.score());
        assertNotNull(symbol.candidate().symbol());
        assertEquals(List.of(), fallbackReasons(List.of(symbol)));
    }

    @Test
    void theFallbackStaysExplainedAfterTheSemanticFusion() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("fallback-fusion"));
        write(projectRoot, "docs/orders.md", "Le service OrderService traite les commandes.\n");
        write(projectRoot, "docs/other.md", "Page sans rapport.\n");
        SemanticProject semantic = semantic(projectRoot);

        List<RankedCandidate> results = semantic.search(new FixedProvider("model-a", false),
                "OrderService timeout", true);

        assertEquals(2, results.size());
        assertTrue(results.stream().allMatch(result ->
                result.components().containsKey(SemanticHybridContextRanker.SEMANTIC_RRF_COMPONENT)));
        for (RankedCandidate result : results) {
            boolean lexical = result.candidate().path().endsWith("orders.md");
            assertEquals(lexical ? List.of("repli lexical : un seul terme de la requête trouvé") : List.of(),
                    fallbackReasons(List.of(result)));
        }
        assertEquals(List.of(), semanticAbsences(results), "le signal est disponible");
    }

    @Test
    void everyResultExplainsWhyTheSemanticSignalIsMissing() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("semantic-absent"));
        write(projectRoot, "docs/first.md", "order timeout\n");
        write(projectRoot, "docs/second.md", "order timeout plus long\n");
        SemanticProject semantic = semantic(projectRoot);
        FixedProvider otherModel = new FixedProvider("model-b", false);

        List<RankedCandidate> incompatible = semantic.search(otherModel, "order timeout", true);
        List<RankedCandidate> unavailable = semantic.search(
                new FixedProvider("model-a", true), "order timeout", true);
        List<RankedCandidate> plain = semantic.search(otherModel, "order timeout", false);

        String reindex = "signal sémantique absent : index sémantique absent ou incompatible, réindexez le projet";
        String provider = "signal sémantique absent : fournisseur d'embeddings indisponible";
        assertEquals(List.of(reindex, reindex), semanticAbsences(incompatible));
        assertEquals(List.of(provider, provider), semanticAbsences(unavailable));
        assertEquals(2, plain.size());
        assertTrue(plain.stream().allMatch(result -> result.reasons().isEmpty()));
        assertEquals(incompatible.stream().map(RankedCandidate::candidate).toList(),
                plain.stream().map(RankedCandidate::candidate).toList());
        assertEquals(incompatible.stream().map(RankedCandidate::score).toList(),
                plain.stream().map(RankedCandidate::score).toList());
    }

    private static List<String> semanticAbsences(List<RankedCandidate> results) {
        return results.stream()
                .flatMap(result -> result.reasons().stream())
                .filter(reason -> reason.contains("signal sémantique absent"))
                .toList();
    }

    @Test
    void anImplementationOfTheFoundContractReceivesAGraphSignalWithoutAnyImport() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("structural"));
        write(projectRoot, "src/PaymentGateway.java", """
                package pay;
                /** Settles a reconciliation. */
                interface PaymentGateway {}
                """);
        write(projectRoot, "src/StripeGateway.java", """
                package pay;
                class StripeGateway implements PaymentGateway {}
                """);
        write(projectRoot, "src/Clock.java", """
                package pay;
                class Clock {}
                """);

        List<RankedCandidate> results = indexed(projectRoot).search("reconciliation", true);

        assertEquals(
                List.of("PaymentGateway.java", "StripeGateway.java"),
                results.stream().map(result -> result.candidate().path().getFileName().toString()).toList());
        RankedCandidate implementation = results.getLast();
        assertEquals(Set.of(SearchSignals.GRAPH), implementation.candidate().signals().keySet());
        assertTrue(implementation.reasons().stream().anyMatch(reason -> reason.contains("graphe")),
                implementation.reasons().toString());
    }

    private static List<String> fallbackReasons(List<RankedCandidate> results) {
        return results.stream()
                .flatMap(result -> result.reasons().stream())
                .filter(reason -> reason.contains("repli lexical"))
                .toList();
    }

    private IndexedProject indexed(Path projectRoot) throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectRegistry registry = new ProjectRegistry(projectRepository);
        ProjectDescriptor project = registry.register(projectRoot, "indexed");
        LuceneSearchIndex searchIndex = new LuceneSearchIndex(paths);
        ProjectIndexingServices.of(projectRepository, indexRepository, ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer(), new MarkdownLanguageAnalyzer()), searchIndex)
                .index(project.id());
        SearchService service = new SearchService(
                List.of(new LuceneFileSearchStrategy(searchIndex), new SymbolSearchStrategy(indexRepository)),
                List.of(new GraphCandidateEnricher(indexRepository)),
                new DeterministicContextRanker());
        return new IndexedProject(service, registry.get(project.id()));
    }

    private record IndexedProject(SearchService service, ProjectDescriptor project) {
        private List<RankedCandidate> search(String query, boolean explain) throws IOException {
            return service.search(project, query, 10, explain);
        }
    }

    /** Projet indexé avec le modèle {@code model-a}, cherché avec le fournisseur choisi par le test. */
    private SemanticProject semantic(Path projectRoot) throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectRegistry registry = new ProjectRegistry(projectRepository);
        ProjectDescriptor project = registry.register(projectRoot, "semantic");
        LuceneSearchIndex searchIndex = new LuceneSearchIndex(paths);
        LuceneSemanticSearchIndex semanticIndex = new LuceneSemanticSearchIndex(paths, 2);
        ProjectIndexingServices.withSemantic(projectRepository, indexRepository, ProjectScanners.withDefaults(),
                List.of(new MarkdownLanguageAnalyzer()), searchIndex, List.of(), List.of(),
                SemanticIndexingServices.of(new FixedProvider("model-a", false), semanticIndex))
                .index(project.id());
        return new SemanticProject(registry.get(project.id()), indexRepository, searchIndex, semanticIndex);
    }

    private record SemanticProject(ProjectDescriptor project, IndexRepository indexRepository,
            LuceneSearchIndex searchIndex, LuceneSemanticSearchIndex semanticIndex) {
        private List<RankedCandidate> search(EmbeddingProvider provider, String query, boolean explain)
                throws IOException {
            return new SearchService(
                    List.of(new LuceneFileSearchStrategy(searchIndex),
                            SemanticSearchStrategies.of(provider, semanticIndex, indexRepository)),
                    List.of(),
                    new SemanticHybridContextRanker()).search(project, query, 10, explain);
        }
    }

    private record FixedProvider(String modelId, boolean unavailable) implements EmbeddingProvider {
        @Override
        public int dimensions() {
            return 2;
        }

        @Override
        public float[] embed(String text) throws IOException {
            if (unavailable) {
                throw new EmbeddingProviderUnavailableException("fournisseur de test arrêté");
            }
            return new float[] {1.0f, 0.0f};
        }
    }

    private static void write(Path root, String relativePath, String content) throws Exception {
        Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
