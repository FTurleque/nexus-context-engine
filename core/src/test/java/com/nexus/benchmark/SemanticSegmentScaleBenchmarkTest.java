package com.nexus.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.nexus.config.NexusPaths;
import com.nexus.index.IndexRepository;
import com.nexus.index.IndexingDiagnostic;
import com.nexus.index.IndexingReport;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.index.service.ProjectIndexingService;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRegistry;
import com.nexus.project.ProjectRepository;
import com.nexus.search.lucene.LuceneSearchIndex;
import com.nexus.search.semantic.EmbeddingProvider;
import com.nexus.search.semantic.SemanticIndexingService;
import com.nexus.search.semantic.SemanticIndexingServices;
import com.nexus.search.semantic.SemanticSearchConfiguration;
import com.nexus.search.semantic.lucene.LuceneSemanticSearchIndex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Segments envoyés au fournisseur d'embeddings pour des fichiers longs, à la première indexation puis après la
 * modification d'un seul fichier.
 *
 * <p>Chaque fichier donne un nombre de segments calculé d'avance ; deux fichiers encadrent la borne de segments.
 * Des fichiers courts passent par lots : leur découpage en appels séparés dépasserait le plafond d'appels. Le banc
 * mesure et écrit les comptes, {@code scripts/verify-scale-budgets.py} les juge.</p>
 */
@EnabledIfSystemProperty(named = "nexus.scale.benchmark.enabled", matches = "true")
class SemanticSegmentScaleBenchmarkTest {

    private static final int LONG_FILES = 20;
    private static final int SHORT_FILES = 128;
    private static final int MAX_SEGMENTS = SemanticSearchConfiguration.DEFAULT_MAX_SEGMENTS_PER_FILE;
    private static final String LINE = "ligne de corpus synthetique ".repeat(4).substring(0, 99) + "\n";
    /** Lignes entières d'une fenêtre dont l'en-tête (chemin et langage) prend une à cent positions. */
    private static final int LINES_PER_SEGMENT =
            SemanticIndexingService.DEFAULT_MAX_EMBEDDING_CHARS / LINE.length() - 1;
    private static final String LIMIT_FILE = "borne.txt";
    private static final String BEYOND_FILE = "au-dela.txt";

    @TempDir
    Path temporaryDirectory;

    @Test
    void countsTheSegmentsSentForLongFiles() throws Exception {
        String profile = System.getProperty("nexus.scale.benchmark.profile", "ci").trim().toLowerCase(Locale.ROOT);
        if (!Set.of("ci", "full").contains(profile)) {
            throw new IllegalArgumentException("nexus.scale.benchmark.profile must be ci or full");
        }
        Path root = Files.createDirectory(temporaryDirectory.resolve("segments"));
        int expected = SHORT_FILES + 2 * MAX_SEGMENTS;
        for (int segments = 1; segments <= LONG_FILES; segments++) {
            write(root.resolve(longFile(segments)), segments);
            expected += segments;
        }
        write(root.resolve(LIMIT_FILE), MAX_SEGMENTS);
        write(root.resolve(BEYOND_FILE), MAX_SEGMENTS + 1);
        for (int index = 0; index < SHORT_FILES; index++) {
            Files.writeString(root.resolve("court-%03d.txt".formatted(index)), LINE);
        }

        CountingProvider provider = new CountingProvider();
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("segments-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projects = new SqliteProjectRepository(database);
        IndexRepository files = new SqliteIndexRepository(database);
        ProjectDescriptor project = new ProjectRegistry(projects).register(root, "segments");
        ProjectIndexingService service =
                ProjectIndexingServices.withSemantic(projects, files, ProjectScanners.withDefaults(),
                List.of(), new LuceneSearchIndex(paths), List.of(), List.of(), SemanticIndexingServices.of(
                        provider, new LuceneSemanticSearchIndex(paths, CountingProvider.DIMENSIONS)));

        IndexingReport indexing = service.index(project.id());
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("generatedAt", Instant.now().toString());
        report.put("profile", profile);
        report.put("files", indexing.scannedFiles());
        report.put("maxSegmentsPerFile", MAX_SEGMENTS);
        report.put("expectedSegments", expected);
        report.put("sentSegments", provider.segments());
        report.put("providerCalls", provider.calls);
        report.put("limitFileSegments", provider.segmentsOf(LIMIT_FILE));
        report.put("beyondLimitFileSegments", provider.segmentsOf(BEYOND_FILE));
        report.put("truncatedFiles", indexing.diagnostics().stream()
                .filter(diagnostic -> diagnostic.code().equals("INDEX_SEMANTIC_SEGMENT_LIMIT"))
                .map(IndexingDiagnostic::repositoryPath)
                .toList());

        provider.reset();
        write(root.resolve(longFile(LONG_FILES)), LONG_FILES - 1);
        service.index(project.id());
        report.put("expectedReindexedSegments", LONG_FILES - 1);
        report.put("reindexedSegments", provider.segments());
        report.put("reindexedModifiedFileSegments", provider.segmentsOf(longFile(LONG_FILES)));

        Path output = Path.of(System.getProperty(
                        "nexus.semantic.segment.benchmark.output", "target/semantic-segment-benchmark.json"))
                .toAbsolutePath()
                .normalize();
        Files.createDirectories(output.getParent());
        new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValue(output.toFile(), report);
        System.out.printf(Locale.ROOT, "NEXUS semantic segment benchmark: %s, output=%s%n", report, output);
    }

    private static String longFile(int segments) {
        return "long-%02d.txt".formatted(segments);
    }

    private static void write(Path file, int segments) throws IOException {
        Files.writeString(file, LINE.repeat(segments * LINES_PER_SEGMENT));
    }

    /** Compte les appels et, par fichier, les segments reçus ; chaque texte commence par le chemin de son fichier. */
    private static final class CountingProvider implements EmbeddingProvider {
        private static final int DIMENSIONS = 8;
        private static final String PATH = "path: ";

        private final Map<String, Integer> segmentsByFile = new HashMap<>();
        private int calls;

        @Override
        public String modelId() {
            return "segment-counter";
        }

        @Override
        public int dimensions() {
            return DIMENSIONS;
        }

        @Override
        public float[] embed(String text) throws IOException {
            return embedAll(List.of(text)).getFirst();
        }

        @Override
        public List<float[]> embedAll(List<String> texts) {
            calls++;
            return texts.stream().map(this::count).toList();
        }

        private float[] count(String text) {
            segmentsByFile.merge(text.substring(PATH.length(), text.indexOf('\n')), 1, Integer::sum);
            float[] vector = new float[DIMENSIONS];
            vector[0] = 1.0f;
            return vector;
        }

        private int segments() {
            return segmentsByFile.values().stream().mapToInt(Integer::intValue).sum();
        }

        private int segmentsOf(String file) {
            return segmentsByFile.getOrDefault(file, 0);
        }

        private void reset() {
            segmentsByFile.clear();
            calls = 0;
        }
    }
}
