package com.nexus.application;

import com.nexus.config.NexusPaths;
import com.nexus.context.ContextBundle;
import com.nexus.context.model.ContextItem;
import com.nexus.exposure.PublicOutputProjection;
import com.nexus.project.ProjectDescriptor;
import com.nexus.ranking.RankedCandidate;
import com.nexus.search.candidate.LineRange;
import com.nexus.search.semantic.EmbeddingProvider;
import com.nexus.search.semantic.SemanticSearchConfiguration;
import com.nexus.search.semantic.SemanticSearchHit;
import com.nexus.search.semantic.lucene.LuceneSemanticSearchIndex;
import com.nexus.token.HeuristicTokenEstimator;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Un fichier long, de l'indexation sémantique par segments au fragment de contexte servi. */
class SemanticSegmentationIntegrationTest {

    /** Sujet que le fournisseur de test rapproche de {@link #QUERY}, sans mot commun avec elle. */
    private static final String TOPIC = "rotation des jetons";
    private static final String QUERY = "renouvellement periodique";
    private static final String FILLER = "remplissage sans rapport avec le sujet\n";
    private static final float[] TOPIC_VECTOR = {1.0f, 0.0f};

    @TempDir
    Path temporaryDirectory;

    private Path root;
    private NexusPaths paths;

    @BeforeEach
    void createProject() throws IOException {
        root = Files.createDirectories(temporaryDirectory.resolve("project")).toRealPath();
        paths = new NexusPaths(temporaryDirectory.resolve("home"));
        Files.writeString(root.resolve("other.txt"), "autre document\n");
    }

    @Test
    void aSegmentLargerThanItsBudgetShareIsServedWithoutTheSubjectAtItsEnd() throws Exception {
        Files.writeString(root.resolve("long.txt"), FILLER.repeat(900) + TOPIC + "\n");
        try (NexusApplication application = application(32)) {
            ProjectDescriptor project = indexed(application);

            RankedCandidate first = application.search(project.id(), QUERY, 5, true).results().getFirst();
            LineRange range = first.candidate().semanticRange();
            assertEquals(root.resolve("long.txt"), first.candidate().path());
            assertEquals(901, range.endLine());
            assertTrue(range.startLine() > 500, "plage : " + range);

            ContextItem item = context(application, project, 2_000).items().getFirst();
            assertEquals(Path.of("long.txt"), item.path());
            assertEquals(range.startLine(), item.startLine());
            assertTrue(item.endLine() < range.endLine(), "lignes servies jusqu'à " + item.endLine());
            assertTrue(item.content().startsWith(FILLER.strip()), "le début du segment est servi");
            assertFalse(item.content().contains(TOPIC), "le sujet est après la part de budget");
            assertTrue(item.truncated(), "le segment dépasse la part du budget : il est tronqué, pas perdu");
            assertTrue(item.estimatedTokens() <= 1_000);
        }
    }

    @Test
    void aBudgetOfTwiceTheSegmentServesItWholeWithTheSubjectAtItsEnd() throws Exception {
        Files.writeString(root.resolve("long.txt"), FILLER.repeat(900) + TOPIC + "\n");
        try (NexusApplication application = application(32)) {
            ProjectDescriptor project = indexed(application);
            LineRange range = application.search(project.id(), QUERY, 5, true).results().getFirst()
                    .candidate().semanticRange();
            String segment = String.join(System.lineSeparator(), Files.readAllLines(root.resolve("long.txt"))
                    .subList(range.startLine() - 1, range.endLine()));
            int sufficient = 2 * new HeuristicTokenEstimator().estimate(segment);

            ContextItem whole = context(application, project, sufficient).items().getFirst();
            ContextItem cut = context(application, project, sufficient - 1).items().getFirst();

            assertEquals(segment, whole.content());
            assertTrue(whole.content().contains(TOPIC));
            assertFalse(whole.truncated());
            assertEquals(range.endLine(), whole.endLine());
            assertTrue(cut.truncated(), "budget " + (sufficient - 1));
        }
    }

    @Test
    void theSegmentLimitDiagnosticKeepsAPathWithBrackets() throws Exception {
        Files.createDirectories(root.resolve("app/[id]"));
        Files.writeString(root.resolve("app/[id]/long.txt"), FILLER.repeat(900));
        try (NexusApplication application = application(2)) {
            ProjectDescriptor project = application.registerProject(root, "segments");

            List<String> diagnostics = segmentDiagnostics(application, project);

            assertEquals(1, diagnostics.size(), diagnostics.toString());
            assertTrue(diagnostics.getFirst().startsWith(
                    "INDEX_SEMANTIC_SEGMENT_LIMIT: index sémantique incomplet : app/[id]/long.txt (borne de 2 "),
                    diagnostics.getFirst());
        }
    }

    @Test
    void theSegmentLimitIsReportedAndTheLexicalIndexKeepsTheWholeFile() throws Exception {
        Files.createDirectories(root.resolve("docs"));
        Files.writeString(root.resolve("docs/long.txt"), FILLER.repeat(900) + "zygomorphe\n");
        try (NexusApplication application = application(2)) {
            ProjectDescriptor project = application.registerProject(root, "segments");

            List<String> diagnostics = segmentDiagnostics(application, project);

            int covered = hits(project.id(), 10).stream()
                    .filter(hit -> hit.relativePath().equals("docs/long.txt")).findFirst().orElseThrow()
                    .endLine();
            assertEquals(1, diagnostics.size(), diagnostics.toString());
            assertTrue(diagnostics.getFirst().matches("INDEX_SEMANTIC_SEGMENT_LIMIT: index sémantique incomplet : "
                    + "docs/long\\.txt \\(borne de 2 segment\\(s\\) par fichier, \\d+ ligne\\(s\\) non couverte\\(s\\)\\)"),
                    diagnostics.getFirst());
            assertTrue(covered < 901);
            assertEquals(root.resolve("docs/long.txt"),
                    application.search(project.id(), "zygomorphe", 5, false).results().getFirst().candidate().path());
        }
    }

    @Test
    void anIncrementalIndexingGivesTheSameResultsAsARebuild() throws Exception {
        Path changing = root.resolve("long.txt");
        Files.writeString(changing, FILLER.repeat(900) + TOPIC + "\n");
        try (NexusApplication application = application(32)) {
            ProjectDescriptor project = indexed(application);
            assertEquals(1 + 3, segmentCount(project.id()));

            Files.writeString(changing, TOPIC + "\n");
            application.index(project.id(), false, false);
            assertEquals(1 + 1, segmentCount(project.id()), "aucun segment orphelin");
            assertEquals(1, hits(project.id(), 1).getFirst().endLine());

            Files.writeString(changing, FILLER.repeat(600) + TOPIC + "\n");
            application.index(project.id(), false, false);
            List<SemanticSearchHit> incremental = hits(project.id(), 10);
            int incrementalSegments = segmentCount(project.id());
            application.index(project.id(), true, false);

            assertEquals(hits(project.id(), 10), incremental);
            assertEquals(segmentCount(project.id()), incrementalSegments);

            Files.delete(changing);
            application.index(project.id(), false, false);
            assertEquals(1, segmentCount(project.id()));
        }
    }

    @Test
    void anotherSegmentLimitRebuildsTheSemanticIndex() throws Exception {
        Files.writeString(root.resolve("long.txt"), FILLER.repeat(900) + TOPIC + "\n");
        ProjectDescriptor project;
        try (NexusApplication application = application(1)) {
            project = indexed(application);
            assertEquals(2, segmentCount(project.id()));
        }
        try (NexusApplication application = application(32)) {
            assertFalse(application.search(project.id(), QUERY, 5, true).results().stream()
                    .anyMatch(result -> result.candidate().semanticRange() != null), "index incompatible");

            application.index(project.id(), false, false);

            assertEquals(4, segmentCount(project.id()));
        }
    }

    private NexusApplication application(int maxSegmentsPerFile) throws IOException {
        return NexusApplication.create(paths, SemanticSearchConfiguration.enabled(
                new TopicProvider(), SemanticSearchConfiguration.DEFAULT_SEMANTIC_RRF_WEIGHT, maxSegmentsPerFile));
    }

    private ProjectDescriptor indexed(NexusApplication application) throws IOException {
        ProjectDescriptor project = application.registerProject(root, "segments");
        application.index(project.id(), true, false);
        return project;
    }

    private static List<String> segmentDiagnostics(NexusApplication application, ProjectDescriptor project)
            throws IOException {
        return PublicOutputProjection.index(project, application.index(project.id(), true, false).report())
                .report().diagnostics().stream()
                .filter(diagnostic -> diagnostic.startsWith("INDEX_SEMANTIC")).toList();
    }

    private static ContextBundle context(NexusApplication application, ProjectDescriptor project, int budget) {
        return application.context(project.id(), QUERY, budget, Set.of(), Map.of(), true).bundle();
    }

    private List<SemanticSearchHit> hits(UUID project, int limit) throws IOException {
        return new LuceneSemanticSearchIndex(paths, 2).search(project, TOPIC_VECTOR, limit);
    }

    private int segmentCount(UUID project) throws IOException {
        try (Directory directory = FSDirectory.open(paths.projectSemanticLuceneIndex(project));
                DirectoryReader reader = DirectoryReader.open(directory)) {
            return reader.numDocs();
        }
    }

    private static final class TopicProvider implements EmbeddingProvider {
        @Override
        public String modelId() {
            return "test/topic";
        }

        @Override
        public int dimensions() {
            return 2;
        }

        @Override
        public float[] embed(String text) {
            return text.contains(TOPIC) || text.contains(QUERY) ? TOPIC_VECTOR.clone() : new float[] {0.0f, 1.0f};
        }

        @Override
        public List<float[]> embedAll(List<String> texts) {
            List<float[]> vectors = new ArrayList<>();
            texts.forEach(text -> vectors.add(embed(text)));
            return vectors;
        }
    }
}
