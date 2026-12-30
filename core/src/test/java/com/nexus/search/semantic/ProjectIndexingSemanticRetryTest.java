package com.nexus.search.semantic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.config.NexusPaths;
import com.nexus.index.AnalysisResult;
import com.nexus.index.CanonicalIndexFingerprint;
import com.nexus.index.IndexRepository;
import com.nexus.index.IndexStatistics;
import com.nexus.index.IndexingReport;
import com.nexus.index.LanguageAnalyzer;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.index.service.ProjectIndexingService;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRegistry;
import com.nexus.search.lucene.LuceneSearchIndex;
import com.nexus.search.semantic.lucene.LuceneSemanticSearchIndex;
import com.nexus.search.semantic.ollama.OllamaEmbeddingProvider;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AUD-PRF-02 : pendant l'indexation, un fournisseur Ollama (réel, derrière un serveur HTTP de bouclage) qui
 * répond 503 puis 200 laisse le projet {@code READY} avec ses trois index ; une indisponibilité persistante,
 * une erreur de contrat ou un HTTP 400 le laissent {@code FAILED}, sans reprise pour les deux dernières.
 * L'attente entre deux appels est factice : aucune attente réelle.
 */
class ProjectIndexingSemanticRetryTest {

    private static final int DIMENSIONS = 3;
    /** Code factice : le serveur se tait plus longtemps que le délai du fournisseur. */
    private static final int TIMEOUT_STATUS = 599;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path temporaryDirectory;

    private HttpServer server;
    /** Retient les réponses du code {@link #TIMEOUT_STATUS} jusqu'à la fin du test. */
    private final CountDownLatch releaseSilentResponses = new CountDownLatch(1);

    @AfterEach
    void stopServer() {
        releaseSilentResponses.countDown();
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void a503ThenA200IndexesTheProjectToReadyWithTwoCallsForTheBatch() throws Exception {
        Fixture fixture = fixture(List.of(call -> 503, call -> 200));

        IndexingReport report = fixture.service.index(fixture.project.id());

        assertEquals(IndexStatus.READY, fixture.registry.get(fixture.project.id()).indexStatus());
        assertEquals(IndexStatistics.of(Map.of("markdown", 3L), 0, 0), report.statistics());
        assertEquals(2, fixture.requests.get(), "deux appels HTTP pour l'unique lot");
        assertEquals(List.of(Duration.ofSeconds(2)), fixture.pauses);
        assertFalse(fixture.lucene.search(fixture.project.id(), "retrymarker", 5).isEmpty(), "index lexical");
        assertEquals(3, fixture.indexRepository.findFiles(fixture.project.id()).size(), "index structurel");
        assertEquals(1L, fixture.indexRepository.generation(fixture.project.id()));
        assertTrue(fixture.semantic.isCompatible(fixture.project.id(), fingerprint(fixture)), "index sémantique");
    }

    @Test
    void persistent503StopsAtTheMaximumCallsAndLeavesTheProjectFailedWithTheGenerationUnchanged() throws Exception {
        Fixture fixture = fixture(List.of(call -> 200));
        fixture.service.index(fixture.project.id());
        long generation = fixture.indexRepository.generation(fixture.project.id());
        String oldFingerprint = fingerprint(fixture);
        Map<String, com.nexus.index.IndexedFile> filesBefore = fixture.indexRepository.findFiles(fixture.project.id());
        fixture.requests.set(0);
        fixture.pauses.clear();
        fixture.script.set(call -> 503);
        writeDocuments(fixture.root, "newmarker");

        EmbeddingProviderUnavailableException failure = assertThrows(EmbeddingProviderUnavailableException.class,
                () -> fixture.service.index(fixture.project.id()));

        assertEquals(2, failure.getSuppressed().length, "les deux premières indisponibilités sont conservées");
        assertEquals(3, fixture.requests.get(), "trois appels au total : le maximum");
        assertEquals(List.of(Duration.ofSeconds(2), Duration.ofSeconds(4)), fixture.pauses);
        assertEquals(IndexStatus.FAILED, fixture.registry.get(fixture.project.id()).indexStatus());
        assertEquals(generation, fixture.indexRepository.generation(fixture.project.id()));
        assertEquals(filesBefore, fixture.indexRepository.findFiles(fixture.project.id()));
        assertTrue(fixture.lucene.search(fixture.project.id(), "newmarker", 5).isEmpty(), "aucun index lexical committé");
        assertTrue(fixture.semantic.isCompatible(fixture.project.id(), oldFingerprint),
                "l'index sémantique garde sa provenance précédente");
    }

    @Test
    void aWrongDimensionIsAContractErrorWithASingleCallAndAFailedProject() throws Exception {
        Fixture fixture = fixture(List.of(call -> 201));

        IOException failure = assertThrows(IOException.class, () -> fixture.service.index(fixture.project.id()));

        assertFalse(failure instanceof EmbeddingProviderUnavailableException, failure.toString());
        assertEquals(1, fixture.requests.get(), "le fournisseur n'a reçu qu'un appel");
        assertTrue(fixture.pauses.isEmpty());
        assertEquals(IndexStatus.FAILED, fixture.registry.get(fixture.project.id()).indexStatus());
        assertEquals(0L, fixture.indexRepository.generation(fixture.project.id()));
        assertTrue(fixture.lucene.search(fixture.project.id(), "retrymarker", 5).isEmpty());
    }

    @Test
    void anHttp400IsNotRetriedAndLeavesTheProjectFailed() throws Exception {
        Fixture fixture = fixture(List.of(call -> 400));

        IOException failure = assertThrows(IOException.class, () -> fixture.service.index(fixture.project.id()));

        assertFalse(failure instanceof EmbeddingProviderUnavailableException, failure.toString());
        assertEquals(1, fixture.requests.get());
        assertTrue(fixture.pauses.isEmpty());
        assertEquals(IndexStatus.FAILED, fixture.registry.get(fixture.project.id()).indexStatus());
        assertEquals(0L, fixture.indexRepository.generation(fixture.project.id()));
    }

    @Test
    void aTimeoutIsNotRetriedAndLeavesTheProjectFailedAfterASingleCall() throws Exception {
        Fixture fixture = fixture(List.of(call -> TIMEOUT_STATUS), Duration.ofMillis(300));

        EmbeddingProviderTimeoutException failure = assertThrows(EmbeddingProviderTimeoutException.class,
                () -> fixture.service.index(fixture.project.id()));

        assertEquals(1, fixture.requests.get(), "un appel : une reprise après délai le multiplierait");
        assertTrue(fixture.pauses.isEmpty());
        assertEquals(0, failure.getSuppressed().length);
        assertEquals(IndexStatus.FAILED, fixture.registry.get(fixture.project.id()).indexStatus());
        assertEquals(0L, fixture.indexRepository.generation(fixture.project.id()));
    }

    // --- Banc ------------------------------------------------------------------------------------------

    /**
     * Les statuts HTTP successifs du serveur ; le dernier se répète. Le code 200 rend les vecteurs attendus, le
     * code 201 des vecteurs de mauvaise dimension (code factice : le serveur répond 200 avec ces vecteurs).
     */
    private Fixture fixture(List<IntFunction<Integer>> statuses) throws Exception {
        return fixture(statuses, Duration.ofSeconds(5));
    }

    private Fixture fixture(List<IntFunction<Integer>> statuses, Duration providerTimeout) throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        SqliteProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectRegistry registry = new ProjectRegistry(projectRepository);
        Path root = writeDocuments(Files.createDirectories(temporaryDirectory.resolve("project")), "retrymarker");
        ProjectDescriptor project = registry.register(root, "retry");

        AtomicInteger requests = new AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<IntFunction<Integer>> script =
                new java.util.concurrent.atomic.AtomicReference<>();
        List<IntFunction<Integer>> sequence = new ArrayList<>(statuses);
        script.set(call -> sequence.get(Math.min(call - 1, sequence.size() - 1)).apply(call));
        URI baseUri = serve(requests, script);

        OllamaEmbeddingProvider provider = new OllamaEmbeddingProvider(
                baseUri, "fixture-embedding:latest", DIMENSIONS, providerTimeout);
        List<Duration> pauses = Collections.synchronizedList(new ArrayList<>());
        SemanticIndexingService semantic = new SemanticIndexingService(
                provider, new LuceneSemanticSearchIndex(paths, DIMENSIONS),
                SemanticIndexingService.DEFAULT_MAX_EMBEDDING_CHARS, SemanticIndexingService.DEFAULT_BATCH_SIZE,
                SemanticSearchConfiguration.DEFAULT_MAX_SEGMENTS_PER_FILE,
                EmbeddingRetryPolicy.DEFAULT, pauses::add);
        LuceneSearchIndex lucene = new LuceneSearchIndex(paths);
        ProjectIndexingService service = ProjectIndexingServices.withSemantic(
                projectRepository, indexRepository, ProjectScanners.withDefaults(),
                List.of(new MarkdownAnalyzer()), lucene, List.of(), List.of(), semantic);
        return new Fixture(root, registry, project, indexRepository, lucene, semantic, service, requests, script, pauses);
    }

    private URI serve(AtomicInteger requests, java.util.concurrent.atomic.AtomicReference<IntFunction<Integer>> script)
            throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api/embed", exchange -> respond(exchange, requests, script.get()));
        server.start();
        InetSocketAddress address = server.getAddress();
        String host = address.getAddress() instanceof java.net.Inet6Address
                ? "[" + address.getAddress().getHostAddress() + "]"
                : address.getAddress().getHostAddress();
        return URI.create("http://" + host + ":" + address.getPort());
    }

    private void respond(HttpExchange exchange, AtomicInteger requests, IntFunction<Integer> script)
            throws IOException {
        try (exchange) {
            JsonNode request = MAPPER.readTree(exchange.getRequestBody());
            int inputs = request.path("input").size();
            int status = script.apply(requests.incrementAndGet());
            if (status == TIMEOUT_STATUS) {
                // Silence plus long que le délai du fournisseur : l'appel échoue sur le délai.
                awaitRelease();
                status = 503;
            }
            String body;
            int httpStatus = status;
            if (status == 200 || status == 201) {
                httpStatus = 200;
                int dimensions = status == 200 ? DIMENSIONS : DIMENSIONS - 1;
                StringBuilder vectors = new StringBuilder();
                for (int input = 0; input < inputs; input++) {
                    vectors.append(input == 0 ? "" : ",").append('[');
                    for (int index = 0; index < dimensions; index++) {
                        vectors.append(index == 0 ? "" : ",").append(index == 0 ? "1.0" : "0.0");
                    }
                    vectors.append(']');
                }
                body = "{\"embeddings\":[" + vectors + "]}";
            } else {
                body = "{\"error\":\"échec injecté\"}";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(httpStatus, bytes.length);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        }
    }

    private void awaitRelease() {
        try {
            // Borne de sécurité : le délai du fournisseur (300 ms) expire bien avant ; @AfterEach libère le verrou.
            releaseSilentResponses.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static String fingerprint(Fixture fixture) throws IOException {
        return CanonicalIndexFingerprint.fromScannedFiles(
                ProjectScanners.withDefaults().scanWithDiagnostics(fixture.root).files());
    }

    private static Path writeDocuments(Path root, String marker) throws IOException {
        for (int index = 0; index < 3; index++) {
            Files.writeString(root.resolve(String.format(Locale.ROOT, "doc-%02d.md", index)),
                    "# " + marker + " " + index + "\n");
        }
        return root;
    }

    private record Fixture(
            Path root,
            ProjectRegistry registry,
            ProjectDescriptor project,
            IndexRepository indexRepository,
            LuceneSearchIndex lucene,
            SemanticIndexingService semantic,
            ProjectIndexingService service,
            AtomicInteger requests,
            java.util.concurrent.atomic.AtomicReference<IntFunction<Integer>> script,
            List<Duration> pauses) { }

    private static final class MarkdownAnalyzer implements LanguageAnalyzer {
        @Override
        public boolean supports(Path file) {
            return file.getFileName().toString().endsWith(".md");
        }

        @Override
        public AnalysisResult analyze(Path projectRoot, Path file) {
            return new AnalysisResult(file, "MARKDOWN", List.of(), List.of());
        }
    }
}
