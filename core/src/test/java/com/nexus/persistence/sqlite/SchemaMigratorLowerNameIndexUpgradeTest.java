package com.nexus.persistence.sqlite;

import com.nexus.config.NexusPaths;
import com.nexus.security.PrivateStoragePolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * V024 (AUD-PRF-01) crée les deux index du nom en minuscules sans invalider aucun dérivé : projets,
 * statuts, générations, fichiers et symboles sont conservés, et la migration n'est appliquée qu'une fois.
 */
class SchemaMigratorLowerNameIndexUpgradeTest {

    private static final int LEGACY_GENERATION = 7;

    @TempDir
    Path temporary;

    @Test
    void upgradesRealV023SchemaWithoutInvalidatingAnyDerivedIndex() throws Exception {
        var paths = new NexusPaths(temporary.resolve("home"));
        PrivateStoragePolicy.ensurePrivateStorage(paths);
        UUID id = UUID.randomUUID();
        createV023DatabaseWithReadyProject(paths, id);
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + paths.databaseFile())) {
            assertNull(indexSql(connection, "idx_symbols_lower_name"), "absent avant V024");
            assertNull(indexSql(connection, "idx_symbols_file_lower_name"), "absent avant V024");
        }

        var database = new SqliteDatabase(paths);

        try (Connection connection = database.openConnection(); Statement statement = connection.createStatement()) {
            assertEquals(List.of("LOWER(name)"), indexExpression(connection, "idx_symbols_lower_name"));
            assertEquals(List.of("file_id", "LOWER(name)"), indexExpression(connection, "idx_symbols_file_lower_name"));
            try (PreparedStatement projectQuery = connection.prepareStatement(
                    "SELECT index_status, last_indexed_at FROM projects WHERE id = ?")) {
                projectQuery.setString(1, id.toString());
                ResultSet project = projectQuery.executeQuery();
                assertTrue(project.next());
                assertEquals("READY", project.getString(1));
                assertEquals("2026-01-01T00:00:00Z", project.getString(2));
            }
            try (PreparedStatement generationQuery = connection.prepareStatement(
                    "SELECT generation FROM project_index_generations WHERE project_id = ?")) {
                generationQuery.setString(1, id.toString());
                ResultSet generation = generationQuery.executeQuery();
                assertTrue(generation.next());
                assertEquals(LEGACY_GENERATION, generation.getInt(1), "aucune génération n'est incrémentée");
            }
            try (ResultSet symbols = statement.executeQuery("SELECT COUNT(*) FROM symbols")) {
                assertTrue(symbols.next());
                assertEquals(2, symbols.getInt(1));
            }
            try (ResultSet applied = statement.executeQuery(
                    "SELECT script_name, script_sha256 FROM schema_migrations WHERE version = 24")) {
                assertTrue(applied.next());
                assertEquals("db/migration/V024__index_symbols_by_lower_name.sql", applied.getString(1));
                assertEquals(64, applied.getString(2).length());
                assertFalse(applied.next());
            }
        }
        // Une seconde ouverture ne rejoue rien : la génération et le nombre de migrations ne bougent pas.
        new SqliteDatabase(paths);
        try (Connection connection = database.openConnection(); Statement statement = connection.createStatement();
             ResultSet count = statement.executeQuery("SELECT COUNT(*) FROM schema_migrations")) {
            assertTrue(count.next());
            assertEquals(28, count.getInt(1));
        }
    }

    @Test
    void freshDatabaseRecordsV024WithChecksum() throws Exception {
        var database = new SqliteDatabase(new NexusPaths(temporary.resolve("fresh")));
        try (var connection = database.openConnection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT script_name, script_sha256 FROM schema_migrations WHERE version = 24")) {
            assertTrue(rows.next());
            assertEquals("db/migration/V024__index_symbols_by_lower_name.sql", rows.getString(1));
            assertEquals(64, rows.getString(2).length());
        }
    }

    /** Base au schéma V023 réel, historique inclus, avec un projet {@code READY} et deux symboles. */
    private void createV023DatabaseWithReadyProject(NexusPaths paths, UUID id) throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + paths.databaseFile())) {
            applyMigrationsUpToV023(connection);
            try (var insert = connection.prepareStatement(
                    "INSERT INTO projects VALUES (?, 'lower-name', ?, 'LOCAL', '2026-01-01T00:00:00Z', 'READY')")) {
                insert.setString(1, id.toString());
                insert.setString(2, temporary.resolve("project").toString());
                insert.executeUpdate();
            }
            try (var generation = connection.prepareStatement("INSERT INTO project_index_generations VALUES (?, ?)")) {
                generation.setString(1, id.toString());
                generation.setInt(2, LEGACY_GENERATION);
                generation.executeUpdate();
            }
            try (var file = connection.prepareStatement("INSERT INTO indexed_files(project_id, relative_path, language, "
                    + "size_bytes, content_hash, modified_at, estimated_tokens, category) "
                    + "VALUES (?, 'src/A.java', 'java', 8, 'hash', '2026-01-01T00:00:00Z', 2, 'SOURCE')")) {
                file.setString(1, id.toString());
                file.executeUpdate();
            }
            // V025 à V028 invalident les dérivés : les marquer appliquées isole l'effet propre de V024.
            try (var applied = connection.prepareStatement("INSERT INTO schema_migrations VALUES (25, "
                    + "'db/migration/V025__invalidate_concatenation_and_call_form_indexes.sql', '2026-01-01T00:00:00Z'), (26, "
                    + "'db/migration/V026__invalidate_lexical_analysis_indexes.sql', '2026-01-01T00:00:00Z'), (27, "
                    + "'db/migration/V027__invalidate_configuration_format_indexes.sql', '2026-01-01T00:00:00Z'), (28, "
                    + "'db/migration/V028__invalidate_redacted_value_form_indexes.sql', '2026-01-01T00:00:00Z')")) {
                applied.executeUpdate();
            }
            insertSymbol(connection, "Id", "demo.Id", "class Id", 1, 2);
            insertSymbol(connection, "Idle", "demo.Idle", "class Idle", 3, 4);
        }
    }

    private static void insertSymbol(Connection connection, String name, String qualifiedName, String signature,
                                     int startLine, int endLine) throws Exception {
        try (var symbol = connection.prepareStatement("INSERT INTO symbols(file_id, kind, name, qualified_name, "
                + "signature, start_line, end_line, source_provider) VALUES (1, 'CLASS', ?, ?, ?, ?, ?, 'javaparser')")) {
            symbol.setString(1, name);
            symbol.setString(2, qualifiedName);
            symbol.setString(3, signature);
            symbol.setInt(4, startLine);
            symbol.setInt(5, endLine);
            symbol.executeUpdate();
        }
    }

    private static void applyMigrationsUpToV023(Connection connection) throws Exception {
        List<Path> migrations;
        var migrationResource = Objects.requireNonNull(
                SchemaMigratorLowerNameIndexUpgradeTest.class.getResource("/db/migration"),
                "Missing /db/migration test resource");
        try (var files = Files.list(Path.of(migrationResource.toURI()))) {
            migrations = files.filter(path -> path.getFileName().toString().matches("V0(?:0[1-9]|1[0-9]|2[0-3])__.*\\.sql"))
                    .sorted().toList();
        }
        assertEquals(23, migrations.size());
        try (var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE schema_migrations("
                    + "version INTEGER PRIMARY KEY, script_name TEXT NOT NULL, applied_at TEXT NOT NULL)");
        }
        try (var statement = connection.createStatement();
             var insert = connection.prepareStatement("INSERT INTO schema_migrations VALUES (?, ?, ?)")) {
            for (int index = 0; index < migrations.size(); index++) {
                for (String sql : SqlScriptSplitter.split(Files.readString(migrations.get(index), StandardCharsets.UTF_8))) {
                    statement.execute(sql);
                }
                insert.setInt(1, index + 1);
                insert.setString(2, "db/migration/" + migrations.get(index).getFileName());
                insert.setString(3, "2026-01-01T00:00:00Z");
                insert.executeUpdate();
            }
        }
    }

    private static String indexSql(Connection connection, String index) throws Exception {
        try (var statement = connection.prepareStatement("SELECT sql FROM sqlite_master WHERE type = 'index' AND name = ?")) {
            statement.setString(1, index);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? rows.getString(1) : null;
            }
        }
    }

    /** Colonnes de l'index, expression comprise, lues dans son DDL. */
    private static List<String> indexExpression(Connection connection, String index) throws Exception {
        String ddl = Objects.requireNonNull(indexSql(connection, index), index);
        List<String> columns = new ArrayList<>();
        for (String column : ddl.substring(ddl.indexOf("ON symbols(") + "ON symbols(".length(), ddl.lastIndexOf(')')).split(",\\s*")) {
            columns.add(column.trim());
        }
        return columns;
    }
}
