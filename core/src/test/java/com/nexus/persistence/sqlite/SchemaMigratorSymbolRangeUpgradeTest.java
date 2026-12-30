package com.nexus.persistence.sqlite;

import com.nexus.config.NexusPaths;
import com.nexus.index.IndexedSymbol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchemaMigratorSymbolRangeUpgradeTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void freshDatabaseAppliesV005AndRejectsInvalidDirectInserts() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("fresh-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        UUID projectId = UUID.randomUUID();
        seedProject(paths.databaseFile(), projectId, 101, 3, 7, 5);

        try (Connection connection = database.openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT script_name, script_sha256 FROM schema_migrations WHERE version = 5")) {
            assertTrue(resultSet.next());
            assertEquals(
                    "db/migration/V005__enforce_symbol_range_constraints.sql",
                    resultSet.getString("script_name"));
            assertEquals(64, resultSet.getString("script_sha256").length());
        }

        assertDirectSymbolInsertRejected(paths.databaseFile(), 101, 0, 1);
        assertDirectSymbolInsertRejected(paths.databaseFile(), 101, 9, 8);

        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + paths.databaseFile());
             Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            statement.executeUpdate("""
                    INSERT INTO symbols(
                        file_id, kind, name, qualified_name, signature,
                        start_line, end_line, source_provider)
                    VALUES (101, 'METHOD', 'valid', 'example.Foo.valid', 'void valid()', 8, 9, 'javaparser')
                    """);
            assertEquals(2L, scalar(statement, "SELECT COUNT(*) FROM symbols WHERE file_id = 101"));
        }
    }

    @Test
    void upgradesDatabaseFromV004PreservingValidRowsAndConstraints() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("v004-home"));
        Path databaseFile = paths.databaseFile();
        bootstrapMainCompatibleDatabase(databaseFile);
        UUID projectId = UUID.randomUUID();
        seedProject(databaseFile, projectId, 202, 4, 12, 11);
        applyV004(databaseFile);

        // Vérifier les garanties historiques V005 avant l'invalidation V007.
        verifyV005BeforeCurrentUpgrade(databaseFile, 4, 12);
        SqliteDatabase upgraded = new SqliteDatabase(paths);
        SqliteIndexRepository repository = new SqliteIndexRepository(upgraded);

        assertProjectState(upgraded, projectId, "NOT_INDEXED", null, 25, 0, 0, 0);
        List<IndexedSymbol> symbols = SqliteIndexReader.symbols(upgraded, projectId);
        assertTrue(symbols.isEmpty(), "V007 supprime aussi les faits aux plages valides mais aux chemins ambigus");
        assertMigrationApplied(upgraded, 5, "db/migration/V005__enforce_symbol_range_constraints.sql");
        assertMigrationApplied(upgraded, 6, "db/migration/V006__invalidate_unredacted_lexical_indexes.sql");
        assertMigrationApplied(upgraded, 8, "db/migration/V008__indexed_substring_search.sql");
        assertDirectSymbolInsertRejected(databaseFile, 202, -1, -1);

        try (Connection connection = upgraded.openConnection()) {
            connection.setAutoCommit(true);
            assertDoesNotThrow(() -> SchemaMigrator.migrate(connection));
        }
        assertMigrationCount(upgraded, 27L);
    }

    @Test
    void legacyInvalidRangesAreInvalidatedBeforeV005RebuildsSymbols() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("legacy-home"));
        Path databaseFile = paths.databaseFile();
        bootstrapMainCompatibleDatabase(databaseFile);

        UUID invalidProject = UUID.randomUUID();
        UUID validProject = UUID.randomUUID();
        seedProject(databaseFile, invalidProject, 301, -1, -1, 5);
        seedProject(databaseFile, validProject, 302, 3, 7, 11);

        // Vérifier les garanties historiques V005 avant l'invalidation V007.
        verifyV005BeforeCurrentUpgrade(databaseFile, 3, 7);
        SqliteDatabase upgraded = new SqliteDatabase(paths);
        SqliteIndexRepository repository = new SqliteIndexRepository(upgraded);

        assertProjectState(upgraded, invalidProject, "NOT_INDEXED", null, 20, 0, 0, 0);
        assertProjectState(upgraded, validProject, "NOT_INDEXED", null, 25, 0, 0, 0);
        assertTrue(SqliteIndexReader.symbols(upgraded, invalidProject).isEmpty(),
                "la lecture domaine ne doit jamais reconstruire un ancien CodeSymbol invalide");
        assertTrue(SqliteIndexReader.symbols(upgraded, validProject).isEmpty());
        assertMigrationApplied(upgraded, 4, "db/migration/V004__invalidate_invalid_symbol_ranges.sql");
        assertMigrationApplied(upgraded, 5, "db/migration/V005__enforce_symbol_range_constraints.sql");
        assertMigrationApplied(upgraded, 6, "db/migration/V006__invalidate_unredacted_lexical_indexes.sql");
        assertMigrationApplied(upgraded, 8, "db/migration/V008__indexed_substring_search.sql");
    }

    private static void verifyV005BeforeCurrentUpgrade(Path databaseFile, int startLine, int endLine) throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile);
             Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            // Exécuter V004 si elle ne l'était pas déjà ; son invalidation est idempotente.
            executeMigrationResource(statement, "db/migration/V004__invalidate_invalid_symbol_ranges.sql");
            executeMigrationResource(statement, "db/migration/V005__enforce_symbol_range_constraints.sql");
            try (ResultSet rows = statement.executeQuery("SELECT start_line, end_line FROM symbols")) {
                assertTrue(rows.next(), "V005 préserve les symboles aux plages valides");
                assertEquals(startLine, rows.getInt(1));
                assertEquals(endLine, rows.getInt(2));
                assertFalse(rows.next(), "Les symboles invalides sont supprimés avant V005");
            }
        }
    }

    private static void bootstrapMainCompatibleDatabase(Path databaseFile) throws Exception {
        Files.createDirectories(databaseFile.getParent());
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile);
             Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            executeMigrationResource(statement, "db/migration/V001__initial_schema.sql");
            executeMigrationResource(statement, "db/migration/V002__index_generation.sql");
            executeMigrationResource(statement, "db/migration/V003__provider_and_graph_indexes.sql");
            statement.executeUpdate("""
                    CREATE TABLE schema_migrations (
                        version INTEGER PRIMARY KEY,
                        script_name TEXT NOT NULL,
                        applied_at TEXT NOT NULL,
                        script_sha256 TEXT
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO schema_migrations(version, script_name, applied_at, script_sha256)
                    VALUES
                      (1, 'db/migration/V001__initial_schema.sql', '2026-01-01T00:00:00Z', NULL),
                      (2, 'db/migration/V002__index_generation.sql', '2026-01-01T00:00:00Z', NULL),
                      (3, 'db/migration/V003__provider_and_graph_indexes.sql', '2026-01-01T00:00:00Z', NULL)
                    """);
        }
    }

    private static void applyV004(Path databaseFile) throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile);
             Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            executeMigrationResource(statement, "db/migration/V004__invalidate_invalid_symbol_ranges.sql");
            statement.executeUpdate("""
                    INSERT INTO schema_migrations(version, script_name, applied_at, script_sha256)
                    VALUES (4, 'db/migration/V004__invalidate_invalid_symbol_ranges.sql', '2026-01-02T00:00:00Z', NULL)
                    """);
        }
    }

    private static void executeMigrationResource(Statement statement, String resource) throws Exception {
        ClassLoader classLoader = SchemaMigratorSymbolRangeUpgradeTest.class.getClassLoader();
        try (InputStream input = classLoader.getResourceAsStream(resource)) {
            assertFalse(input == null, "fixture migration introuvable : " + resource);
            String script = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            String withoutComments = script.lines()
                    .map(line -> line.stripLeading().startsWith("--") ? "" : line)
                    .collect(Collectors.joining("\n"));
            for (String sql : withoutComments.split(";")) {
                if (!sql.isBlank()) {
                    statement.execute(sql.trim());
                }
            }
        }
    }

    private static void seedProject(
            Path databaseFile,
            UUID projectId,
            long fileId,
            int startLine,
            int endLine,
            long generation) throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile);
             Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            String id = projectId.toString();
            statement.executeUpdate("""
                    INSERT INTO projects(id, name, root_path, source_type, last_indexed_at, index_status)
                    VALUES ('%s', 'project-%s', '/tmp/%s', 'LOCAL', '2026-01-01T00:00:00Z', 'READY')
                    """.formatted(id, fileId, id));
            statement.executeUpdate("""
                    INSERT INTO project_index_generations(project_id, generation)
                    VALUES ('%s', %d)
                    """.formatted(id, generation));
            statement.executeUpdate("""
                    INSERT INTO indexed_files(
                        id, project_id, relative_path, language, size_bytes,
                        content_hash, modified_at, estimated_tokens, category)
                    VALUES (%d, '%s', 'src/Foo%d.java', 'java', 42,
                            'hash-%d', '2026-01-01T00:00:00Z', 10, 'SOURCE')
                    """.formatted(fileId, id, fileId, fileId));
            statement.executeUpdate("""
                    INSERT INTO symbols(
                        file_id, kind, name, qualified_name, signature,
                        start_line, end_line, source_provider)
                    VALUES (%d, 'CLASS', 'Foo%d', 'example.Foo%d', 'class Foo%d', %d, %d, 'javaparser')
                    """.formatted(fileId, fileId, fileId, fileId, startLine, endLine));
            statement.executeUpdate("""
                    INSERT INTO symbol_relations(
                        project_id, file_id, kind, source_ref, target_ref, confidence, source_provider)
                    VALUES ('%s', %d, 'IMPORTS', 'src/Foo%d.java', 'java.lang.String', 1.0, 'javaparser')
                    """.formatted(id, fileId, fileId));
        }
    }

    private static void assertDirectSymbolInsertRejected(
            Path databaseFile,
            long fileId,
            int startLine,
            int endLine) {
        String insertSql = """
                INSERT INTO symbols(
                    file_id, kind, name, qualified_name, signature,
                    start_line, end_line, source_provider)
                VALUES (%d, 'METHOD', 'invalid', 'example.Foo.invalid', 'void invalid()', %d, %d, 'direct-test')
                """.formatted(fileId, startLine, endLine);
        assertThrows(SQLException.class, () -> executeDirectSymbolInsert(databaseFile, insertSql));
    }

    private static void executeDirectSymbolInsert(Path databaseFile, String insertSql) throws SQLException {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + databaseFile);
             Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            statement.executeUpdate(insertSql);
        }
    }

    private static void assertMigrationApplied(
            SqliteDatabase database,
            int version,
            String expectedScript) throws Exception {
        try (Connection connection = database.openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("""
                     SELECT script_name, script_sha256
                     FROM schema_migrations
                     WHERE version = %d
                     """.formatted(version))) {
            assertTrue(resultSet.next());
            assertEquals(expectedScript, resultSet.getString("script_name"));
            assertEquals(64, resultSet.getString("script_sha256").length());
        }
    }

    private static void assertMigrationCount(SqliteDatabase database, long expected) throws Exception {
        try (Connection connection = database.openConnection();
             Statement statement = connection.createStatement()) {
            assertEquals(expected, scalar(statement, "SELECT COUNT(*) FROM schema_migrations"));
        }
    }

    private static void assertProjectState(
            SqliteDatabase database,
            UUID projectId,
            String expectedStatus,
            String expectedLastIndexedAt,
            long expectedGeneration,
            long expectedFiles,
            long expectedSymbols,
            long expectedRelations) throws Exception {
        try (Connection connection = database.openConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet project = statement.executeQuery("""
                    SELECT index_status, last_indexed_at
                    FROM projects
                    WHERE id = '%s'
                    """.formatted(projectId))) {
                assertTrue(project.next());
                assertEquals(expectedStatus, project.getString("index_status"));
                if (expectedLastIndexedAt == null) {
                    assertNull(project.getString("last_indexed_at"));
                } else {
                    assertEquals(expectedLastIndexedAt, project.getString("last_indexed_at"));
                }
            }
            assertEquals(expectedGeneration, scalar(statement,
                    "SELECT generation FROM project_index_generations WHERE project_id = '" + projectId + "'"));
            assertEquals(expectedFiles, scalar(statement,
                    "SELECT COUNT(*) FROM indexed_files WHERE project_id = '" + projectId + "'"));
            assertEquals(expectedSymbols, scalar(statement, """
                    SELECT COUNT(*) FROM symbols s
                    JOIN indexed_files f ON f.id = s.file_id
                    WHERE f.project_id = '%s'
                    """.formatted(projectId)));
            assertEquals(expectedRelations, scalar(statement,
                    "SELECT COUNT(*) FROM symbol_relations WHERE project_id = '" + projectId + "'"));
        }
    }

    private static long scalar(Statement statement, String sql) throws Exception {
        try (ResultSet resultSet = statement.executeQuery(sql)) {
            assertTrue(resultSet.next());
            return resultSet.getLong(1);
        }
    }
}
