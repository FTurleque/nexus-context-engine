package com.nexus.search.semantic;

import com.nexus.index.CanonicalIndexFingerprint;
import com.nexus.index.FileCategory;
import com.nexus.config.NexusPaths;
import com.nexus.index.IndexRepository;
import com.nexus.index.SearchDocument;
import com.nexus.index.SemanticIndexing;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import com.nexus.search.FederatedSearchService;
import com.nexus.search.FederatedSearchServices;
import com.nexus.search.SearchQueryContext;
import com.nexus.search.SearchService;
import com.nexus.search.candidate.CandidateType;
import com.nexus.search.candidate.LineRange;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.search.candidate.SearchSignals;
import com.nexus.search.semantic.lucene.LuceneSemanticSearchIndex;
import com.nexus.testsupport.RecordedExplanations;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SemanticSearchStrategyTest {

    private static final UUID FIXED_PROJECT_ID =
            UUID.fromString("11111111-2222-3333-4444-555555555555");

    @TempDir
    Path temporaryDirectory;

    @Test
    void mapsSemanticHitsToStandardSearchCandidates() throws Exception {
        EmbeddingProvider provider = provider(3, new float[]{1.0f, 0.0f, 0.0f});
        SemanticSearchIndex index = index(3, List.of(
                new SemanticSearchHit(
                        "docs/architecture.md",
                        FileCategory.DOCUMENTATION,
                        "Découplage du domaine et des adaptateurs",
                        0.92d,
                        12,
                        40),
                new SemanticSearchHit(
                        ".github/copilot-instructions.md",
                        FileCategory.INSTRUCTION,
                        "instructions",
                        0.99d,
                        1,
                        1)));

        SemanticSearchStrategy strategy = SemanticSearchStrategies.withoutFiles(provider, index);
        List<SearchCandidate> candidates = strategy.search(project(), "séparer le domaine de l'infrastructure", 5);

        assertEquals(1, candidates.size());
        SearchCandidate candidate = candidates.getFirst();
        assertEquals("file:docs/architecture.md", candidate.id());
        assertEquals(CandidateType.DOCUMENTATION, candidate.type());
        assertEquals(temporaryDirectory.resolve("docs/architecture.md"), candidate.path());
        assertEquals(0.92d, candidate.signals().get(SearchSignals.SEMANTIC), 0.000001d);
        assertEquals(new LineRange(12, 40), candidate.semanticRange());
    }

    @Test
    void marksTheCandidateOfATestFile() throws Exception {
        SemanticSearchIndex index = index(3, List.of(
                new SemanticSearchHit("src/test/java/AppTest.java", FileCategory.TEST, "test", 0.9d, 1, 2),
                new SemanticSearchHit("src/main/java/App.java", FileCategory.SOURCE, "source", 0.8d, 1, 2)));

        List<SearchCandidate> candidates = SemanticSearchStrategies
                .withoutFiles(provider(3, new float[]{1.0f, 0.0f, 0.0f}), index)
                .search(project(), "application", 5);

        assertEquals(List.of(true, false), candidates.stream().map(SearchCandidate::testFile).toList());
    }

    @Test
    void aSubjectAtTheEndOfALongDocumentIsFoundWithTheRangeOfItsSegment() throws Exception {
        String filler = "ligne sans rapport avec le sujet recherché\n";
        String subject = "la dernière fonction renouvelle les jetons\n";

        LineRange longRange = subjectRange(filler.repeat(900) + subject);
        assertEquals(901, longRange.endLine());
        assertTrue(longRange.startLine() > 1);

        assertEquals(new LineRange(1, 4), subjectRange(filler.repeat(3) + subject));
    }

    /** Plage rendue pour le document, seul proche de la requête parmi vingt autres. */
    private LineRange subjectRange(String content) throws Exception {
        EmbeddingProvider provider = new EmbeddingProvider() {
            @Override
            public String modelId() {
                return "test-topic";
            }

            @Override
            public int dimensions() {
                return 2;
            }

            @Override
            public float[] embed(String text) {
                return text.contains("jetons") ? new float[]{1.0f, 0.0f} : new float[]{0.0f, 1.0f};
            }
        };
        UUID projectId = UUID.randomUUID();
        SemanticSearchIndex index = new LuceneSemanticSearchIndex(
                new NexusPaths(temporaryDirectory.resolve("home")), 2);
        List<SearchDocument> documents = new ArrayList<>();
        for (int number = 0; number < 20; number++) {
            documents.add(new SearchDocument("other" + number + ".txt", "text", FileCategory.SOURCE, "autre", List.of()));
        }
        documents.add(new SearchDocument("subject.txt", "text", FileCategory.SOURCE, content, List.of()));
        try (SemanticIndexing.Session session =
                SemanticIndexingServices.of(provider, index).openSession(
                        projectId, CanonicalIndexFingerprint.fromIndexedFiles(Map.of()), true)) {
            session.applyChanges(documents, Set.of());
            session.commit();
        }

        SearchCandidate first = SemanticSearchStrategies.withoutFiles(provider, index)
                .search(project(projectId), "rotation des jetons", 5).getFirst();
        assertEquals("file:subject.txt", first.id());
        return first.semanticRange();
    }

    @Test
    void redactsSensitiveValuesBeforeEmbeddingTheQuery() throws Exception {
        AtomicReference<String> embeddedText = new AtomicReference<>();
        EmbeddingProvider provider = new EmbeddingProvider() {
            @Override
            public String modelId() {
                return "remote-fixture";
            }

            @Override
            public int dimensions() {
                return 3;
            }

            @Override
            public float[] embed(String text) {
                embeddedText.set(text);
                return new float[]{1.0f, 0.0f, 0.0f};
            }
        };
        SemanticSearchStrategy strategy = SemanticSearchStrategies.withoutFiles(provider, index(3, List.of()));
        String secret = "ghp_abcdefghijklmnopqrstuvwxyz123456";

        strategy.search(project(), "debug authentication token=" + secret, 5);

        assertFalse(embeddedText.get().contains(secret));
        assertTrue(embeddedText.get().contains("[REDACTED]"));
    }

    @Test
    void degradesWhenEmbeddingProviderIsUnavailableWithDeterministicDiagnostic() throws Exception {
        EmbeddingProvider provider = new EmbeddingProvider() {
            @Override
            public String modelId() {
                return "ollama/fixture";
            }

            @Override
            public int dimensions() {
                return 3;
            }

            @Override
            public float[] embed(String text) throws IOException {
                throw new EmbeddingProviderUnavailableException("platform-specific transport failure");
            }
        };
        AtomicReference<String> diagnostic = new AtomicReference<>();
        RecordedExplanations explanations = new RecordedExplanations();
        SemanticSearchStrategy strategy = new SemanticSearchStrategy(
                provider,
                index(3, List.of()),
                SemanticSearchStrategies.emptyRepository(),
                SemanticIndexingService.defaultProfileId(),
                (message, failure) -> diagnostic.set(message));

        List<SearchCandidate> candidates = strategy.search(
                project(FIXED_PROJECT_ID), "query", 5, SearchQueryContext.create(), explanations);

        assertEquals(List.of(), candidates);
        assertEquals(
                "semantic-search degraded: code=embedding_provider_unavailable project=" + FIXED_PROJECT_ID
                        + " provider=ollama/fixture; fallback=lexical-symbolic; retry=automatic",
                diagnostic.get());
        assertEquals(List.of(SemanticSearchStrategy.PROVIDER_UNAVAILABLE_REASON), explanations.results());
    }

    @Test
    void propagatesProviderProtocolFailureInsteadOfDegradingIt() {
        EmbeddingProvider provider = new EmbeddingProvider() {
            @Override
            public String modelId() {
                return "ollama/fixture";
            }

            @Override
            public int dimensions() {
                return 3;
            }

            @Override
            public float[] embed(String text) throws IOException {
                throw new IOException("Réponse Ollama invalide : dimension incohérente");
            }
        };
        AtomicReference<String> diagnostic = new AtomicReference<>();
        SemanticSearchStrategy strategy = new SemanticSearchStrategy(
                provider,
                index(3, List.of()),
                SemanticSearchStrategies.emptyRepository(),
                SemanticIndexingService.defaultProfileId(),
                (message, failure) -> diagnostic.set(message));

        IOException failure = assertThrows(
                IOException.class,
                () -> strategy.search(project(FIXED_PROJECT_ID), "query", 5));

        assertEquals("Réponse Ollama invalide : dimension incohérente", failure.getMessage());
        assertNull(diagnostic.get());
    }

    @Test
    void degradesWhenSemanticIndexReadFailsWithExplicitRebuildDiagnostic() throws Exception {
        EmbeddingProvider provider = provider(3, new float[]{1.0f, 0.0f, 0.0f});
        SemanticSearchIndex unavailableIndex = new SemanticSearchIndex() {
            @Override
            public int dimensions() {
                return 3;
            }

            @Override
            public boolean isCompatible(UUID projectId, SemanticIndexProvenance provenance) {
                return true;
            }

            @Override
            public void delete(UUID projectId) {
                throw new UnsupportedOperationException("Suppression non attendue dans ce test");
            }

            @Override
            public SemanticIndexSession openSession(
                    UUID projectId,
                    SemanticIndexProvenance provenance,
                    boolean rebuild) {
                throw new UnsupportedOperationException("Index en lecture seule pour ce test");
            }

            @Override
            public List<SemanticSearchHit> search(UUID projectId, float[] queryVector, int limit) throws IOException {
                throw new IOException("corrupt segments fixture");
            }
        };
        AtomicReference<String> diagnostic = new AtomicReference<>();
        RecordedExplanations explanations = new RecordedExplanations();
        SemanticSearchStrategy strategy = new SemanticSearchStrategy(
                provider,
                unavailableIndex,
                SemanticSearchStrategies.emptyRepository(),
                SemanticIndexingService.defaultProfileId(),
                (message, failure) -> diagnostic.set(message));

        List<SearchCandidate> candidates = strategy.search(
                project(FIXED_PROJECT_ID), "query", 5, SearchQueryContext.create(), explanations);

        assertEquals(List.of(), candidates);
        assertEquals(
                "semantic-search degraded: code=semantic_index_unavailable project=" + FIXED_PROJECT_ID
                        + "; fallback=lexical-symbolic; recovery=\"nexus index "
                        + FIXED_PROJECT_ID + " --rebuild\"",
                diagnostic.get());
        assertEquals(List.of(SemanticSearchStrategy.INDEX_UNREADABLE_REASON), explanations.results());
    }

    @Test
    void anIncompatibleIndexIsExplainedAndReportedOncePerGenerationWithoutPathNorQuery() throws Exception {
        Map<UUID, Long> generations = new HashMap<>(Map.of(FIXED_PROJECT_ID, 4L));
        List<String> reports = new ArrayList<>();
        SemanticSearchStrategy strategy = overIncompatibleIndex(generations, reports);
        RecordedExplanations explanations = new RecordedExplanations();

        for (int search = 0; search < 2; search++) {
            assertEquals(List.of(), strategy.search(project(FIXED_PROJECT_ID), "requête confidentielle", 5,
                    SearchQueryContext.create(), explanations));
        }

        assertEquals(List.of(SemanticSearchStrategy.INDEX_INCOMPATIBLE_REASON,
                SemanticSearchStrategy.INDEX_INCOMPATIBLE_REASON), explanations.results(), "chaque recherche l'explique");
        String warning = "semantic-search degraded: code=semantic_index_incompatible project=" + FIXED_PROJECT_ID
                + "; fallback=lexical-symbolic; recovery=\"nexus index " + FIXED_PROJECT_ID + "\"";
        assertEquals(List.of(warning), reports);

        generations.put(FIXED_PROJECT_ID, 5L);
        strategy.search(project(FIXED_PROJECT_ID), "requête confidentielle", 5);
        strategy.search(project(FIXED_PROJECT_ID), "requête confidentielle", 5);

        assertEquals(List.of(warning, warning), reports, "un avertissement par génération");
    }

    @Test
    void aFederatedSearchReportsEachProjectWithAnIncompatibleIndex() throws Exception {
        ProjectDescriptor first = project(FIXED_PROJECT_ID);
        ProjectDescriptor second = project(UUID.randomUUID());
        List<String> reports = new ArrayList<>();
        SemanticSearchStrategy strategy = overIncompatibleIndex(Map.of(first.id(), 1L, second.id(), 1L), reports);
        FederatedSearchService federated = FederatedSearchServices.of(
                new SearchService(List.of(strategy), List.of(), (request, candidates) -> List.of()));

        federated.search(List.of(first, second), "query", 5, false);
        federated.search(List.of(first, second), "query", 5, false);

        assertEquals(2, reports.size(), reports.toString());
        for (ProjectDescriptor project : List.of(first, second)) {
            assertEquals(1, reports.stream().filter(report -> report.contains("project=" + project.id())).count());
        }
    }

    @Test
    void anUnreadableCommitIsExplainedAsAnUnreadableIndex() throws Exception {
        List<String> reports = new ArrayList<>();
        SemanticSearchStrategy strategy = strategy(Map.of(FIXED_PROJECT_ID, 1L), reports, () -> {
            throw new IOException("corrupt commit fixture");
        });
        RecordedExplanations explanations = new RecordedExplanations();

        assertEquals(List.of(), strategy.search(
                project(FIXED_PROJECT_ID), "query", 5, SearchQueryContext.create(), explanations));

        assertEquals(List.of(SemanticSearchStrategy.INDEX_UNREADABLE_REASON), explanations.results());
        assertEquals(1, reports.size());
        assertTrue(reports.getFirst().contains("code=semantic_index_unavailable"), reports.getFirst());
    }

    @Test
    void anAvailableSignalGivesNeitherReasonNorReport() throws Exception {
        List<String> reports = new ArrayList<>();
        SemanticSearchStrategy strategy = strategy(Map.of(FIXED_PROJECT_ID, 1L), reports, () -> true);
        RecordedExplanations explanations = new RecordedExplanations();

        List<SearchCandidate> candidates = strategy.search(
                project(FIXED_PROJECT_ID), "query", 5, SearchQueryContext.create(), explanations);

        assertEquals(1, candidates.size());
        assertEquals(List.of(), explanations.results());
        assertEquals(Map.of(), explanations.candidates());
        assertEquals(List.of(), reports);
    }

    private static SemanticSearchStrategy overIncompatibleIndex(Map<UUID, Long> generations, List<String> reports) {
        return strategy(generations, reports, () -> false);
    }

    /** Stratégie dont le projet a un fichier dans l'index et dont {@code compatibility} décide de son usage. */
    private static SemanticSearchStrategy strategy(
            Map<UUID, Long> generations, List<String> reports, Compatibility compatibility) {
        IndexRepository repository = (IndexRepository) Proxy.newProxyInstance(
                SemanticSearchStrategyTest.class.getClassLoader(),
                new Class<?>[] {IndexRepository.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "generation" -> generations.get((UUID) arguments[0]);
                    case "findFiles" -> Map.of();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        List<SemanticSearchHit> hits = List.of(
                new SemanticSearchHit("docs/a.md", FileCategory.DOCUMENTATION, "extrait", 0.9d, 1, 1));
        return new SemanticSearchStrategy(
                provider(3, new float[]{1.0f, 0.0f, 0.0f}),
                index(3, hits, compatibility),
                repository,
                SemanticIndexingService.defaultProfileId(),
                (message, failure) -> reports.add(message));
    }

    @FunctionalInterface
    private interface Compatibility {
        boolean check() throws IOException;
    }

    @Test
    void rejectsDimensionMismatchAtCompositionTime() {
        EmbeddingProvider provider = provider(3, new float[]{1.0f, 0.0f, 0.0f});
        SemanticSearchIndex index = index(4, List.of());

        assertThrows(IllegalArgumentException.class, () -> SemanticSearchStrategies.withoutFiles(provider, index));
    }

    @Test
    void refusesAMissingCanonicalIndexAtCompositionTime() {
        EmbeddingProvider provider = provider(3, new float[]{1.0f, 0.0f, 0.0f});
        SemanticSearchIndex index = index(3, List.of());
        String profileId = SemanticIndexingService.defaultProfileId();

        NullPointerException refusal = assertThrows(NullPointerException.class,
                () -> new SemanticSearchStrategy(provider, index, null, profileId));

        assertEquals("indexRepository", refusal.getMessage());
    }

    @Test
    void rejectsUnexpectedVectorDimensionReturnedByProvider() {
        EmbeddingProvider provider = provider(3, new float[]{1.0f, 0.0f});
        SemanticSearchIndex index = index(3, List.of());
        SemanticSearchStrategy strategy = SemanticSearchStrategies.withoutFiles(provider, index);

        assertThrows(IOException.class, () -> strategy.search(project(), "query", 5));
    }

    private ProjectDescriptor project() {
        return project(UUID.randomUUID());
    }

    private ProjectDescriptor project(UUID projectId) {
        return new ProjectDescriptor(
                projectId,
                "semantic-test",
                temporaryDirectory,
                ProjectSourceType.LOCAL,
                Set.of("java"),
                Set.of(),
                Instant.now(),
                IndexStatus.READY);
    }

    private static EmbeddingProvider provider(int dimensions, float[] vector) {
        return new EmbeddingProvider() {
            @Override
            public String modelId() {
                return "test-model";
            }

            @Override
            public int dimensions() {
                return dimensions;
            }

            @Override
            public float[] embed(String text) {
                return vector.clone();
            }
        };
    }

    private static SemanticSearchIndex index(int dimensions, List<SemanticSearchHit> hits) {
        return index(dimensions, hits, () -> true);
    }

    private static SemanticSearchIndex index(
            int dimensions, List<SemanticSearchHit> hits, Compatibility compatibility) {
        return new SemanticSearchIndex() {
            @Override
            public boolean isCompatible(UUID projectId, SemanticIndexProvenance provenance) throws IOException {
                return compatibility.check();
            }

            @Override
            public int dimensions() {
                return dimensions;
            }

            @Override
            public void delete(UUID projectId) {
                throw new UnsupportedOperationException("Suppression non attendue dans ce test");
            }

            @Override
            public SemanticIndexSession openSession(
                    UUID projectId,
                    SemanticIndexProvenance provenance,
                    boolean rebuild) {
                throw new UnsupportedOperationException("Index en lecture seule pour ce test");
            }

            @Override
            public List<SemanticSearchHit> search(UUID projectId, float[] queryVector, int limit) {
                return hits;
            }
        };
    }
}
