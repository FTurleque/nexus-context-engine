package com.nexus.search.semantic.lucene;

import com.nexus.search.semantic.SemanticIndexWrites;
import com.nexus.security.PrivateStoragePolicy;

import com.nexus.config.NexusPaths;
import com.nexus.index.FileCategory;
import com.nexus.search.candidate.LineRange;
import com.nexus.search.semantic.SemanticIndexProvenance;
import com.nexus.search.semantic.SemanticSearchHit;
import com.nexus.search.semantic.SemanticVectorDocument;
import com.nexus.testsupport.LogCapture;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LuceneSemanticSearchIndexTest {

    private static final String RECOVERY_GENERATION_PREFIX = "recovery-";

    @TempDir
    Path temporaryDirectory;

    @Test
    void independentPersistentReaderFollowsRepeatedRebuildsAndEmptyCommits() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("independent-reader"));
        UUID project = UUID.randomUUID();
        LuceneSemanticSearchIndex writer = new LuceneSemanticSearchIndex(paths, 3);
        try (var reader = new PersistentLuceneSemanticSearchIndex(paths, 3)) {
            SemanticIndexWrites.rebuild(writer, project, List.of(document("before.java", FileCategory.SOURCE, "before", 1, 0, 0)));
            assertEquals("before.java", reader.search(project, new float[]{1, 0, 0}, 1).getFirst().relativePath());
            for (int iteration = 0; iteration < 3; iteration++) {
                String path = "after-" + iteration + ".java";
                SemanticIndexWrites.rebuild(writer, project, List.of(document(path, FileCategory.SOURCE, "after", 1, 0, 0)));
                assertEquals(path, reader.search(project, new float[]{1, 0, 0}, 1).getFirst().relativePath());
            }
            SemanticIndexWrites.rebuild(writer, project, List.of());
            assertEquals(List.of(), reader.search(project, new float[]{1, 0, 0}, 1));
        }
        deleteTree(paths.projectSemanticLuceneIndex(project));
    }

    @Test
    void compatibilityIsReadOnTheCachedReaderAcrossSuccessiveSearches() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("cached-compatibility"));
        UUID project = UUID.randomUUID();
        SemanticIndexProvenance expected = new SemanticIndexProvenance("fp-1", "provider", "model", 3, "profile", 1);
        SemanticIndexProvenance other = new SemanticIndexProvenance("fp-2", "provider", "model", 3, "profile", 1);
        LuceneSemanticSearchIndex writer = new LuceneSemanticSearchIndex(paths, 3);
        SemanticIndexWrites.rebuild(writer, project, expected, List.of(document("a.java", FileCategory.SOURCE, "a", 1, 0, 0)));
        try (var reader = new PersistentLuceneSemanticSearchIndex(paths, 3)) {
            // Sans reader en cache : lecture du dernier commit, aucun DirectoryReader ouvert.
            assertTrue(reader.isCompatible(project, expected));
            assertEquals(0, reader.openedReaderCount());

            reader.search(project, new float[]{1, 0, 0}, 1);
            assertEquals(1, reader.openedReaderCount());
            assertTrue(reader.isCompatible(project, expected));
            reader.search(project, new float[]{1, 0, 0}, 1);
            assertTrue(reader.isCompatible(project, expected));
            assertEquals(1, reader.openedReaderCount());

            // Résultat inchangé : provenance différente, incompatible ; index absent, incompatible.
            assertFalse(reader.isCompatible(project, other));
            assertFalse(reader.isCompatible(UUID.randomUUID(), expected));

            // Un commit d'un autre writer est vu par le reader en cache, sans nouvelle ouverture.
            SemanticIndexWrites.rebuild(writer, project, other, List.of(document("b.java", FileCategory.SOURCE, "b", 1, 0, 0)));
            assertFalse(reader.isCompatible(project, expected));
            assertTrue(reader.isCompatible(project, other));
        }
    }

    @Test
    void independentReaderFollowsRecoveryFromCorruptCommitAndCanThenWrite() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("independent-recovery"));
        UUID project = UUID.randomUUID();
        LuceneSemanticSearchIndex writer = new LuceneSemanticSearchIndex(paths, 3);
        try (var reader = new PersistentLuceneSemanticSearchIndex(paths, 3)) {
            SemanticIndexWrites.rebuild(writer, project, List.of(document("before.java", FileCategory.SOURCE, "before", 1, 0, 0)));
            assertEquals("before.java", reader.search(project, new float[]{1, 0, 0}, 1).getFirst().relativePath());
            corruptCommitFiles(paths.projectSemanticLuceneIndex(project));
            SemanticIndexWrites.rebuild(writer, project, List.of(document("recovered.java", FileCategory.SOURCE, "after", 1, 0, 0)));
            // An idle cached reader may be followed by a mutation, not only by a search.
            SemanticIndexWrites.applyChanges(reader, project,
                    List.of(document("updated.java", FileCategory.SOURCE, "updated", 1, 0, 0)),
                    Set.of("recovered.java"));
            assertEquals("updated.java", reader.search(project, new float[]{1, 0, 0}, 1).getFirst().relativePath());
            assertEquals("updated.java", writer.search(project, new float[]{1, 0, 0}, 1).getFirst().relativePath());
        }
        deleteTree(paths.projectSemanticLuceneIndex(project));
    }

    @Test
    void rebuildWithNewDimensionsDoesNotServeThePreviousVectorSpace() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("dimension-rebuild"));
        UUID project = UUID.randomUUID();
        LuceneSemanticSearchIndex original = new LuceneSemanticSearchIndex(paths, 2);
        try (var oldReader = new PersistentLuceneSemanticSearchIndex(paths, 2)) {
            SemanticIndexWrites.rebuild(original, project, List.of(document("before.java", FileCategory.SOURCE, "before", 1, 0)));
            oldReader.search(project, new float[]{1, 0}, 1);
            LuceneSemanticSearchIndex resized = new LuceneSemanticSearchIndex(paths, 3);
            SemanticIndexWrites.rebuild(resized, project, List.of(document("after.java", FileCategory.SOURCE, "after", 1, 0, 0)));
            assertEquals("after.java", resized.search(project, new float[]{1, 0, 0}, 1).getFirst().relativePath());
            assertThrows(IllegalArgumentException.class, () -> oldReader.search(project, new float[]{1, 0}, 1));
        }
    }

    @Test
    void deleteClosesTheCachedReaderAndLeavesTheOtherProjects() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("delete-home"));
        UUID removed = UUID.randomUUID();
        UUID kept = UUID.randomUUID();
        try (var index = new PersistentLuceneSemanticSearchIndex(paths, 3)) {
            for (UUID project : List.of(removed, kept)) {
                SemanticIndexWrites.rebuild(index, project,
                        List.of(document("a.java", FileCategory.SOURCE, "a", 1, 0, 0)));
                assertEquals(1, index.search(project, new float[]{1, 0, 0}, 1).size());
            }
            assertEquals(2, index.cachedProjectCount());

            index.delete(removed);

            assertEquals(1, index.cachedProjectCount());
            assertFalse(Files.exists(paths.projectSemanticLuceneIndex(removed)));
            assertEquals(List.of(), index.search(removed, new float[]{1, 0, 0}, 1));
            assertEquals(1, index.search(kept, new float[]{1, 0, 0}, 1).size());
        }
    }

    @Test
    void failedRebuildDoesNotPublishPartialDocuments() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("failed-rebuild"));
        UUID project = UUID.randomUUID();
        LuceneSemanticSearchIndex writer = new LuceneSemanticSearchIndex(paths, 3);
        SemanticIndexWrites.rebuild(writer, project, List.of(document("before.java", FileCategory.SOURCE, "before", 1, 0, 0)));
        List<SemanticVectorDocument> invalidDocuments = List.of(
                document("partial.java", FileCategory.SOURCE, "partial", 1, 0, 0),
                document("invalid.java", FileCategory.SOURCE, "invalid", 1, 0));
        assertThrows(IllegalArgumentException.class, () -> SemanticIndexWrites.rebuild(writer, project, invalidDocuments));
        assertEquals("before.java", writer.search(project, new float[]{1, 0, 0}, 2).getFirst().relativePath());
        assertEquals(1, writer.search(project, new float[]{1, 0, 0}, 2).size());
    }

    @Test
    void refusesRecoveryPointersOutsideTheSemanticDirectory() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("invalid-pointer"));
        UUID project = UUID.randomUUID();
        Path root = paths.projectSemanticLuceneIndex(project);
        PrivateStoragePolicy.ensurePrivateDirectory(paths, root);
        Files.writeString(root.resolve("current-generation"), "../outside");
        LuceneSemanticSearchIndex writer = new LuceneSemanticSearchIndex(paths, 3);
        assertThrows(IOException.class, () -> writer.search(project, new float[]{1, 0, 0}, 1));
    }

    @Test
    void removesOnlyStaleInactiveRecoveryGenerations() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("recovery-gc"));
        UUID project = UUID.randomUUID();
        Path root = paths.projectSemanticLuceneIndex(project);
        PrivateStoragePolicy.ensurePrivateDirectory(paths, root);

        Path active = root.resolve(RECOVERY_GENERATION_PREFIX + UUID.randomUUID());
        Path stale = root.resolve(RECOVERY_GENERATION_PREFIX + UUID.randomUUID());
        Path recent = root.resolve(RECOVERY_GENERATION_PREFIX + UUID.randomUUID());
        Path unrelated = root.resolve("manual-backup");
        PrivateStoragePolicy.ensurePrivateDirectory(paths, active);
        PrivateStoragePolicy.ensurePrivateDirectory(paths, stale);
        PrivateStoragePolicy.ensurePrivateDirectory(paths, recent);
        PrivateStoragePolicy.ensurePrivateDirectory(paths, unrelated);
        Files.writeString(stale.resolve("marker"), "stale");

        Instant now = Instant.now();
        Files.setLastModifiedTime(active, FileTime.from(now.minus(Duration.ofDays(3))));
        Files.setLastModifiedTime(stale, FileTime.from(now.minus(Duration.ofDays(2))));
        Files.setLastModifiedTime(recent, FileTime.from(now.minus(Duration.ofHours(1))));

        LuceneSemanticSearchIndex.cleanupRecoveryGenerations(
                root,
                active,
                FileTime.from(now.minus(Duration.ofHours(24))));

        assertTrue(Files.isDirectory(active), "the active generation must never be garbage collected");
        assertFalse(Files.exists(stale), "stale inactive recovery generations must be removed");
        assertTrue(Files.isDirectory(recent), "recent inactive generations remain available to old readers");
        assertTrue(Files.isDirectory(unrelated), "non-recovery directories must not be touched");
    }

    @Test
    void rebuildsAndFindsNearestDocuments() throws Exception {
        LuceneSemanticSearchIndex index = new LuceneSemanticSearchIndex(
                new NexusPaths(temporaryDirectory.resolve("nexus-home")),
                3);
        UUID projectId = UUID.randomUUID();

        SemanticIndexWrites.rebuild(index, projectId, List.of(
                document("docs/architecture.md", FileCategory.DOCUMENTATION, "architecture", 1.0f, 0.0f, 0.0f),
                document("docs/database.md", FileCategory.DOCUMENTATION, "database", 0.0f, 1.0f, 0.0f)));

        List<SemanticSearchHit> hits = index.search(projectId, new float[]{1.0f, 0.05f, 0.0f}, 2);

        assertEquals(2, hits.size());
        assertEquals("docs/architecture.md", hits.getFirst().relativePath());
        assertEquals(FileCategory.DOCUMENTATION, hits.getFirst().category());
    }

    @Test
    void appliesUpdatesAndRemovalsByRelativePath() throws Exception {
        LuceneSemanticSearchIndex index = new LuceneSemanticSearchIndex(
                new NexusPaths(temporaryDirectory.resolve("nexus-home")),
                3);
        UUID projectId = UUID.randomUUID();

        SemanticIndexWrites.rebuild(index, projectId, List.of(
                document("docs/architecture.md", FileCategory.DOCUMENTATION, "architecture", 1.0f, 0.0f, 0.0f),
                document("docs/database.md", FileCategory.DOCUMENTATION, "database", 0.0f, 1.0f, 0.0f)));

        SemanticIndexWrites.applyChanges(index, 
                projectId,
                List.of(document("docs/boundaries.md", FileCategory.DOCUMENTATION, "boundaries", 1.0f, 0.0f, 0.0f)),
                Set.of("docs/architecture.md"));

        List<SemanticSearchHit> hits = index.search(projectId, new float[]{1.0f, 0.0f, 0.0f}, 5);

        assertEquals("docs/boundaries.md", hits.getFirst().relativePath());
        assertFalse(hits.stream().anyMatch(hit -> hit.relativePath().equals("docs/architecture.md")));
    }

    @Test
    void explicitRebuildRecoversPhysicallyCorruptIndex() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("semantic-corruption-home"));
        LuceneSemanticSearchIndex index = new LuceneSemanticSearchIndex(paths, 3);
        UUID projectId = UUID.randomUUID();
        SemanticIndexWrites.rebuild(index, projectId, List.of(
                document("docs/before.md", FileCategory.DOCUMENTATION, "before", 1.0f, 0.0f, 0.0f)));

        corruptCommitFiles(paths.projectSemanticLuceneIndex(projectId));

        assertThrows(
                IOException.class,
                () -> index.search(projectId, new float[]{1.0f, 0.0f, 0.0f}, 5));

        SemanticIndexWrites.rebuild(index, projectId, List.of(
                document("docs/recovered.md", FileCategory.DOCUMENTATION, "recovered", 1.0f, 0.0f, 0.0f)));
        List<SemanticSearchHit> recovered =
                index.search(projectId, new float[]{1.0f, 0.0f, 0.0f}, 5);

        assertEquals(1, recovered.size());
        assertEquals("docs/recovered.md", recovered.getFirst().relativePath());
    }

    @Test
    void closesAllHandlesAfterRebuildUpdateAndSearch() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("semantic-lifecycle-home"));
        LuceneSemanticSearchIndex index = new LuceneSemanticSearchIndex(paths, 3);
        UUID projectId = UUID.randomUUID();
        SemanticIndexWrites.rebuild(index, projectId, List.of(
                document("docs/a.md", FileCategory.DOCUMENTATION, "a", 1.0f, 0.0f, 0.0f)));
        SemanticIndexWrites.applyChanges(index, projectId, List.of(
                document("docs/b.md", FileCategory.DOCUMENTATION, "b", 0.9f, 0.1f, 0.0f)), Set.of());
        index.search(projectId, new float[]{1.0f, 0.0f, 0.0f}, 5);

        deleteTree(paths.projectSemanticLuceneIndex(projectId));
        assertFalse(Files.exists(paths.projectSemanticLuceneIndex(projectId)));
    }

    @Test
    void aFileFiguresOnceWithItsBestSegment() throws Exception {
        LuceneSemanticSearchIndex index = index("best-segment");
        UUID project = UUID.randomUUID();
        SemanticIndexWrites.rebuild(index, project, List.of(
                segment("long.java", 1, 1.0f, 0.5f),
                segment("long.java", 2, 1.0f, 0.1f),
                segment("long.java", 3, 0.0f, 1.0f),
                segment("other.java", 1, 1.0f, 0.3f)));

        List<SemanticSearchHit> hits = index.search(project, QUERY, 2);

        assertEquals(List.of("long.java", "other.java"), paths(hits));
        assertEquals(new LineRange(11, 20), lines(hits.getFirst()));
        assertEquals("long.java-2", hits.getFirst().excerpt());
        assertTrue(hits.get(0).score() > hits.get(1).score());
    }

    @Test
    void theLimitCountsFilesNotSegments() throws Exception {
        LuceneSemanticSearchIndex index = index("file-limit");
        UUID project = UUID.randomUUID();
        List<SemanticVectorDocument> documents = new ArrayList<>();
        for (int number = 0; number < 10; number++) {
            documents.add(segment("near-" + number % 3 + ".java", 1 + number / 3, 1.0f, 0.001f * number));
        }
        IntStream.range(0, 20).forEach(number ->
                documents.add(segment("far-%02d.java".formatted(number), 1, 1.0f, 1.0f + number)));
        SemanticIndexWrites.rebuild(index, project, documents);

        List<String> paths = paths(index.search(project, QUERY, 10));

        assertEquals(List.of("near-0.java", "near-1.java", "near-2.java", "far-00.java", "far-01.java", "far-02.java",
                "far-03.java", "far-04.java", "far-05.java", "far-06.java"), paths);
    }

    @Test
    void filesWithTheMaximumNumberOfCloseSegmentsDoNotHideTheOthers() throws Exception {
        LuceneSemanticSearchIndex index = index("dense-files");
        UUID project = UUID.randomUUID();
        List<SemanticVectorDocument> documents = new ArrayList<>();
        for (int file = 0; file < 5; file++) {
            for (int rank = 1; rank <= 256; rank++) {
                documents.add(segment("dense-" + file + ".java", rank, 1.0f, 0.0001f * rank + 0.00001f * file));
            }
        }
        IntStream.range(0, 30).forEach(number ->
                documents.add(segment("far-%02d.java".formatted(number), 1, 1.0f, 1.0f + number)));
        SemanticIndexWrites.rebuild(index, project, documents);

        List<String> paths = paths(index.search(project, QUERY, 10));

        assertEquals(10, paths.stream().distinct().count());
        assertEquals(List.of("dense-0.java", "dense-1.java", "dense-2.java", "dense-3.java", "dense-4.java"),
                paths.subList(0, 5));
        assertEquals(paths, paths(index.search(project, QUERY, 10)));
        assertEquals(35, index.search(project, QUERY, 500).size());
    }

    /** Trois fichiers demandés : les deux premiers remplissent une requête chacun, la troisième rend le dernier. */
    @Test
    void theNumberOfRequestsIsBoundedAndAnIncompleteSearchIsReported() throws Exception {
        NexusPaths home = new NexusPaths(temporaryDirectory.resolve("request-limit"));
        UUID project = UUID.randomUUID();
        List<SemanticVectorDocument> documents = new ArrayList<>();
        IntStream.rangeClosed(1, 3).forEach(rank -> documents.add(segment("a.java", rank, 1.0f, 0.01f * rank)));
        IntStream.rangeClosed(1, 6).forEach(rank -> documents.add(segment("b.java", rank, 1.0f, 0.2f + 0.01f * rank)));
        documents.add(segment("c.java", 1, 1.0f, 1.0f));
        SemanticIndexWrites.rebuild(new LuceneSemanticSearchIndex(home, 2), project, documents);

        try (LogCapture capture = LogCapture.attach(LuceneSemanticSearchIndex.class)) {
            assertEquals(List.of("a.java", "b.java", "c.java"),
                    paths(new LuceneSemanticSearchIndex(home, 2, 3).search(project, QUERY, 3)));
            assertEquals(List.of(), capture.records());

            assertEquals(List.of("a.java", "b.java"),
                    paths(new LuceneSemanticSearchIndex(home, 2, 2).search(project, QUERY, 3)));
            assertEquals(1, capture.records().size());
            assertEquals(Level.WARNING, capture.records().getFirst().getLevel());
            assertTrue(capture.records().getFirst().getMessage().contains("arrêtée à sa borne de travail"));
        }
        assertEquals(16, LuceneSemanticSearchIndex.MAX_RETRIEVAL_ROUNDS);
    }

    @Test
    void equalScoresAreOrderedByPathThenBySegment() throws Exception {
        LuceneSemanticSearchIndex index = index("ties");
        UUID project = UUID.randomUUID();
        SemanticIndexWrites.rebuild(index, project, List.of(
                segment("b.java", 1, 1.0f, 0.0f), segment("b.java", 2, 1.0f, 0.0f), segment("a.java", 1, 1.0f, 0.0f)));

        List<SemanticSearchHit> hits = index.search(project, QUERY, 5);

        assertEquals(List.of("a.java", "b.java"), paths(hits));
        assertEquals(new LineRange(1, 10), lines(hits.getLast()));
    }

    @Test
    void anUpdateReplacesEverySegmentOfTheFile() throws Exception {
        NexusPaths home = new NexusPaths(temporaryDirectory.resolve("fewer-segments"));
        LuceneSemanticSearchIndex index = new LuceneSemanticSearchIndex(home, 2);
        UUID project = UUID.randomUUID();
        SemanticIndexWrites.rebuild(index, project, List.of(
                segment("long.java", 1, 1.0f, 0.0f), segment("long.java", 2, 1.0f, 0.1f),
                segment("long.java", 3, 1.0f, 0.2f), segment("other.java", 1, 0.0f, 1.0f)));
        assertEquals(3, documentCount(home, project, "long.java"));

        SemanticIndexWrites.applyChanges(index, project, List.of(segment("long.java", 1, 0.5f, 0.5f)), Set.of());
        assertEquals(1, documentCount(home, project, "long.java"));

        SemanticIndexWrites.applyChanges(index, project,
                List.of(segment("long.java", 1, 0.5f, 0.5f), segment("long.java", 2, 1.0f, 0.0f)), Set.of());
        assertEquals(2, documentCount(home, project, "long.java"));
        assertEquals(new LineRange(11, 20), lines(index.search(project, QUERY, 1).getFirst()));

        SemanticIndexWrites.applyChanges(index, project, List.of(), Set.of("long.java"));
        assertEquals(List.of("other.java"), paths(index.search(project, QUERY, 5)));
    }

    private static final float[] QUERY = {1.0f, 0.0f};

    private LuceneSemanticSearchIndex index(String home) {
        return new LuceneSemanticSearchIndex(new NexusPaths(temporaryDirectory.resolve(home)), 2);
    }

    /** Segment de dix lignes, de rang {@code rank} à partir de 1. */
    private static SemanticVectorDocument segment(String path, int rank, float... vector) {
        return new SemanticVectorDocument(path, FileCategory.SOURCE, path + "-" + rank,
                rank * 10 - 9, rank * 10, vector);
    }

    private static LineRange lines(SemanticSearchHit hit) {
        return new LineRange(hit.startLine(), hit.endLine());
    }

    private static List<String> paths(List<SemanticSearchHit> hits) {
        return hits.stream().map(SemanticSearchHit::relativePath).toList();
    }

    /** Un document supprimé ne compte plus après la fusion que {@code numDocs} ignore : on compte les vivants. */
    private static int documentCount(NexusPaths home, UUID project, String path) throws IOException {
        try (Directory directory = FSDirectory.open(home.projectSemanticLuceneIndex(project));
                DirectoryReader reader = DirectoryReader.open(directory)) {
            return new org.apache.lucene.search.IndexSearcher(reader)
                    .count(new org.apache.lucene.search.TermQuery(new Term("path", path)));
        }
    }

    private static void corruptCommitFiles(Path indexPath) throws IOException {
        try (var files = Files.list(indexPath)) {
            for (Path file : files
                    .filter(path -> path.getFileName().toString().startsWith("segments_"))
                    .toList()) {
                Files.write(
                        file,
                        "corrupt-semantic-index".getBytes(StandardCharsets.UTF_8),
                        StandardOpenOption.WRITE,
                        StandardOpenOption.TRUNCATE_EXISTING);
            }
        }
    }

    private static void deleteTree(Path root) throws Exception {
        try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }

    private static SemanticVectorDocument document(
            String path,
            FileCategory category,
            String excerpt,
            float... vector) {
        return new SemanticVectorDocument(path, category, excerpt, 1, 1, vector);
    }
}
