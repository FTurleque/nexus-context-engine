package com.nexus.persistence.sqlite;

import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import com.nexus.project.IndexStatus;
import com.nexus.search.lucene.RawLexicalIndex;
import com.nexus.security.PrivateStoragePolicy;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** V027 invalide les dérivés construits sous {@code secret-redaction-v13} et conserve le registre. */
class SchemaMigratorConfigurationFormatUpgradeTest {

    /** Terme lexical distinctif de la valeur d'une paire nom et valeur. */
    private static final String LEAK_TERM = "configurationformatleak";
    private static final int LEGACY_GENERATION = 7;

    @TempDir
    Path temporary;

    @Test
    void upgradesRealV026SchemaOnceAndRebuildsDerivedIndexesUnderTheNewPolicy() throws Exception {
        var paths = new NexusPaths(temporary.resolve("home"));
        PrivateStoragePolicy.ensurePrivateStorage(paths);
        Path root = Files.createDirectory(temporary.resolve("project"));
        // Valeur laissée en clair sous v13 : le nom sensible est dans l'entrée voisine.
        String parser = "- name: DB_PASSWORD\n  value: " + LEAK_TERM;
        Files.writeString(root.resolve("fixture.md"),
                "# ConfigurationFormat\nLe code de test est dans parser.md.\n");
        Files.writeString(root.resolve("parser.md"), parser + "\n");
        UUID id = UUID.randomUUID();
        createV026DatabaseWithReadyProject(paths, id, root);
        writeLegacyLuceneIndexContaining(paths, id, Map.of("parser.md", parser));
        var lexical = new com.nexus.search.lucene.LuceneSearchIndex(paths);
        assertTrue(RawLexicalIndex.containsTerm(paths, id, LEAK_TERM));

        try (var app = NexusApplication.create(paths)) {
            assertEquals(IndexStatus.NOT_INDEXED, app.getProject(id).indexStatus());
            assertNull(app.getProject(id).lastIndexedAt());
            assertEquals("configuration-format", app.getProject(id).name());
            assertThrows(IllegalStateException.class, () -> app.search(id, "ConfigurationFormat", 10, false));
            var repository = new SqliteIndexRepository(new SqliteDatabase(paths));
            // V027 puis V028 incrémentent chacune la génération une fois.
            assertEquals(LEGACY_GENERATION + 2, repository.generation(id));

            var report = app.index(id, false, false).report();

            assertFalse(report.diagnostics().toString().contains(LEAK_TERM));
            assertTrue(lexical.search(id, LEAK_TERM, 10).isEmpty());
            assertTrue(app.search(id, LEAK_TERM, 10, false).results().isEmpty());
            var context = app.context(id, "ConfigurationFormat parser", 2000, Set.of(), Map.of(), true);
            assertFalse(context.bundle().items().isEmpty());
            assertFalse(context.bundle().items().toString().contains(LEAK_TERM));
            long generation = repository.generation(id);
            new SqliteDatabase(paths);
            assertEquals(generation, repository.generation(id));
        }
    }

    @Test
    void freshDatabaseRecordsV027WithChecksum() throws Exception {
        var database = new SqliteDatabase(new NexusPaths(temporary.resolve("fresh")));
        try (var connection = database.openConnection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("SELECT script_name, script_sha256 FROM schema_migrations WHERE version = 27")) {
            assertTrue(rows.next());
            assertEquals("db/migration/V027__invalidate_configuration_format_indexes.sql", rows.getString(1));
            assertEquals(64, rows.getString(2).length());
        }
    }

    /** Base au schéma V026 réel, historique inclus, avec un projet {@code READY}. */
    private static void createV026DatabaseWithReadyProject(NexusPaths paths, UUID id, Path root) throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + paths.databaseFile())) {
            applyMigrationsUpToV026(connection);
            try (var insert = connection.prepareStatement(
                    "INSERT INTO projects VALUES (?, 'configuration-format', ?, 'LOCAL', '2026-01-01T00:00:00Z', 'READY')")) {
                insert.setString(1, id.toString());
                insert.setString(2, root.toRealPath().toString());
                insert.executeUpdate();
            }
            try (var generation = connection.prepareStatement("INSERT INTO project_index_generations VALUES (?, ?)")) {
                generation.setString(1, id.toString());
                generation.setInt(2, LEGACY_GENERATION);
                generation.executeUpdate();
            }
        }
    }

    private static void applyMigrationsUpToV026(Connection connection) throws Exception {
        List<Path> migrations;
        var migrationResource = Objects.requireNonNull(
                SchemaMigratorConfigurationFormatUpgradeTest.class.getResource("/db/migration"),
                "Missing /db/migration test resource");
        try (var files = Files.list(Path.of(migrationResource.toURI()))) {
            migrations = files.filter(path -> path.getFileName().toString().matches("V0(?:0[1-9]|1[0-9]|2[0-6])__.*\\.sql"))
                    .sorted().toList();
        }
        assertEquals(26, migrations.size());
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

    /** Index Lucene construit sous {@code secret-redaction-v13} : la valeur de la paire y figure en clair. */
    private static void writeLegacyLuceneIndexContaining(NexusPaths paths, UUID id, Map<String, String> contents)
            throws Exception {
        PrivateStoragePolicy.ensurePrivateDirectory(paths, paths.projectLuceneIndex(id));
        try (var directory = FSDirectory.open(paths.projectLuceneIndex(id));
             var analyzer = new StandardAnalyzer();
             var writer = new IndexWriter(directory, new IndexWriterConfig(analyzer))) {
            for (var entry : contents.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
                var document = new Document();
                document.add(new StringField("path", entry.getKey(), Field.Store.YES));
                document.add(new StringField("language", "markdown", Field.Store.YES));
                document.add(new StringField("category", "DOCUMENTATION", Field.Store.YES));
                document.add(new TextField("content", entry.getValue(), Field.Store.NO));
                writer.addDocument(document);
            }
        }
    }
}
