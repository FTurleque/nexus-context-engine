package com.nexus.persistence.sqlite;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.nexus.config.NexusPaths;
import com.nexus.ranking.graph.GraphNeighborhoodProjection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Travail de SQLite pour les deux sauts du voisinage d'un contrat très implémenté dont chaque implémentation
 * appelle des membres de la suivante.
 *
 * <p>Le second saut demande toutes les implémentations, comme {@code GraphCandidateEnricher}. Les comptes de
 * pas ne dépendent pas du poste ; {@code scripts/verify-scale-budgets.py} en porte les plafonds.</p>
 */
@EnabledIfSystemProperty(named = "nexus.scale.benchmark.enabled", matches = "true")
class StructuralGraphWorkBenchmarkTest {

    private static final int IMPLEMENTATIONS = 800;
    private static final int CALLS_PER_IMPLEMENTATION = 10;
    private static final String CONTRACT_PATH = "src/Contract.java";
    private static final String CONTRACT_TYPE = "bench.Contract";

    @TempDir
    Path temporaryDirectory;

    @Test
    void countsTheWorkOfBothHopsAroundAWidelyImplementedContract() throws Exception {
        String profile = System.getProperty("nexus.scale.benchmark.profile", "ci").trim().toLowerCase(Locale.ROOT);
        if (!Set.of("ci", "full").contains(profile)) {
            throw new IllegalArgumentException("nexus.scale.benchmark.profile must be ci or full");
        }
        SqliteDatabase database = new SqliteDatabase(new NexusPaths(temporaryDirectory.resolve("graph-work-home")));
        UUID project = UUID.randomUUID();
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("generatedAt", Instant.now().toString());
        report.put("profile", profile);
        report.put("implementations", IMPLEMENTATIONS);
        report.put("calls", IMPLEMENTATIONS * CALLS_PER_IMPLEMENTATION);
        try (Connection connection = database.openConnection()) {
            populate(connection, project.toString());

            Hop first = hop(connection, project, Set.of(CONTRACT_PATH));
            Set<String> implementations = first.neighbors().get(CONTRACT_PATH);
            assertEquals(IMPLEMENTATIONS, implementations.size());
            Hop second = hop(connection, project, implementations);
            assertEquals(IMPLEMENTATIONS, second.neighbors().size());

            report.put("firstHopSteps", first.steps());
            report.put("secondHopSteps", second.steps());
        }
        Path output = Path.of(System.getProperty(
                        "nexus.structural.graph.benchmark.output", "target/structural-graph-work-benchmark.json"))
                .toAbsolutePath()
                .normalize();
        Files.createDirectories(output.getParent());
        new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValue(output.toFile(), report);
        System.out.printf(Locale.ROOT, "NEXUS structural graph work benchmark: %s, output=%s%n", report, output);
    }

    private static Hop hop(Connection connection, UUID project, Set<String> requested) throws SQLException {
        Map<String, Set<String>> neighbors = new LinkedHashMap<>();
        long steps = SqliteVirtualMachineSteps.count(connection, () -> neighbors.putAll(SqliteGraphQueries.projectNeighbors(
                connection, project, requested, GraphNeighborhoodProjection.MAX_NEIGHBOR_EDGES)));
        return new Hop(steps, neighbors);
    }

    private record Hop(long steps, Map<String, Set<String>> neighbors) {
    }

    private static void populate(Connection connection, String project) throws SQLException {
        connection.setAutoCommit(false);
        try (PreparedStatement projects = connection.prepareStatement("""
                     INSERT INTO projects(id, name, root_path, source_type, last_indexed_at, index_status)
                     VALUES (?1, 'graph-work', '/graph-work', 'LOCAL', NULL, 'READY')
                     """);
             PreparedStatement files = connection.prepareStatement("""
                     INSERT INTO indexed_files(
                         id, project_id, relative_path, language, size_bytes,
                         content_hash, modified_at, estimated_tokens, category)
                     VALUES (?, ?, ?, 'java', 1, 'hash', '2026-12-27T00:00:00Z', 1, 'SOURCE')
                     """);
             PreparedStatement symbols = connection.prepareStatement("""
                     INSERT INTO symbols(
                         file_id, kind, name, qualified_name, signature,
                         start_line, end_line, source_provider)
                     VALUES (?, ?, ?, ?, '', 1, 2, 'jdtls')
                     """);
             PreparedStatement relations = connection.prepareStatement("""
                     INSERT INTO symbol_relations(
                         project_id, file_id, kind, source_ref, target_ref, confidence, source_provider)
                     VALUES (?, ?, ?, ?, ?, 1.0, 'jdtls')
                     """)) {
            insert(projects, project);
            insert(files, 1L, project, CONTRACT_PATH);
            insert(symbols, 1L, "INTERFACE", CONTRACT_TYPE, CONTRACT_TYPE);
            for (int index = 0; index < IMPLEMENTATIONS; index++) {
                long file = index + 2L;
                String type = type(index);
                insert(files, file, project, "src/Impl%04d.java".formatted(index));
                insert(symbols, file, "CLASS", type, type);
                insert(relations, project, file, "IMPLEMENTS", type, CONTRACT_TYPE);
                for (String member : members(index)) {
                    insert(symbols, file, "METHOD", member, member);
                }
                for (String target : members((index + 1) % IMPLEMENTATIONS)) {
                    insert(relations, project, file, "CALLS", type, target);
                }
            }
            connection.commit();
        }
        connection.setAutoCommit(true);
    }

    private static String type(int index) {
        return "bench.Impl%04d".formatted(index);
    }

    private static List<String> members(int index) {
        return IntStream.range(0, CALLS_PER_IMPLEMENTATION)
                .mapToObj(member -> type(index) + "#run" + member + "()")
                .toList();
    }

    private static void insert(PreparedStatement statement, Object... values) throws SQLException {
        for (int index = 0; index < values.length; index++) {
            statement.setObject(index + 1, values[index]);
        }
        statement.executeUpdate();
    }
}
