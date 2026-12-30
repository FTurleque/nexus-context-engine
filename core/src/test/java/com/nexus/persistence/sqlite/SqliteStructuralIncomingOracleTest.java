package com.nexus.persistence.sqlite;

import com.nexus.config.NexusPaths;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * La requête entrante rend la même liste, dans le même ordre, que {@link #REFERENCE_SQL}, forme directe de la
 * même règle : une relation est écartée quand son fichier porteur définit lui-même la cible.
 */
class SqliteStructuralIncomingOracleTest {

    private static final int DATABASES = 300;
    private static final int FILES = 6;
    private static final int[] LIMITS = {1, 2, 1_000};
    /** Homonymes, préfixes de membre, et noms qu'une clé faite d'une concaténation confondrait. */
    private static final List<String> NAMES = List.of(
            "a.Type", "a.Type.run", "a.Type#run()", "a.Type#run(int, long)", "a.Type$Inner", "a.TypeFactory",
            "a.Type nom", "1 a.Type", "é.Été", "é.Été#lancer()", "é.Été.lancer", "b.Autre", "b.Autre#run()", "externe.Absent#x()");
    private static final List<String> SYMBOL_KINDS = List.of("CLASS", "INTERFACE", "METHOD", "FIELD");
    private static final List<String> RELATION_KINDS = List.of("CALLS", "CALLS", "EXTENDS", "IMPLEMENTS", "IMPORTS");

    private static final String REFERENCE_SQL = """
            WITH requested(path) AS (
                SELECT value FROM json_each(?1)
            ),
            kinds(kind) AS (
                SELECT value FROM json_each(?3)
            ),
            requested_symbols AS MATERIALIZED (
                SELECT DISTINCT s.qualified_name, f.relative_path, f.id AS file_id,
                       s.kind IN ('CLASS', 'INTERFACE', 'RECORD', 'ENUM', 'ANNOTATION', 'TYPE') AS is_type
                FROM requested q
                CROSS JOIN indexed_files f
                CROSS JOIN symbols s
                WHERE f.project_id = ?2 AND f.relative_path = q.path
                  AND s.file_id = f.id
            ),
            incoming(seed_path, bearer_id, target_ref) AS MATERIALIZED (
                SELECT rs.relative_path, r.file_id, r.target_ref
                FROM requested_symbols rs
                CROSS JOIN kinds k
                CROSS JOIN symbol_relations r INDEXED BY idx_symbol_relations_project_kind_target
                WHERE r.project_id = ?2 AND r.kind = k.kind
                  AND r.target_ref = rs.qualified_name
                  AND r.file_id <> rs.file_id
                UNION ALL
                SELECT rs.relative_path, r.file_id, r.target_ref
                FROM requested_symbols rs
                CROSS JOIN kinds k
                CROSS JOIN symbol_relations r INDEXED BY idx_symbol_relations_project_kind_target
                WHERE rs.is_type AND k.kind = 'CALLS'
                  AND r.project_id = ?2 AND r.kind = k.kind
                  AND r.target_ref >= rs.qualified_name || '.'
                  AND r.target_ref < rs.qualified_name || '/'
                  AND r.file_id <> rs.file_id
                UNION ALL
                SELECT rs.relative_path, r.file_id, r.target_ref
                FROM requested_symbols rs
                CROSS JOIN kinds k
                CROSS JOIN symbol_relations r INDEXED BY idx_symbol_relations_project_kind_target
                WHERE rs.is_type AND k.kind = 'CALLS'
                  AND r.project_id = ?2 AND r.kind = k.kind
                  AND r.target_ref >= rs.qualified_name || '#'
                  AND r.target_ref < rs.qualified_name || '$'
                  AND r.file_id <> rs.file_id
            )
            SELECT DISTINCT i.seed_path, bearer.relative_path AS neighbor_path
            FROM incoming i
            CROSS JOIN indexed_files bearer
            WHERE bearer.id = i.bearer_id AND bearer.project_id = ?2
              AND (i.bearer_id, i.target_ref) NOT IN (
                  SELECT own.file_id, own.qualified_name
                  FROM (SELECT DISTINCT target_ref FROM incoming) t
                  CROSS JOIN symbols own INDEXED BY idx_symbols_qualified_name
                  WHERE own.qualified_name = t.target_ref)
            ORDER BY i.seed_path, bearer.relative_path
            LIMIT ?4
            """;

    /** La requête de référence sans sa clause d'exclusion : ce que l'exclusion retire se voit à l'écart. */
    private static final String WITHOUT_EXCLUSION_SQL = withoutExclusion();

    private static String withoutExclusion() {
        String last = "own.qualified_name = t.target_ref)";
        int start = REFERENCE_SQL.indexOf("AND (i.bearer_id, i.target_ref) NOT IN (");
        int end = REFERENCE_SQL.indexOf(last, start) + last.length();
        return REFERENCE_SQL.substring(0, start) + REFERENCE_SQL.substring(end);
    }

    @TempDir
    Path tempDir;

    @Test
    void generatedGraphsGiveTheSameOrderedEdges() throws Exception {
        assertFalse(WITHOUT_EXCLUSION_SQL.contains("NOT IN"), WITHOUT_EXCLUSION_SQL);
        Random random = new Random(20_261_227L);
        int nonEmpty = 0;
        int excluded = 0;
        SqliteDatabase database = new SqliteDatabase(new NexusPaths(tempDir.resolve("oracle-home")));
        try (Connection connection = database.openConnection()) {
            connection.setAutoCommit(false);
            for (int index = 0; index < DATABASES; index++) {
                String project = "project-" + index;
                String description = insertGraph(connection, project, random);
                String requested = requestedPaths(random);
                for (int limit : LIMITS) {
                    List<String> expected = edges(connection, REFERENCE_SQL, requested, project, limit);
                    assertEquals(expected,
                            edges(connection, SqliteGraphQueries.STRUCTURAL_INCOMING_SQL, requested, project, limit),
                            () -> "borne " + limit + ", demandés " + requested + "\n" + description);
                    nonEmpty += expected.isEmpty() ? 0 : 1;
                    excluded += expected.equals(
                            edges(connection, WITHOUT_EXCLUSION_SQL, requested, project, limit)) ? 0 : 1;
                }
            }
        }
        assertTrue(nonEmpty > DATABASES, "trop peu de cas non vides : " + nonEmpty);
        assertTrue(excluded > DATABASES / 10, "trop peu de cas où l'exclusion change le résultat : " + excluded);
    }

    /** Fichiers, symboles et relations tirés au sort ; rend leur description pour rejouer un écart. */
    private static String insertGraph(Connection connection, String project, Random random) throws SQLException {
        update(connection, """
                INSERT INTO projects(id, name, root_path, source_type, last_indexed_at, index_status)
                VALUES (?1, 'oracle', ?1, 'LOCAL', NULL, 'READY')
                """, project);
        StringBuilder description = new StringBuilder();
        List<Long> files = new ArrayList<>();
        for (int file = 0; file < FILES; file++) {
            update(connection, """
                    INSERT INTO indexed_files(
                        project_id, relative_path, language, size_bytes,
                        content_hash, modified_at, estimated_tokens, category)
                    VALUES (?, ?, 'java', 1, 'hash', '2026-12-27T00:00:00Z', 1, 'SOURCE')
                    """, project, path(file));
            files.add(lastRowId(connection));
        }
        int symbols = 2 + random.nextInt(14);
        for (int symbol = 0; symbol < symbols; symbol++) {
            int file = random.nextInt(FILES);
            String kind = pick(SYMBOL_KINDS, random);
            String name = pick(NAMES, random);
            update(connection, """
                    INSERT INTO symbols(
                        file_id, kind, name, qualified_name, signature,
                        start_line, end_line, source_provider)
                    VALUES (?, ?, ?, ?, '', 1, 2, 'jdtls')
                    """, files.get(file), kind, name, name);
            description.append(path(file)).append(" définit ").append(kind).append(' ').append(name).append('\n');
        }
        int relations = 2 + random.nextInt(20);
        for (int relation = 0; relation < relations; relation++) {
            int file = random.nextInt(FILES);
            String kind = pick(RELATION_KINDS, random);
            String target = pick(NAMES, random);
            update(connection, """
                    INSERT INTO symbol_relations(
                        project_id, file_id, kind, source_ref, target_ref, confidence, source_provider)
                    VALUES (?, ?, ?, ?, ?, 1.0, 'jdtls')
                    """, project, files.get(file), kind, "source" + relation, target);
            description.append(path(file)).append(' ').append(kind).append(' ').append(target).append('\n');
        }
        return description.toString();
    }

    private static String requestedPaths(Random random) {
        List<String> paths = new ArrayList<>();
        for (int file = 0; file < FILES; file++) {
            if (paths.isEmpty() || random.nextBoolean()) {
                paths.add(path(file));
            }
        }
        return paths.stream().collect(Collectors.joining("\",\"", "[\"", "\"]"));
    }

    private static List<String> edges(Connection connection, String sql, String requested, String project, int limit)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, requested);
            statement.setString(2, project);
            statement.setString(3, SqliteGraphQueries.STRUCTURAL_KINDS);
            statement.setInt(4, limit);
            try (ResultSet rows = statement.executeQuery()) {
                List<String> edges = new ArrayList<>();
                while (rows.next()) {
                    edges.add(rows.getString("seed_path") + " <- " + rows.getString("neighbor_path"));
                }
                return edges;
            }
        }
    }

    private static long lastRowId(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT last_insert_rowid()")) {
            rows.next();
            return rows.getLong(1);
        }
    }

    private static void update(Connection connection, String sql, Object... parameters) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < parameters.length; index++) {
                statement.setObject(index + 1, parameters[index]);
            }
            statement.executeUpdate();
        }
    }

    private static String pick(List<String> values, Random random) {
        return values.get(random.nextInt(values.size()));
    }

    private static String path(int file) {
        return "src/File" + file + ".java";
    }
}
