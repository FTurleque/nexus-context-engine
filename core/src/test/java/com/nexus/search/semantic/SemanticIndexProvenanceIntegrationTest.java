package com.nexus.search.semantic;

import com.nexus.config.NexusPaths;
import com.nexus.index.CanonicalIndexFingerprint;
import com.nexus.index.IndexRepository;
import com.nexus.index.SemanticIndexing;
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
import com.nexus.search.lucene.LuceneSearchIndex;
import com.nexus.search.semantic.lucene.LuceneSemanticSearchIndex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SemanticIndexProvenanceIntegrationTest {

    @TempDir
    Path temporaryDirectory;


    @Test
    void contentV3CannotReactivateAfterLexicalOnlyUpgrade() throws Exception {
        Path root = Files.createDirectory(temporaryDirectory.resolve("scalar-project"));
        Files.writeString(root.resolve("App.java"), "class App {}\n");
        var paths = new NexusPaths(temporaryDirectory.resolve("scalar-home"));
        var database = new SqliteDatabase(paths);
        var projects = new SqliteProjectRepository(database);
        var files = new SqliteIndexRepository(database);
        var project = new ProjectRegistry(projects).register(root, "scalar");
        service(paths, projects, files, SemanticIndexing.disabled()).index(project.id());
        var model = new TestEmbeddingProvider("unchanged-model", 3);
        var semantic = new LuceneSemanticSearchIndex(paths, 3);
        String fingerprint = fingerprint(files, project);
        var legacy = SemanticIndexProvenance.current(fingerprint, model,
                "content-v3;maxEmbeddingChars=12000;excerptChars=320");
        SemanticIndexWrites.rebuild(semantic, project.id(), legacy, List.of());
        service(paths, projects, files, SemanticIndexing.disabled()).rebuild(project.id());
        assertEquals(fingerprint, fingerprint(files, project));
        assertFalse(semantic.isCompatible(project.id(), SemanticIndexProvenance.current(fingerprint, model)));
        assertTrue(SemanticSearchStrategies.of(model, semantic, files).search(project, "App", 5).isEmpty());
        assertEquals(0, model.embeddings);
        service(paths, projects, files, SemanticIndexingServices.of(model, semantic)).index(project.id());
        assertTrue(model.embeddings > 0);
        assertTrue(semantic.isCompatible(project.id(), SemanticIndexProvenance.current(fingerprint, model)));
    }

    @Test
    void legacyPathFingerprintCannotReactivateSemanticIndexAfterLexicalOnlyRebuild() throws Exception {
        Path root = Files.createDirectory(temporaryDirectory.resolve("legacy-path-project"));
        Files.writeString(root.resolve("App.java"), "class App {}\n");
        var paths = new NexusPaths(temporaryDirectory.resolve("legacy-path-home"));
        var database = new SqliteDatabase(paths);
        var projects = new SqliteProjectRepository(database);
        var files = new SqliteIndexRepository(database);
        var project = new ProjectRegistry(projects).register(root, "legacy");
        service(paths, projects, files, SemanticIndexing.disabled()).index(project.id());
        // Reproduire exactement l'ancien hash sur un corpus ordinaire : aucun
        // backslash n'est nécessaire pour rendre le changement de format effectif.
        var digest = java.security.MessageDigest.getInstance("SHA-256");
        for (var file : files.findFiles(project.id()).values().stream()
                .sorted(java.util.Comparator.comparing(com.nexus.index.IndexedFile::relativePath)).toList()) {
            for (String value : List.of(file.relativePath(), file.contentHash(), file.language(), file.category().name())) {
                digest.update(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                digest.update((byte) 0);
            }
            digest.update((byte) '\n');
        }
        String legacy = java.util.HexFormat.of().formatHex(digest.digest());
        var model = new TestEmbeddingProvider("same-model", 3);
        var semantic = new LuceneSemanticSearchIndex(paths, 3);
        SemanticIndexWrites.rebuild(semantic, project.id(), SemanticIndexProvenance.current(legacy, model), List.of());
        String current = fingerprint(files, project);
        assertNotEquals(legacy, current);
        assertFalse(semantic.isCompatible(project.id(), SemanticIndexProvenance.current(current, model)));
        assertTrue(SemanticSearchStrategies.of(model, semantic, files).search(project, "App", 5).isEmpty());
        assertEquals(0, model.embeddings);
        service(paths, projects, files, SemanticIndexingServices.of(model, semantic)).index(project.id());
        assertTrue(model.embeddings > 0);
        assertTrue(semantic.isCompatible(project.id(), SemanticIndexProvenance.current(current, model)));
    }

    @Test
    void rebuildsWheneverPersistedSemanticProvenanceIsIncompatible() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("project"));
        Path source = projectRoot.resolve("src/main/java/demo/App.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "package demo; class App { void run() {} }\n");

        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectDescriptor project = new ProjectRegistry(projectRepository).register(projectRoot, "demo");

        TestEmbeddingProvider modelA = new TestEmbeddingProvider("model-a", 3);
        LuceneSemanticSearchIndex semanticIndex = new LuceneSemanticSearchIndex(paths, modelA.dimensions());
        ProjectIndexingService semanticServiceA = service(
                paths,
                projectRepository,
                indexRepository,
                SemanticIndexingServices.of(modelA, semanticIndex));
        semanticServiceA.index(project.id());

        String initialFingerprint = fingerprint(indexRepository, project);
        assertTrue(semanticIndex.isCompatible(
                project.id(),
                SemanticIndexProvenance.current(initialFingerprint, modelA)));

        // Simule un runtime avec NEXUS_SEMANTIC_ENABLED=false pendant que le
        // projet évolue : SQLite/Lucene lexical sont mis à jour, pas les vecteurs.
        Files.writeString(source, "package demo; class App { void run() {} void stop() {} }\n");
        service(paths, projectRepository, indexRepository, SemanticIndexing.disabled()).index(project.id());

        String changedFingerprint = fingerprint(indexRepository, project);
        assertFalse(semanticIndex.isCompatible(
                project.id(),
                SemanticIndexProvenance.current(changedFingerprint, modelA)));

        int embeddingsBeforeRecovery = modelA.embeddings;
        ProjectIndexingService recoveredSemanticService = service(
                paths,
                projectRepository,
                indexRepository,
                SemanticIndexingServices.of(modelA, semanticIndex));
        recoveredSemanticService.index(project.id());

        assertTrue(modelA.embeddings > embeddingsBeforeRecovery);
        assertTrue(semanticIndex.isCompatible(
                project.id(),
                SemanticIndexProvenance.current(changedFingerprint, modelA)));

        // Même provider et même dimension, mais autre modèle : les espaces
        // vectoriels ne sont pas supposés compatibles et doivent être reconstruits.
        TestEmbeddingProvider modelB = new TestEmbeddingProvider("model-b", 3);
        assertFalse(semanticIndex.isCompatible(
                project.id(),
                SemanticIndexProvenance.current(changedFingerprint, modelB)));

        ProjectDescriptor readyProject = projectRepository.findById(project.id()).orElseThrow();
        SemanticSearchStrategy staleStrategy = SemanticSearchStrategies.of(
                modelB,
                semanticIndex,
                indexRepository);
        assertTrue(staleStrategy.search(readyProject, "run application", 5).isEmpty());
        assertEquals(0, modelB.embeddings);

        service(
                paths,
                projectRepository,
                indexRepository,
                SemanticIndexingServices.of(modelB, semanticIndex)).index(project.id());

        assertTrue(modelB.embeddings > 0);
        assertTrue(semanticIndex.isCompatible(
                project.id(),
                SemanticIndexProvenance.current(changedFingerprint, modelB)));
        assertFalse(semanticIndex.isCompatible(
                project.id(),
                SemanticIndexProvenance.current(changedFingerprint, modelA)));

        // Même provider/modèle/dimension mais autre profil de préparation du
        // texte : le manifeste doit également forcer un rebuild complet.
        SemanticIndexingService compactProfile = SemanticIndexingServices.of(
                modelB,
                semanticIndex,
                4_000);
        assertFalse(semanticIndex.isCompatible(
                project.id(),
                SemanticIndexProvenance.current(
                        changedFingerprint,
                        modelB,
                        compactProfile.profileId())));
        int embeddingsBeforeProfileChange = modelB.embeddings;
        service(paths, projectRepository, indexRepository, compactProfile).index(project.id());
        assertTrue(modelB.embeddings > embeddingsBeforeProfileChange);
        assertTrue(semanticIndex.isCompatible(
                project.id(),
                SemanticIndexProvenance.current(
                        changedFingerprint,
                        modelB,
                        compactProfile.profileId())));

        // Une nouvelle dimension utilise un nouvel index writer sur le même
        // chemin et doit remplacer proprement l'ancien espace vectoriel.
        TestEmbeddingProvider modelC = new TestEmbeddingProvider("model-c", 4);
        LuceneSemanticSearchIndex resizedIndex = new LuceneSemanticSearchIndex(paths, modelC.dimensions());
        assertFalse(resizedIndex.isCompatible(
                project.id(),
                SemanticIndexProvenance.current(changedFingerprint, modelC)));
        service(
                paths,
                projectRepository,
                indexRepository,
                SemanticIndexingServices.of(modelC, resizedIndex)).index(project.id());
        assertTrue(modelC.embeddings > 0);
        assertTrue(resizedIndex.isCompatible(
                project.id(),
                SemanticIndexProvenance.current(changedFingerprint, modelC)));
    }

    @Test
    void everyIncompatibilityRevectorizesEveryEligibleFileEvenUnchanged() throws Exception {
        int eligible = 4;
        Path root = Files.createDirectory(temporaryDirectory.resolve("counted-project"));
        for (int index = 0; index < eligible; index++) {
            Files.writeString(root.resolve("doc-" + index + ".md"), "document " + index + "\n");
        }
        Files.writeString(root.resolve("AGENTS.md"), "# Consignes\n");
        var paths = new NexusPaths(temporaryDirectory.resolve("counted-home"));
        var database = new SqliteDatabase(paths);
        var projects = new SqliteProjectRepository(database);
        var files = new SqliteIndexRepository(database);
        var project = new ProjectRegistry(projects).register(root, "counted");
        var modelA = new TestEmbeddingProvider("model-a", 3);
        var semantic = new LuceneSemanticSearchIndex(paths, 3);
        service(paths, projects, files, SemanticIndexingServices.of(modelA, semantic)).index(project.id());
        assertEquals(eligible, modelA.embeddings);

        // Un seul fichier change pendant que la recherche sémantique est désactivée.
        Files.writeString(root.resolve("doc-0.md"), "document modifié\n");
        service(paths, projects, files, SemanticIndexing.disabled()).index(project.id());
        service(paths, projects, files, SemanticIndexingServices.of(modelA, semantic)).index(project.id());
        assertEquals(2 * eligible, modelA.embeddings, "recherche sémantique réactivée");

        var modelB = new TestEmbeddingProvider("model-b", 3);
        service(paths, projects, files, SemanticIndexingServices.of(modelB, semantic)).index(project.id());
        assertEquals(eligible, modelB.embeddings, "autre modèle");

        int segments = SemanticSearchConfiguration.DEFAULT_MAX_SEGMENTS_PER_FILE - 1;
        service(paths, projects, files, limited(modelB, semantic, segments)).index(project.id());
        assertEquals(2 * eligible, modelB.embeddings, "autre borne de segments");

        var wider = new TestEmbeddingProvider("model-b", 4);
        service(paths, projects, files, limited(wider, new LuceneSemanticSearchIndex(paths, 4), segments))
                .index(project.id());
        assertEquals(eligible, wider.embeddings, "autre dimension");
    }

    private static SemanticIndexingService limited(
            TestEmbeddingProvider provider, LuceneSemanticSearchIndex index, int maxSegmentsPerFile) {
        return new SemanticIndexingService(provider, index, SemanticIndexingService.DEFAULT_MAX_EMBEDDING_CHARS,
                SemanticIndexingService.DEFAULT_BATCH_SIZE, maxSegmentsPerFile);
    }

    private static ProjectIndexingService service(
            NexusPaths paths,
            ProjectRepository projectRepository,
            IndexRepository indexRepository,
            SemanticIndexing semanticIndexingService) {
        return ProjectIndexingServices.withSemantic(
                projectRepository,
                indexRepository,
                ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer()),
                new LuceneSearchIndex(paths),
                List.of(),
                List.of(),
                semanticIndexingService);
    }

    private static String fingerprint(IndexRepository repository, ProjectDescriptor project) {
        return CanonicalIndexFingerprint.fromIndexedFiles(repository.findFiles(project.id()));
    }

    private static final class TestEmbeddingProvider implements EmbeddingProvider {
        private final String modelId;
        private final int dimensions;
        private int embeddings;

        private TestEmbeddingProvider(String modelId, int dimensions) {
            this.modelId = modelId;
            this.dimensions = dimensions;
        }

        @Override
        public String providerId() {
            return "test-provider";
        }

        @Override
        public String modelId() {
            return modelId;
        }

        @Override
        public int dimensions() {
            return dimensions;
        }

        @Override
        public float[] embed(String text) {
            embeddings++;
            float[] vector = new float[dimensions];
            Arrays.fill(vector, 0.1f);
            vector[0] = 1.0f;
            return vector;
        }
    }
}
