package com.nexus.persistence.sqlite;

import com.nexus.config.NexusPaths;
import com.nexus.index.IndexedSymbol;
import com.nexus.index.SymbolRelation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqliteIndexedSubstringSearchTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void embeddedSqliteQualifiesCompactFts5TrigramSupport() throws Exception {
        SqliteDatabase database = database("qualification");
        try (Connection connection = database.openConnection();
             Statement statement = connection.createStatement()) {
            String version;
            try (ResultSet resultSet = statement.executeQuery("SELECT sqlite_version()")) {
                assertTrue(resultSet.next());
                version = resultSet.getString(1);
            }
            assertTrue(
                    versionAtLeast(version, 3, 34, 0),
                    () -> "FTS5 trigram requires SQLite >= 3.34.0, embedded version is " + version);

            try (ResultSet resultSet = statement.executeQuery(
                    "SELECT sqlite_compileoption_used('ENABLE_FTS5')")) {
                assertTrue(resultSet.next());
                assertEquals(1, resultSet.getInt(1), "Embedded SQLite must be compiled with FTS5");
            }

            statement.execute("""
                    CREATE VIRTUAL TABLE temp.nexus_fts5_trigram_probe
                    USING fts5(
                        value,
                        tokenize='trigram',
                        content='',
                        detail='none',
                        columnsize=0
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO nexus_fts5_trigram_probe(rowid, value)
                    VALUES (1, 'AlphaNeedleOmega')
                    """);
            try (ResultSet resultSet = statement.executeQuery("""
                    SELECT COUNT(*)
                    FROM nexus_fts5_trigram_probe
                    WHERE nexus_fts5_trigram_probe MATCH '"nee" AND "eed" AND "edl" AND "dle"'
                    """)) {
                assertTrue(resultSet.next());
                assertEquals(1, resultSet.getInt(1));
            }
            statement.executeUpdate("""
                    INSERT INTO nexus_fts5_trigram_probe(
                        nexus_fts5_trigram_probe, rowid, value)
                    VALUES ('delete', 1, 'AlphaNeedleOmega')
                    """);
            try (ResultSet resultSet = statement.executeQuery("""
                    SELECT COUNT(*)
                    FROM nexus_fts5_trigram_probe
                    WHERE nexus_fts5_trigram_probe MATCH '"nee"'
                    """)) {
                assertTrue(resultSet.next());
                assertEquals(0, resultSet.getInt(1));
            }
        }
    }

    @Test
    void trigramIndexesBackContainsSearchAndFlushAtGenerationBoundary() throws Exception {
        SqliteDatabase database = database("search");
        UUID projectId = UUID.randomUUID();
        long fileId;
        try (Connection connection = database.openConnection()) {
            fileId = insertProjectFile(connection, projectId);
            insertSymbol(connection, fileId, "AlphaScaleNeedleService", "demo.AlphaScaleNeedleService");
            insertRelation(
                    connection,
                    projectId,
                    fileId,
                    "demo.AlphaScaleNeedleService",
                    "demo.TargetNeedlePort");
            bumpGeneration(connection, projectId);

            assertEquals(0L, pendingCount(connection, "symbol_search_pending"));
            assertEquals(0L, pendingCount(connection, "relation_search_pending"));
            assertVirtualIndexPlan(connection, "symbol_search_fts", "ScaleNeedle");
            assertVirtualIndexPlan(connection, "relation_search_fts", "TargetNeedle");
            assertFuzzyIndexPlan(connection);
        }

        SqliteIndexRepository repository = new SqliteIndexRepository(database);
        List<IndexedSymbol> symbols = repository.searchSymbols(projectId, "ScaleNeedle", 20);
        assertFalse(symbols.isEmpty());
        assertTrue(symbols.stream().anyMatch(symbol -> symbol.symbol().name().equals("AlphaScaleNeedleService")));

        List<SymbolRelation> relations = repository.searchRelations(projectId, "TargetNeedle", 20);
        assertEquals(1, relations.size());
        assertEquals("demo.TargetNeedlePort", relations.getFirst().target());

        try (Connection connection = database.openConnection();
             PreparedStatement rename = connection.prepareStatement("""
                     UPDATE symbols
                     SET name = ?, qualified_name = ?
                     WHERE file_id = ?
                     """);
             PreparedStatement deleteRelation = connection.prepareStatement("""
                     DELETE FROM symbol_relations
                     WHERE project_id = ?
                     """)) {
            rename.setString(1, "RenamedTrigramService");
            rename.setString(2, "demo.RenamedTrigramService");
            rename.setLong(3, fileId);
            rename.executeUpdate();

            deleteRelation.setString(1, projectId.toString());
            deleteRelation.executeUpdate();

            assertTrue(pendingCount(connection, "symbol_search_pending") > 0);
            assertTrue(pendingCount(connection, "relation_search_pending") > 0);
            bumpGeneration(connection, projectId);
            assertEquals(0L, pendingCount(connection, "symbol_search_pending"));
            assertEquals(0L, pendingCount(connection, "relation_search_pending"));
        }

        assertTrue(repository.searchSymbols(projectId, "ScaleNeedle", 20).isEmpty());
        assertFalse(repository.searchSymbols(projectId, "Trigram", 20).isEmpty());
        assertTrue(repository.searchRelations(projectId, "TargetNeedle", 20).isEmpty());
    }

    @Test
    void canonicalRowsStayStagedUntilGenerationBoundary() throws Exception {
        SqliteDatabase database = database("generation-flush");
        UUID projectId = UUID.randomUUID();
        try (Connection connection = database.openConnection()) {
            connection.setAutoCommit(false);
            long fileId = insertProjectFile(connection, projectId);
            for (int index = 0; index < 5_000; index++) {
                String name = "BatchNeedle" + index;
                insertSymbol(connection, fileId, name, "demo." + name);
            }
            connection.commit();

            assertEquals(5_000L, pendingCount(connection, "symbol_search_pending"));
            assertEquals(0L, matchingCount(connection, "symbol_search_fts", "\"bat\" AND \"atc\" AND \"tch\""));

            bumpGeneration(connection, projectId);

            assertEquals(0L, pendingCount(connection, "symbol_search_pending"));
            assertEquals(5_000L, matchingCount(connection, "symbol_search_fts", "\"bat\" AND \"atc\" AND \"tch\""));
        }
    }

    @Test
    void rollbackRestoresCanonicalRowsAndFlushedProjection() throws Exception {
        SqliteDatabase database = database("projection-rollback");
        UUID projectId = UUID.randomUUID();
        try (Connection connection = database.openConnection();
             Statement statement = connection.createStatement()) {
            long fileId = insertProjectFile(connection, projectId);
            insertSymbol(connection, fileId, "OriginalNeedle", "demo.OriginalNeedle");
            bumpGeneration(connection, projectId);

            connection.setAutoCommit(false);
            statement.executeUpdate("UPDATE symbols SET name = 'ReplacementToken', "
                    + "qualified_name = 'demo.ReplacementToken'");
            bumpGeneration(connection, projectId);
            assertEquals(1L, matchingCount(connection, "symbol_search_fts", "\"rep\""));
            assertEquals(0L, matchingCount(connection, "symbol_search_fts", "\"ori\""));
            connection.rollback();
        }

        // Une nouvelle connexion vérifie l'état réellement conservé sur disque.
        try (Connection connection = database.openConnection();
             Statement statement = connection.createStatement()) {
            assertEquals(0L, pendingCount(connection, "symbol_search_pending"));
            assertEquals(1L, matchingCount(connection, "symbol_search_fts", "\"ori\""));
            assertEquals(0L, matchingCount(connection, "symbol_search_fts", "\"rep\""));
            try (ResultSet row = statement.executeQuery("SELECT name FROM symbols")) {
                assertTrue(row.next());
                assertEquals("OriginalNeedle", row.getString(1));
            }
        }
    }

    @Test
    void twoCharacterQueriesFindTheSymbolAndItsUsagesByName() throws Exception {
        SqliteDatabase database = database("short-query");
        UUID projectId = UUID.randomUUID();
        try (Connection connection = database.openConnection()) {
            long fileId = insertProjectFile(connection, projectId);
            insertSymbol(connection, fileId, "Id", "demo.Id");
            insertRelation(connection, projectId, fileId, "demo.Id", "db.Id");
        }

        SqliteIndexRepository repository = new SqliteIndexRepository(database);
        assertFalse(repository.searchSymbols(projectId, "id", 20).isEmpty());
        assertFalse(repository.searchRelations(projectId, "id", 20).isEmpty());
    }

    // --- Usages d'un symbole de moins de trois points de code : nom exact, sans sous-chaîne ---------

    @Test
    void shortUsageQueryReturnsOnlyTheRelationsOfTheSymbolOfThatName() throws Exception {
        SqliteDatabase database = database("short-usages-exact");
        SqliteIndexRepository repository = new SqliteIndexRepository(database);
        UUID projectId = UUID.randomUUID();
        try (Connection connection = database.openConnection()) {
            long fileId = insertProjectFile(connection, projectId);
            insertSymbol(connection, fileId, "Id", "demo.Id");
            insertSymbol(connection, fileId, "Grid", "demo.Grid");
            insertRelation(connection, projectId, fileId, "demo.Order", "demo.Id");
            insertRelation(connection, projectId, fileId, "demo.OrderId", "demo.Grid");
            insertRelation(connection, projectId, fileId, "demo.Order", "demo.Id#value()");
            insertRelation(connection, projectId, fileId, "demo.Id", "demo.Base");
            insertRelation(connection, projectId, fileId, "demo.Id", "demo.Id");
        }

        List<String> expected = List.of("demo.Id -> demo.Base", "demo.Id -> demo.Id", "demo.Order -> demo.Id");
        assertEquals(expected, usages(repository, projectId, "id", 20));
        assertEquals(expected, usages(repository, projectId, " ID ", 20));
        assertEquals(List.of(), usages(repository, projectId, "xy", 20));
        assertEquals(List.of(), usages(repository, projectId, "i", 20));
        assertEquals(List.of(), usages(repository, projectId, "%", 20));
        assertEquals(List.of(), usages(repository, projectId, "__", 20));
    }

    @Test
    void shortUsageQueryServesEveryHomonymInTheRelationOrder() throws Exception {
        SqliteDatabase database = database("short-usages-homonyms");
        SqliteIndexRepository repository = new SqliteIndexRepository(database);
        UUID projectId = UUID.randomUUID();
        try (Connection connection = database.openConnection()) {
            long fileId = insertProjectFile(connection, projectId);
            insertSymbol(connection, fileId, "Id", "b.Id");
            insertSymbol(connection, fileId, "Id", "a.Id");
            insertRelation(connection, projectId, fileId, "USES", "z.First", "a.Id", "javaparser");
            insertRelation(connection, projectId, fileId, "USES", "y.Second", "b.Id", "scip");
            insertRelation(connection, projectId, fileId, "USES", "y.Second", "b.Id", "javaparser");
            insertRelation(connection, projectId, fileId, "USES", "y.Second", "a.Id", "scip");
            insertRelation(connection, projectId, fileId, "CALLS", "z.Last", "b.Id", "scip");
        }

        assertEquals(List.of(
                        "CALLS z.Last b.Id scip",
                        "USES y.Second a.Id scip",
                        "USES y.Second b.Id javaparser",
                        "USES y.Second b.Id scip",
                        "USES z.First a.Id javaparser"),
                repository.searchRelations(projectId, "Id", 20).stream()
                        .map(relation -> relation.kind() + " " + relation.source() + " " + relation.target()
                                + " " + relation.sourceProvider())
                        .toList());
    }

    @Test
    void usageQueriesSwitchFromExactNameToSubstringAtThreeCodePoints() throws Exception {
        SqliteDatabase database = database("short-usages-length");
        SqliteIndexRepository repository = new SqliteIndexRepository(database);
        UUID projectId = UUID.randomUUID();
        String grin = Character.toString(0x1F600);
        try (Connection connection = database.openConnection()) {
            long fileId = insertProjectFile(connection, projectId);
            insertSymbol(connection, fileId, "a" + grin, "demo.a" + grin);
            insertRelation(connection, projectId, fileId, "demo.Order", "demo.OrderIdx");
            insertRelation(connection, projectId, fileId, "demo.Emoji", "demo.a" + grin);
            insertRelation(connection, projectId, fileId, "demo.Longer", "demo.xa" + grin + "b");
            bumpGeneration(connection, projectId);
        }

        assertEquals(List.of(), usages(repository, projectId, "dx", 20));
        assertEquals(List.of("demo.Order -> demo.OrderIdx"), usages(repository, projectId, "idx", 20));
        // Un caractère hors plan de base compte pour un point de code : deux ici, puis trois.
        assertEquals(List.of("demo.Emoji -> demo.a" + grin), usages(repository, projectId, "a" + grin, 20));
        assertEquals(List.of("demo.Longer -> demo.xa" + grin + "b"),
                usages(repository, projectId, "a" + grin + "b", 20));
    }

    @Test
    void shortUsageQueryStopsAtTheLimitOfTheRelationOrder() throws Exception {
        SqliteDatabase database = database("short-usages-limit");
        SqliteIndexRepository repository = new SqliteIndexRepository(database);
        UUID projectId = UUID.randomUUID();
        try (Connection connection = database.openConnection()) {
            long fileId = insertProjectFile(connection, projectId);
            insertSymbol(connection, fileId, "Id", "demo.Id");
            for (int index = 10; index >= 0; index--) {
                insertRelation(connection, projectId, fileId, "demo.Caller%02d".formatted(index), "demo.Id");
            }
        }

        List<String> ordered = IntStream.rangeClosed(0, 10)
                .mapToObj(index -> "demo.Caller%02d -> demo.Id".formatted(index)).toList();
        assertEquals(ordered.subList(0, 10), usages(repository, projectId, "id", 10));
        assertEquals(ordered, usages(repository, projectId, "id", 11));
    }

    /** Le voisin a deux fichiers sur trois : le premier projet passe par l'index scopé, le voisin par l'index global. */
    @Test
    void shortUsageQueryStaysInItsProjectWithEitherNameIndex() throws Exception {
        SqliteDatabase database = database("short-usages-neighbour");
        SqliteIndexRepository repository = new SqliteIndexRepository(database);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        try (Connection connection = database.openConnection()) {
            long firstFile = insertProjectFile(connection, first);
            long secondFile = insertProjectFile(connection, second);
            insertFile(connection, second, "src/Other.java");
            insertSymbol(connection, firstFile, "Id", "demo.Id");
            insertSymbol(connection, secondFile, "Id", "demo.Id");
            insertRelation(connection, first, firstFile, "demo.First", "demo.Id");
            insertRelation(connection, second, secondFile, "demo.Second", "demo.Id");
            assertFalse(SqliteSymbolSearch.usesGlobalFuzzyPrefilter(connection, first));
            assertTrue(SqliteSymbolSearch.usesGlobalFuzzyPrefilter(connection, second));
        }

        assertEquals(List.of("demo.First -> demo.Id"), usages(repository, first, "id", 20));
        assertEquals(List.of("demo.Second -> demo.Id"), usages(repository, second, "id", 20));
    }

    /** Le plan se lit après ANALYZE sur une base peuplée : c'est là que SQLite parcourt les relations sans CROSS JOIN. */
    @Test
    void shortUsageQueryPlansSeekTheNameThenTheSourceAndTheTarget() throws Exception {
        SqliteDatabase database = database("short-usages-plan");
        UUID projectId = UUID.randomUUID();
        try (Connection connection = database.openConnection(); Statement statement = connection.createStatement()) {
            long fileId = insertProjectFile(connection, projectId);
            connection.setAutoCommit(false);
            for (int index = 0; index < 500; index++) {
                insertSymbol(connection, fileId, "Id", "demo.p" + index + ".Id");
                insertRelation(connection, projectId, fileId, "demo.Caller", "demo.p" + index + ".Id");
            }
            connection.commit();
            connection.setAutoCommit(true);
            statement.execute("ANALYZE");

            assertExactNamePlan(connection, projectId, SqliteSymbolSearch.GLOBAL_LOWER_NAME_INDEX,
                    "SEARCH s USING INDEX idx_symbols_lower_name (<expr>=?)");
            assertExactNamePlan(connection, projectId, SqliteSymbolSearch.FILE_SCOPED_LOWER_NAME_INDEX,
                    "SEARCH s USING INDEX idx_symbols_file_lower_name (file_id=? AND <expr>=?)");
        }
    }

    private static void assertExactNamePlan(
            Connection connection, UUID projectId, String nameIndex, String nameSeek) throws Exception {
        List<String> plan = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(
                "EXPLAIN QUERY PLAN " + SqliteRelationQueries.exactNameSql(nameIndex))) {
            statement.setString(1, projectId.toString());
            statement.setString(2, "id");
            statement.setString(3, projectId.toString());
            statement.setString(4, projectId.toString());
            statement.setInt(5, 20);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    plan.add(resultSet.getString("detail").replace("COVERING ", ""));
                }
            }
        }
        for (String seek : List.of(nameSeek,
                "SEARCH bySource USING INDEX idx_symbol_relations_source (project_id=? AND source_ref=?)",
                "SEARCH byTarget USING INDEX idx_symbol_relations_target (project_id=? AND target_ref=?)",
                "SEARCH r USING INTEGER PRIMARY KEY (rowid=?)")) {
            assertTrue(plan.stream().anyMatch(detail -> detail.contains(seek)), () -> seek + " absent de " + plan);
        }
        assertTrue(plan.stream().noneMatch(detail -> detail.matches("SCAN (s|bySource|byTarget|r)\\b.*")),
                () -> "parcours complet : " + plan);
    }

    private static List<String> usages(SqliteIndexRepository repository, UUID projectId, String symbol, int limit) {
        return repository.searchRelations(projectId, symbol, limit).stream()
                .map(relation -> relation.source() + " -> " + relation.target())
                .toList();
    }

    private SqliteDatabase database(String suffix) throws Exception {
        return new SqliteDatabase(new NexusPaths(temporaryDirectory.resolve(suffix)));
    }

    private long insertProjectFile(Connection connection, UUID projectId) throws Exception {
        try (PreparedStatement project = connection.prepareStatement("""
                INSERT INTO projects(id, name, root_path, source_type, last_indexed_at, index_status)
                VALUES (?, ?, ?, 'LOCAL', ?, 'READY')
                """)) {
            project.setString(1, projectId.toString());
            project.setString(2, "project-" + projectId);
            project.setString(3, temporaryDirectory.resolve("project-" + projectId).toString());
            project.setString(4, Instant.EPOCH.toString());
            project.executeUpdate();
        }
        insertFile(connection, projectId, "src/Test.java");
        try (PreparedStatement select = connection.prepareStatement("""
                SELECT id FROM indexed_files WHERE project_id = ?
                """)) {
            select.setString(1, projectId.toString());
            try (ResultSet resultSet = select.executeQuery()) {
                assertTrue(resultSet.next());
                return resultSet.getLong(1);
            }
        }
    }

    private static void insertFile(Connection connection, UUID projectId, String relativePath) throws Exception {
        try (PreparedStatement file = connection.prepareStatement("""
                INSERT INTO indexed_files(
                    project_id, relative_path, language, size_bytes,
                    content_hash, modified_at, estimated_tokens, category)
                VALUES (?, ?, 'java', 64, 'hash', ?, 16, 'SOURCE')
                """)) {
            file.setString(1, projectId.toString());
            file.setString(2, relativePath);
            file.setString(3, Instant.EPOCH.toString());
            file.executeUpdate();
        }
    }

    private static void insertSymbol(Connection connection, long fileId, String name, String qualifiedName)
            throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO symbols(
                    file_id, kind, name, qualified_name, signature,
                    start_line, end_line, source_provider)
                VALUES (?, 'CLASS', ?, ?, ?, 1, 2, 'javaparser')
                """)) {
            statement.setLong(1, fileId);
            statement.setString(2, name);
            statement.setString(3, qualifiedName);
            statement.setString(4, "class " + name);
            statement.executeUpdate();
        }
    }

    private static void insertRelation(
            Connection connection,
            UUID projectId,
            long fileId,
            String source,
            String target) throws Exception {
        insertRelation(connection, projectId, fileId, "USES", source, target, "javaparser");
    }

    private static void insertRelation(
            Connection connection,
            UUID projectId,
            long fileId,
            String kind,
            String source,
            String target,
            String provider) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO symbol_relations(
                    project_id, file_id, kind, source_ref, target_ref,
                    confidence, source_provider)
                VALUES (?, ?, ?, ?, ?, 1.0, ?)
                """)) {
            statement.setString(1, projectId.toString());
            statement.setLong(2, fileId);
            statement.setString(3, kind);
            statement.setString(4, source);
            statement.setString(5, target);
            statement.setString(6, provider);
            statement.executeUpdate();
        }
    }

    private static void bumpGeneration(Connection connection, UUID projectId) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO project_index_generations(project_id, generation)
                VALUES (?, 1)
                ON CONFLICT(project_id) DO UPDATE SET generation = generation + 1
                """)) {
            statement.setString(1, projectId.toString());
            statement.executeUpdate();
        }
    }

    private static long pendingCount(Connection connection, String table) throws Exception {
        String sql = switch (table) {
            case "symbol_search_pending" -> "SELECT COUNT(*) FROM symbol_search_pending";
            case "relation_search_pending" -> "SELECT COUNT(*) FROM relation_search_pending";
            default -> throw new IllegalArgumentException("Unsupported pending table: " + table);
        };
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            assertTrue(resultSet.next());
            return resultSet.getLong(1);
        }
    }

    private static long matchingCount(Connection connection, String table, String query) throws Exception {
        String sql = switch (table) {
            case "symbol_search_fts" -> "SELECT COUNT(*) FROM symbol_search_fts WHERE symbol_search_fts MATCH ?";
            case "relation_search_fts" -> "SELECT COUNT(*) FROM relation_search_fts WHERE relation_search_fts MATCH ?";
            default -> throw new IllegalArgumentException("Unsupported FTS table: " + table);
        };
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, query);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                return resultSet.getLong(1);
            }
        }
    }

    private static void assertVirtualIndexPlan(
            Connection connection,
            String table,
            String query) throws Exception {
        String sql = switch (table) {
            case "symbol_search_fts" -> """
                    EXPLAIN QUERY PLAN
                    SELECT rowid
                    FROM symbol_search_fts
                    WHERE symbol_search_fts MATCH ?
                    """;
            case "relation_search_fts" -> """
                    EXPLAIN QUERY PLAN
                    SELECT rowid
                    FROM relation_search_fts
                    WHERE relation_search_fts MATCH ?
                    """;
            default -> throw new IllegalArgumentException("Unsupported FTS table: " + table);
        };
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, trigramQuery(query));
            try (ResultSet resultSet = statement.executeQuery()) {
                boolean usesVirtualIndex = false;
                while (resultSet.next()) {
                    String detail = resultSet.getString("detail");
                    usesVirtualIndex |= detail != null && detail.contains("VIRTUAL TABLE INDEX");
                }
                assertTrue(usesVirtualIndex, () -> table + " must use its FTS virtual index");
            }
        }
    }

    private static String trigramQuery(String value) {
        String normalized = value.toLowerCase(Locale.ROOT);
        int[] codePoints = normalized.codePoints().toArray();
        StringBuilder query = new StringBuilder();
        for (int index = 0; index <= codePoints.length - 3; index++) {
            if (!query.isEmpty()) {
                query.append(" AND ");
            }
            String trigram = new String(codePoints, index, 3).replace("\"", "\"\"");
            query.append('\"').append(trigram).append('\"');
        }
        return query.toString();
    }

    private static void assertFuzzyIndexPlan(Connection connection) throws Exception {
        // Le préfiltre est scopé au projet (V015, AUD-PRF-09) : voir SqliteSymbolSearchScopingTest pour le plan complet.
        try (PreparedStatement statement = connection.prepareStatement(
                "EXPLAIN QUERY PLAN " + SqliteSymbolSearch.FUZZY_BATCH_SQL)) {
            statement.setInt(1, 0);
            statement.setString(2, "00000000-0000-0000-0000-000000000000");
            statement.setString(3, "a");
            statement.setInt(4, 2);
            statement.setInt(5, 8);
            statement.setInt(6, 20);
            try (ResultSet resultSet = statement.executeQuery()) {
                boolean usesIndex = false;
                while (resultSet.next()) {
                    String detail = resultSet.getString("detail");
                    usesIndex |= detail != null && detail.contains("idx_symbols_file_fuzzy_prefilter");
                }
                assertTrue(usesIndex, "Fuzzy prefilter must use idx_symbols_file_fuzzy_prefilter");
            }
        }
    }

    private static boolean versionAtLeast(String version, int major, int minor, int patch) {
        String[] parts = version.split("\\.");
        int actualMajor = Integer.parseInt(parts[0]);
        int actualMinor = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
        int actualPatch = parts.length > 2 ? Integer.parseInt(parts[2]) : 0;
        if (actualMajor != major) {
            return actualMajor > major;
        }
        if (actualMinor != minor) {
            return actualMinor > minor;
        }
        return actualPatch >= patch;
    }
}
