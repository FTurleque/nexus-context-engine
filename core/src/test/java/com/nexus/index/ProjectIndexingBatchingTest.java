package com.nexus.index;

import com.nexus.index.lock.ProjectIndexLockManagers;
import com.nexus.config.NexusPaths;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.index.service.ProjectIndexingService;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRegistry;
import com.nexus.project.ProjectRepository;
import com.nexus.search.LexicalSearchHit;
import com.nexus.search.SearchIndex;
import com.nexus.search.SearchIndexSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProjectIndexingBatchingTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void rebuildsDerivedIndexInBoundedDocumentBatches() throws Exception {
        Path projectRoot = Files.createDirectory(temporaryDirectory.resolve("project"));
        for (int index = 0; index < 5; index++) {
            Files.writeString(
                    projectRoot.resolve("doc-%d.md".formatted(index)),
                    "document-%d-%s%n".formatted(index, "x".repeat(20)));
        }

        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectDescriptor project = new ProjectRegistry(projectRepository).register(projectRoot, "batch-demo");
        CapturingSearchIndex searchIndex = new CapturingSearchIndex();
        long batchBytes = 70L;

        ProjectIndexingService service = ProjectIndexingServices.withBatching(
                projectRepository,
                indexRepository,
                ProjectScanners.withDefaults(),
                List.of(),
                searchIndex,
                List.of(),
                List.of(),
                SemanticIndexing.disabled(),
                Duration.ofSeconds(5),
                ProjectIndexLockManagers.processLocalOnly(),
                100,
                batchBytes);

        IndexingReport report = service.index(project.id());

        assertEquals(5, report.changedFiles());
        assertEquals(1, searchIndex.rebuildSessions);
        assertEquals(5, searchIndex.batches.stream().mapToInt(List::size).sum());
        assertTrue(searchIndex.batches.size() >= 3);
        assertTrue(searchIndex.batches.stream().allMatch(batch -> batchBytes(batch) <= batchBytes));
    }

    @Test
    void publishesEveryDocumentRedactedOnceAndMarkedAtTheCurrentPolicy() throws Exception {
        Path projectRoot = Files.createDirectory(temporaryDirectory.resolve("marked-project"));
        Files.writeString(projectRoot.resolve("config.md"),
                "password = \"pipeline-secret-value-0123\"\nplain visible text\n");
        Files.writeString(projectRoot.resolve("plain.md"), "only plain text\n");

        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("marked-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectDescriptor project = new ProjectRegistry(projectRepository).register(projectRoot, "marked-demo");
        CapturingSearchIndex searchIndex = new CapturingSearchIndex();

        ProjectIndexingService service = ProjectIndexingServices.withBatching(
                projectRepository,
                indexRepository,
                ProjectScanners.withDefaults(),
                List.of(),
                searchIndex,
                List.of(),
                List.of(),
                SemanticIndexing.disabled(),
                Duration.ofSeconds(5),
                ProjectIndexLockManagers.processLocalOnly(),
                100,
                1_000_000L);
        service.index(project.id());

        List<SearchDocument> published = searchIndex.batches.stream().flatMap(List::stream).toList();
        assertEquals(2, published.size());
        for (SearchDocument document : published) {
            assertTrue(document.redacted() != null && document.redacted().isCurrent(), document.relativePath());
            assertEquals(document.redacted().value(), document.content());
            assertTrue(!document.content().contains("pipeline-secret-value-0123"), document.relativePath());
        }
    }

    private static long batchBytes(List<SearchDocument> documents) {
        return documents.stream()
                .map(SearchDocument::content)
                .mapToLong(content -> content.getBytes(StandardCharsets.UTF_8).length)
                .sum();
    }

    private static final class CapturingSearchIndex implements SearchIndex {
        private int rebuildSessions;
        private final List<List<SearchDocument>> batches = new ArrayList<>();

        @Override
        public void delete(UUID projectId) {
            throw new UnsupportedOperationException("Suppression non attendue dans ce test");
        }

        @Override
        public SearchIndexSession openSession(UUID projectId, boolean rebuild) {
            if (rebuild) {
                rebuildSessions++;
            }
            return new SearchIndexSession() {
                @Override
                public void applyChanges(List<SearchDocument> documents, Set<String> removedPaths) {
                    if (!documents.isEmpty()) {
                        batches.add(List.copyOf(documents));
                    }
                }

                @Override
                public void commit() {
                    // Capture seulement : rien à publier.
                }

                @Override
                public void close() {
                    // Aucune ressource ouverte.
                }
            };
        }

        @Override
        public List<LexicalSearchHit> search(UUID projectId, String query, int limit) {
            return List.of();
        }
    }
}
