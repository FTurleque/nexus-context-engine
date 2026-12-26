package com.nexus.application;

import com.nexus.config.NexusPaths;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectNotReadyException;
import com.nexus.search.candidate.CandidateType;
import com.nexus.search.semantic.SemanticSearchConfiguration;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Un projet READY dont l'index lexical vient d'une autre version n'est servi qu'après réindexation. */
class NexusApplicationLexicalVersionTest {

    private static final String QUERY = "redaction";
    private static final String OBSOLETE = "obsolete-version";

    @TempDir
    Path temporaryDirectory;

    private NexusPaths paths;
    private NexusApplication application;
    private UUID stale;
    private UUID current;

    @BeforeEach
    void setUp() throws Exception {
        paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        application = NexusApplication.createLongLived(paths, SemanticSearchConfiguration.disabled());
        stale = indexedProject("stale");
        current = indexedProject("current");
    }

    @AfterEach
    void tearDown() throws IOException {
        application.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"nexus.lexical.analysis", "nexus.redaction.policy"})
    void aReadyProjectWithAnotherVersionIsRefusedThenServedAfterIndexing(String versionKey) throws Exception {
        // Le lecteur est déjà en cache : il doit voir l'index remplacé.
        assertEquals(1, application.search(stale, QUERY, 5, false).results().size());
        replaceCommitData(versionKey);
        assertEquals(IndexStatus.READY, application.getProject(stale).indexStatus());
        Set<CandidateType> anySource = Set.of();
        Map<String, String> noConstraint = Map.of();
        List<UUID> scope = List.of(current, stale);

        ProjectNotReadyException refusal = assertThrows(
                ProjectNotReadyException.class, () -> application.search(stale, QUERY, 5, false));
        assertTrue(refusal.getMessage().contains("nexus index"), refusal.getMessage());
        assertThrows(ProjectNotReadyException.class,
                () -> application.context(stale, QUERY, 1_000, anySource, noConstraint, false));
        assertThrows(ProjectNotReadyException.class, () -> application.searchAcrossProjects(scope, QUERY, 5, false));
        assertThrows(ProjectNotReadyException.class,
                () -> application.contextAcrossProjects(scope, QUERY, 1_000, anySource, noConstraint, false));
        assertEquals(1, application.search(current, QUERY, 5, false).results().size());

        assertTrue(application.index(stale, false, false).report().fullSearchRebuild());

        assertEquals(1, application.search(stale, QUERY, 5, false).results().size());
        assertEquals(2, application.searchAcrossProjects(scope, QUERY, 5, false).results().size());
    }

    @Test
    void aCommandLineApplicationRefusesTheSameIndex() throws Exception {
        replaceCommitData("nexus.lexical.analysis");

        try (NexusApplication commandLine = NexusApplication.create(paths, SemanticSearchConfiguration.disabled())) {
            assertThrows(ProjectNotReadyException.class, () -> commandLine.search(stale, QUERY, 5, false));
        }
    }

    private UUID indexedProject(String name) throws IOException {
        Path root = Files.createDirectory(temporaryDirectory.resolve(name));
        Files.writeString(root.resolve("guide.md"), "# Guide de rédaction\n");
        UUID projectId = application.registerProject(root, name).id();
        application.index(projectId, false, false);
        return projectId;
    }

    private void replaceCommitData(String versionKey) throws IOException {
        try (Directory directory = FSDirectory.open(paths.projectLuceneIndex(stale))) {
            Map<String, String> data;
            try (DirectoryReader reader = DirectoryReader.open(directory)) {
                data = new TreeMap<>(reader.getIndexCommit().getUserData());
            }
            data.put(versionKey, OBSOLETE);
            try (IndexWriter writer = new IndexWriter(directory, new IndexWriterConfig())) {
                writer.setLiveCommitData(data.entrySet());
                writer.commit();
            }
        }
    }
}
