package com.nexus.search.semantic;

import com.nexus.config.NexusPaths;
import com.nexus.index.IndexRepository;
import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.index.service.ProjectIndexingService;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRegistry;
import com.nexus.project.ProjectRepository;
import com.nexus.search.SearchQueryContext;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.search.candidate.SearchExplanations;
import com.nexus.search.lucene.LuceneSearchIndex;
import com.nexus.search.semantic.lucene.LuceneSemanticSearchIndex;
import com.nexus.search.semantic.lucene.PersistentLuceneSemanticSearchIndex;
import com.nexus.testsupport.RecordedExplanations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Un modèle remplacé sous le même nom ne mêle jamais deux espaces vectoriels. */
class SemanticModelReplacementTest {

    private static final int FILES = 3;
    private static final String FIRST = "a".repeat(64);
    private static final String SECOND = "b".repeat(64);

    @TempDir
    Path temporaryDirectory;

    private Path root;
    private NexusPaths paths;
    private ProjectRepository projects;
    private IndexRepository files;
    private ProjectDescriptor project;
    private DigestProvider embeddings;
    private LuceneSemanticSearchIndex semanticIndex;
    private ProjectIndexingService service;

    @BeforeEach
    void createProject() throws Exception {
        root = Files.createDirectory(temporaryDirectory.resolve("project"));
        for (int index = 0; index < FILES; index++) {
            Files.writeString(root.resolve("doc-" + index + ".txt"), "texte " + index);
        }
        paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        projects = new SqliteProjectRepository(database);
        files = new SqliteIndexRepository(database);
        project = new ProjectRegistry(projects).register(root, "replacement");
        embeddings = new DigestProvider();
        semanticIndex = new LuceneSemanticSearchIndex(paths, 2);
        SemanticIndexingService semantic = new SemanticIndexingService(
                embeddings, semanticIndex, SemanticIndexingService.DEFAULT_MAX_EMBEDDING_CHARS, 1,
                SemanticSearchConfiguration.DEFAULT_MAX_SEGMENTS_PER_FILE,
                EmbeddingRetryPolicy.DEFAULT, delay -> { });
        service = ProjectIndexingServices.withSemantic(projects, files, ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer()), new LuceneSearchIndex(paths), List.of(), List.of(),
                semantic);
    }

    @Test
    void aReplacedModelRevectorizesEveryFileWithoutRebuildOption() throws Exception {
        assertEquals(FILES, segmentsSent());
        assertEquals(0, segmentsSent());

        embeddings.digest = SECOND;

        assertEquals(List.of(SemanticSearchStrategy.INDEX_INCOMPATIBLE_REASON), search());
        assertEquals(FILES, segmentsSent());
        assertEquals(List.of(), search());
        assertEquals(SECOND, semanticIndex.storedModelDigest(project.id()));
        try (PersistentLuceneSemanticSearchIndex persistent = new PersistentLuceneSemanticSearchIndex(paths, 2)) {
            assertEquals(SECOND, persistent.storedModelDigest(project.id()));
        }
    }

    @Test
    void anIndexWrittenWithoutDigestIsRebuiltOnce() throws Exception {
        embeddings.digest = "";
        assertEquals(FILES, segmentsSent());

        embeddings.digest = FIRST;

        assertEquals(FILES, segmentsSent());
        assertEquals(0, segmentsSent());
    }

    @Test
    void anUnreachableProviderKeepsTheIndexOfAnUnchangedProject() throws Exception {
        segmentsSent();
        embeddings.lookupFailures = Integer.MAX_VALUE;

        assertEquals(0, segmentsSent());

        embeddings.lookupFailures = 0;
        assertEquals(FIRST, semanticIndex.storedModelDigest(project.id()));
        assertEquals(0, segmentsSent());
    }

    @Test
    void aTransientLookupFailureIsRetriedBeforeTheFirstVector() throws Exception {
        segmentsSent();
        Files.writeString(root.resolve("doc-0.txt"), "texte modifié");
        embeddings.lookupFailures = 3;

        assertEquals(1, segmentsSent());
    }

    @Test
    void aModelThatCannotBeVerifiedReceivesNoFileAndFailsTheProject() throws Exception {
        segmentsSent();
        Files.writeString(root.resolve("doc-0.txt"), "texte modifié");
        embeddings.lookupFailures = Integer.MAX_VALUE;
        embeddings.received = 0;

        assertThrows(EmbeddingProviderUnavailableException.class, () -> service.index(project.id()));

        assertEquals(0, embeddings.received);
        assertEquals(IndexStatus.FAILED, status());
    }

    /** La comparaison échoue à lire l'empreinte, l'écriture la lit : le nouveau modèle ne rejoint pas l'ancien. */
    @Test
    void aReplacedModelIsRefusedWhenTheComparisonCouldNotReadIt() throws Exception {
        segmentsSent();
        Files.writeString(root.resolve("doc-0.txt"), "texte modifié");
        embeddings.digest = SECOND;
        embeddings.lookupFailures = 1;
        embeddings.received = 0;

        assertThrows(IOException.class, () -> service.index(project.id()));

        assertEquals(0, embeddings.received);
        assertEquals(IndexStatus.FAILED, status());
        assertEquals(FIRST, semanticIndex.storedModelDigest(project.id()));
        assertEquals(FILES, segmentsSent());
    }

    @Test
    void aDeletionAloneKeepsTheStoredModelWhenTheComparisonCouldNotReadIt() throws Exception {
        segmentsSent();
        Files.delete(root.resolve("doc-0.txt"));
        embeddings.digest = SECOND;
        embeddings.lookupFailures = 1;

        assertEquals(0, segmentsSent());

        assertEquals(FIRST, semanticIndex.storedModelDigest(project.id()));
        assertEquals(List.of(SemanticSearchStrategy.INDEX_INCOMPATIBLE_REASON), search());
    }

    @Test
    void anIndexWithoutDigestReceivesNoVectorFromAModelTheComparisonCouldNotRead() throws Exception {
        embeddings.digest = "";
        segmentsSent();
        Files.writeString(root.resolve("doc-0.txt"), "texte modifié");
        embeddings.digest = FIRST;
        embeddings.lookupFailures = 1;
        embeddings.received = 0;

        assertThrows(IOException.class, () -> service.index(project.id()));

        assertEquals(0, embeddings.received);
        assertEquals("", semanticIndex.storedModelDigest(project.id()));
    }

    @Test
    void anUnusableModelListDegradesTheSearchOnly() throws Exception {
        segmentsSent();
        embeddings.unusable = true;

        assertEquals(List.of(SemanticSearchStrategy.MODEL_LIST_INVALID_REASON), search());
    }

    @Test
    void anUnusableModelListKeepsAnUnchangedProjectAndBlocksAnyVector() throws Exception {
        segmentsSent();
        embeddings.unusable = true;

        assertEquals(0, segmentsSent());

        Files.writeString(root.resolve("doc-0.txt"), "texte modifié");
        embeddings.received = 0;
        assertThrows(IOException.class, () -> service.index(project.id()));
        assertEquals(0, embeddings.received);
    }

    @Test
    void theProviderIsNotAskedWithoutAUsableIndex() throws Exception {
        segmentsSent();
        semanticIndex.delete(project.id());
        embeddings.lookupFailures = Integer.MAX_VALUE;
        embeddings.lookups = 0;

        assertEquals(List.of(SemanticSearchStrategy.INDEX_INCOMPATIBLE_REASON), search());
        assertEquals(0, embeddings.lookups);
    }

    @Test
    void aModelReplacedDuringTheIndexingIsNeverPublished() throws Exception {
        embeddings.replaceAfter = 1;

        IOException failure = assertThrows(IOException.class, () -> service.index(project.id()));

        assertTrue(failure.getMessage().contains("a changé de contenu"), failure.getMessage());
        assertEquals(IndexStatus.FAILED, status());
        assertEquals("", semanticIndex.storedModelDigest(project.id()));
        assertEquals(FILES, segmentsSent());
    }

    @Test
    void anUnreachableProviderDegradesTheSearch() throws Exception {
        segmentsSent();
        embeddings.lookupFailures = Integer.MAX_VALUE;

        assertEquals(List.of(SemanticSearchStrategy.PROVIDER_UNAVAILABLE_REASON), search());
    }

    @Test
    void theModelIsAskedOncePerQueryContext() throws Exception {
        segmentsSent();
        SemanticSearchStrategy strategy = SemanticSearchStrategies.of(embeddings, semanticIndex, files);
        SearchQueryContext context = SearchQueryContext.create();
        embeddings.lookups = 0;

        strategy.search(project, "texte", 5, context, SearchExplanations.none());
        strategy.search(project, "autre", 5, context, SearchExplanations.none());

        assertEquals(1, embeddings.lookups);
    }

    private int segmentsSent() throws IOException {
        embeddings.received = 0;
        service.index(project.id());
        return embeddings.received;
    }

    private IndexStatus status() {
        return projects.findById(project.id()).orElseThrow().indexStatus();
    }

    /** Raisons d'une recherche, qui rend des résultats si et seulement si elle n'en donne aucune. */
    private List<String> search() throws IOException {
        RecordedExplanations explanations = new RecordedExplanations();
        List<SearchCandidate> found = SemanticSearchStrategies.of(embeddings, semanticIndex, files)
                .search(project, "texte", 5, SearchQueryContext.create(), explanations);
        assertEquals(explanations.results().isEmpty(), !found.isEmpty());
        return explanations.results();
    }

    /** Fournisseur dont l'empreinte change et dont la liste des modèles peut ne pas répondre. */
    private static final class DigestProvider implements EmbeddingProvider {
        private String digest = FIRST;
        private int lookupFailures;
        private int lookups;
        private int received;
        private int replaceAfter;
        private boolean unusable;

        @Override
        public String modelId() {
            return "digest-fixture";
        }

        @Override
        public int dimensions() {
            return 2;
        }

        @Override
        public Optional<String> modelDigest() throws IOException {
            lookups++;
            if (unusable) {
                throw new IOException("réponse inexploitable");
            }
            if (lookupFailures > 0) {
                lookupFailures--;
                throw new EmbeddingProviderUnavailableException("indisponible");
            }
            return digest.isEmpty() ? Optional.empty() : Optional.of(digest);
        }

        @Override
        public float[] embed(String text) {
            received++;
            if (received == replaceAfter) {
                digest = SECOND;
                replaceAfter = 0;
            }
            return new float[] {1.0f, 0.0f};
        }
    }
}
