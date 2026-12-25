package com.nexus.persistence.sqlite;

import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import com.nexus.project.ProjectDescriptor;
import com.nexus.search.semantic.SemanticSearchConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Suppression d'un projet et de tous ses faits canoniques, projections FTS5 comprises. */
class SqliteProjectRepositoryDeleteTest {

    /** Tables rattachées à un projet par une colonne {@code project_id}, puis par leur fichier. */
    private static final Map<String, String> CHILD_TABLES = Map.of(
            "symbols", "file_id IN (SELECT id FROM indexed_files)",
            "index_staged_symbols", "staged_file_id IN (SELECT id FROM index_staged_files)",
            "index_staged_relations", "staged_file_id IN (SELECT id FROM index_staged_files)");

    @TempDir
    Path temporaryDirectory;

    @Test
    void deletesEveryRowOfTheProjectAndNoneOfTheOther() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        SqliteProjectRepository repository = new SqliteProjectRepository(database);
        UUID removed;
        UUID kept;
        try (NexusApplication application =
                NexusApplication.create(paths, SemanticSearchConfiguration.disabled())) {
            removed = indexed(application, "RemovedWidget");
            kept = indexed(application, "KeptWidget");
        }
        stageAnalysis(database, removed);
        Map<String, Integer> removedBefore = rowsByTable(database, removed);
        Map<String, Integer> keptBefore = rowsByTable(database, kept);
        for (String table : List.of("project_languages", "indexed_files", "symbol_relations",
                "project_index_generations", "index_staged_files")) {
            assertTrue(removedBefore.get(table) > 0, table + " doit contenir des lignes : " + removedBefore);
        }
        assertTrue(ftsMatches(database, "symbol_search_fts", "Rem") > 0);
        assertTrue(ftsMatches(database, "relation_search_fts", "Rem") > 0);
        int keptSymbols = ftsMatches(database, "symbol_search_fts", "Kep");
        int keptRelations = ftsMatches(database, "relation_search_fts", "Kep");
        assertTrue(keptSymbols > 0 && keptRelations > 0);

        assertTrue(repository.delete(removed));

        rowsByTable(database, removed).forEach((table, rows) -> assertEquals(0, rows, table));
        assertEquals(keptBefore, rowsByTable(database, kept));
        for (Map.Entry<String, String> child : CHILD_TABLES.entrySet()) {
            assertEquals(0, count(database,
                    "SELECT COUNT(*) FROM " + child.getKey() + " WHERE NOT (" + child.getValue() + ")"), child.getKey());
        }
        assertEquals(0, count(database, "SELECT COUNT(*) FROM index_staged_symbols"));
        assertEquals(0, ftsMatches(database, "symbol_search_fts", "Rem"));
        assertEquals(0, ftsMatches(database, "relation_search_fts", "Rem"));
        assertEquals(keptSymbols, ftsMatches(database, "symbol_search_fts", "Kep"));
        assertEquals(keptRelations, ftsMatches(database, "relation_search_fts", "Kep"));
        assertEquals(0, count(database, "SELECT COUNT(*) FROM symbol_search_pending"));
        assertEquals(0, count(database, "SELECT COUNT(*) FROM relation_search_pending"));
        assertEquals(List.of(kept), repository.findAll().stream().map(ProjectDescriptor::id).toList());

        assertFalse(repository.delete(removed));
    }

    private UUID indexed(NexusApplication application, String type) throws Exception {
        Path root = Files.createDirectories(temporaryDirectory.resolve(type));
        Files.writeString(root.resolve(type + ".java"),
                "import demo." + type + "Dependency;\nclass " + type + " { void run() { } }\n");
        UUID id = application.registerProject(root, type).id();
        application.index(id, false, false);
        return id;
    }

    /** Reste d'une indexation interrompue : lignes de mise en attente sans publication. */
    private static void stageAnalysis(SqliteDatabase database, UUID projectId) throws SQLException {
        try (Connection connection = database.openConnection();
                PreparedStatement statement = connection.prepareStatement("INSERT INTO index_staged_files"
                        + "(project_id, relative_path, language, size_bytes, content_hash, modified_at,"
                        + " estimated_tokens, category) SELECT project_id, relative_path, language, size_bytes,"
                        + " content_hash, modified_at, estimated_tokens, category FROM indexed_files"
                        + " WHERE project_id = ?")) {
            statement.setString(1, projectId.toString());
            statement.executeUpdate();
        }
    }

    /** Nombre de lignes du projet dans chaque table du schéma qui porte {@code project_id}. */
    private static Map<String, Integer> rowsByTable(SqliteDatabase database, UUID projectId) throws SQLException {
        List<String> tables = new ArrayList<>();
        try (Connection connection = database.openConnection();
                Statement statement = connection.createStatement();
                ResultSet results = statement.executeQuery("SELECT m.name FROM sqlite_master m"
                        + " JOIN pragma_table_info(m.name) c ON c.name = 'project_id'"
                        + " WHERE m.type = 'table' ORDER BY m.name")) {
            while (results.next()) {
                tables.add(results.getString(1));
            }
        }
        Map<String, Integer> rows = new TreeMap<>();
        for (String table : tables) {
            rows.put(table, count(database,
                    "SELECT COUNT(*) FROM " + table + " WHERE project_id = ?", projectId.toString()));
        }
        assertTrue(rows.size() >= 6, "tables portant project_id : " + rows.keySet());
        return rows;
    }

    /** {@code detail=none} n'accepte pas de phrase : la requête est un seul trigramme. */
    private static int ftsMatches(SqliteDatabase database, String table, String trigram) throws SQLException {
        return count(database, "SELECT COUNT(*) FROM " + table + " WHERE " + table + " MATCH ?", trigram);
    }

    private static int count(SqliteDatabase database, String sql, String... values) throws SQLException {
        try (Connection connection = database.openConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                statement.setString(index + 1, values[index]);
            }
            try (ResultSet results = statement.executeQuery()) {
                results.next();
                return results.getInt(1);
            }
        }
    }
}
