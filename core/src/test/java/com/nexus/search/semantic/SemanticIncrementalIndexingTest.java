package com.nexus.search.semantic;

import com.nexus.config.NexusPaths;
import com.nexus.index.CanonicalIndexFingerprint;
import com.nexus.index.IndexRepository;
import com.nexus.index.IndexingReport;
import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.index.service.ProjectIndexingService;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRegistry;
import com.nexus.project.ProjectRepository;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.search.lucene.LuceneSearchIndex;
import com.nexus.search.semantic.lucene.LuceneSemanticSearchIndex;
import com.nexus.testsupport.UnreadableEntries;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AUD-PRF-01 : segments envoyés au fournisseur d'embeddings par une indexation incrémentale. */
class SemanticIncrementalIndexingTest {

    private static final int FILES = 6;
    /** Sujets écrits après la première indexation, hors de ceux des fichiers initiaux. */
    private static final int NEW_TOPIC = 10;

    @TempDir
    Path temporaryDirectory;

    private Path root;
    private IndexRepository files;
    private ProjectDescriptor project;
    private TopicProvider embeddings;
    private LuceneSemanticSearchIndex semanticIndex;
    private ProjectIndexingService service;

    @BeforeEach
    void indexProject() throws Exception {
        root = Files.createDirectory(temporaryDirectory.resolve("project"));
        for (int index = 0; index < FILES; index++) {
            write(file(index), topic(index));
        }
        write("AGENTS.md", "# Consignes\n");
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projects = new SqliteProjectRepository(database);
        files = new SqliteIndexRepository(database);
        project = new ProjectRegistry(projects).register(root, "incremental");
        embeddings = new TopicProvider();
        semanticIndex = new LuceneSemanticSearchIndex(paths, TopicProvider.DIMENSIONS);
        service = ProjectIndexingServices.withSemantic(projects, files, ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer()), new LuceneSearchIndex(paths), List.of(), List.of(),
                SemanticIndexingServices.of(embeddings, semanticIndex));

        assertEquals(FILES, segmentsSentByIndexing());
    }

    @Test
    void aModifiedFileIsTheOnlyOneSent() throws Exception {
        write(file(2), topic(NEW_TOPIC));

        assertEquals(1, segmentsSentByIndexing());

        SearchCandidate found = search(NEW_TOPIC).getFirst();
        assertEquals("file:" + file(2), found.id());
        assertTrue(found.excerpt().contains(topic(NEW_TOPIC)), found.excerpt());
        assertEquals(FILES, search(2).size());
        assertTrue(search(2).stream().noneMatch(candidate -> candidate.excerpt().contains(topic(2))),
                "l'ancien contenu n'est plus rendu");
        assertEquals("file:" + file(3), search(3).getFirst().id());
    }

    @Test
    void anAddedFileIsTheOnlyOneSent() throws Exception {
        write("ajout.txt", topic(NEW_TOPIC));

        assertEquals(1, segmentsSentByIndexing());

        assertEquals("file:ajout.txt", search(NEW_TOPIC).getFirst().id());
        assertInitialFilesFound(IntStream.range(0, FILES));
    }

    @Test
    void aDeletedFileSendsNothing() throws Exception {
        Files.delete(root.resolve(file(4)));

        assertEquals(0, segmentsSentByIndexing());

        assertTrue(search(4).stream().noneMatch(candidate -> candidate.id().equals("file:" + file(4))));
        assertInitialFilesFound(IntStream.range(0, FILES).filter(index -> index != 4));
    }

    @Test
    void aChangeOfInstructionsOnlySendsNothing() throws Exception {
        write("AGENTS.md", "# Consignes modifiées\n");

        assertEquals(0, segmentsSentByIndexing());

        assertInitialFilesFound(IntStream.range(0, FILES));
    }

    @Test
    void anUnchangedProjectSendsNothing() throws Exception {
        assertEquals(0, segmentsSentByIndexing());

        assertInitialFilesFound(IntStream.range(0, FILES));
    }

    @Test
    void aDeletedSemanticIndexIsRebuiltWhenOneFileChanges() throws Exception {
        semanticIndex.delete(project.id());
        write(file(1), topic(NEW_TOPIC));

        assertEquals(FILES, segmentsSentByIndexing());

        assertEquals("file:" + file(1), search(NEW_TOPIC).getFirst().id());
    }

    @Test
    void aFileRefusedByItsAnalyzerIsSentOnlyWhenItChanges() throws Exception {
        write("Casse.java", "class Casse { void f( } // " + topic(NEW_TOPIC));
        assertEquals(1, segmentsSentByIndexing());

        write(file(0), topic(NEW_TOPIC + 1));

        assertEquals(1, segmentsSentByIndexing());
        assertEquals("file:Casse.java", search(NEW_TOPIC).getFirst().id());
    }

    @Test
    void aFileThatBecomesUnreadableIsRemovedAndLaterSentAlone() throws Exception {
        try (UnreadableEntries denied = UnreadableEntries.deny(root.resolve(file(5)))) {
            assertEquals(0, segmentsSentByIndexing());
            assertFalse(files.findFiles(project.id()).containsKey(file(5)));
            assertInitialFilesFound(IntStream.range(0, 5));
        }

        assertEquals(1, segmentsSentByIndexing());
        assertInitialFilesFound(IntStream.range(0, FILES));
    }

    /**
     * Indexe le projet et compte les segments reçus par le fournisseur. L'index sémantique publié doit
     * décrire les fichiers enregistrés, sinon la recherche l'ignorerait et l'indexation suivante enverrait tout.
     */
    private int segmentsSentByIndexing() throws IOException {
        embeddings.received = 0;
        IndexingReport report = service.index(project.id());
        int sent = embeddings.received;
        assertEquals(files.findFiles(project.id()).size(), report.scannedFiles());
        assertTrue(semanticIndex.isCompatible(project.id(), SemanticIndexProvenance.current(
                CanonicalIndexFingerprint.fromIndexedFiles(files.findFiles(project.id())), embeddings)));
        return sent;
    }

    private void assertInitialFilesFound(IntStream indexes) throws IOException {
        for (int index : indexes.toArray()) {
            assertEquals("file:" + file(index), search(index).getFirst().id());
        }
    }

    private List<SearchCandidate> search(int topic) throws IOException {
        return SemanticSearchStrategies.of(embeddings, semanticIndex, files).search(project, topic(topic), 20);
    }

    private void write(String name, String content) throws IOException {
        Files.writeString(root.resolve(name), content);
    }

    private static String file(int index) {
        return "doc-" + index + ".txt";
    }

    private static String topic(int index) {
        return "sujet<" + index + ">";
    }

    /** Un axe par sujet : le fichier qui porte le sujet cherché est le seul de score maximal. */
    private static final class TopicProvider implements EmbeddingProvider {
        private static final int DIMENSIONS = 16;
        private static final Pattern TOPIC = Pattern.compile("sujet<(\\d+)>");
        private int received;

        @Override
        public String modelId() {
            return "topic-fixture";
        }

        @Override
        public int dimensions() {
            return DIMENSIONS;
        }

        @Override
        public float[] embed(String text) {
            received++;
            Matcher matcher = TOPIC.matcher(text);
            float[] vector = new float[DIMENSIONS];
            vector[matcher.find() ? Integer.parseInt(matcher.group(1)) : DIMENSIONS - 1] = 1.0f;
            return vector;
        }
    }
}
