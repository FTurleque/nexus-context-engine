package com.nexus.persistence.sqlite;

import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import com.nexus.index.IndexStatistics;
import com.nexus.index.IndexedFile;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectNotReadyException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** V026 invalide les index lexicaux analysés sans pliage et conserve les faits canoniques. */
class SchemaMigratorLexicalAnalysisUpgradeTest {

    private static final String QUERY = "redaction";

    @TempDir
    Path temporary;

    @Test
    void refusesAProjectIndexedBeforeV026ThenRebuildsIt() throws Exception {
        NexusPaths paths = new NexusPaths(temporary.resolve("home"));
        Path root = Files.createDirectory(temporary.resolve("project"));
        Files.writeString(root.resolve("guide.md"), "# Guide de rédaction\n");
        Files.writeString(root.resolve("Order.java"), "import java.util.List;\nclass Order { List<String> lines; }\n");
        UUID id;
        try (NexusApplication application = NexusApplication.create(paths)) {
            id = application.registerProject(root, "lexical-analysis").id();
            application.index(id, false, false);
        }
        SqliteDatabase database = new SqliteDatabase(paths);
        SqliteIndexRepository repository = new SqliteIndexRepository(database);
        Map<String, IndexedFile> files = repository.findFiles(id);
        IndexStatistics statistics = repository.statistics(id);
        assertTrue(statistics.symbols() > 0 && statistics.relations() > 0, statistics.toString());
        long generation = repository.generation(id);
        forgetV026(database);

        try (NexusApplication application = NexusApplication.create(paths)) {
            assertEquals(IndexStatus.NOT_INDEXED, application.getProject(id).indexStatus());
            assertNull(application.getProject(id).lastIndexedAt());
            assertEquals(generation + 1, repository.generation(id));
            assertEquals(files, repository.findFiles(id));
            assertEquals(statistics, repository.statistics(id));
            assertThrows(ProjectNotReadyException.class, () -> application.search(id, QUERY, 10, false));

            assertTrue(application.index(id, false, false).report().fullSearchRebuild());

            assertEquals(IndexStatus.READY, application.getProject(id).indexStatus());
            assertEquals(List.of("guide.md"), application.search(id, QUERY, 10, false).results().stream()
                    .map(result -> result.candidate().path().getFileName().toString())
                    .distinct()
                    .toList());
        }
        long rebuilt = repository.generation(id);
        new SqliteDatabase(paths);
        assertEquals(rebuilt, repository.generation(id), "la migration n'est appliquée qu'une fois");
    }

    @Test
    void freshDatabaseRecordsV026WithChecksum() throws Exception {
        SqliteDatabase database = new SqliteDatabase(new NexusPaths(temporary.resolve("fresh")));
        try (var connection = database.openConnection(); var statement = connection.createStatement();
             var rows = statement.executeQuery(
                     "SELECT script_name, script_sha256 FROM schema_migrations WHERE version = 26")) {
            assertTrue(rows.next());
            assertEquals("db/migration/V026__invalidate_lexical_analysis_indexes.sql", rows.getString(1));
            assertEquals(64, rows.getString(2).length());
        }
    }

    /** V026 ne change aucun objet du schéma : sans sa ligne, la base est une base V025 avec un projet READY. */
    private static void forgetV026(SqliteDatabase database) throws Exception {
        try (var connection = database.openConnection(); var statement = connection.createStatement()) {
            assertEquals(1, statement.executeUpdate("DELETE FROM schema_migrations WHERE version = 26"));
        }
    }
}
