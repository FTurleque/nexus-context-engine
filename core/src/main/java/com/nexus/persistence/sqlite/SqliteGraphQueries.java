package com.nexus.persistence.sqlite;

import com.nexus.index.RelationKind;
import com.nexus.config.ResultLimitPolicy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.nexus.persistence.sqlite.SqliteIndexRows.*;
import static com.nexus.persistence.sqlite.SqliteIndexSql.*;

/** Capacité interne de persistance ; partage les sessions et transactions de SqliteDatabase. */
final class SqliteGraphQueries {

    /** Liste fermée des genres de relation qui créent une arête du graphe (BE-0098). */
    static final List<RelationKind> GRAPH_RELATION_KINDS = List.of(
            RelationKind.IMPORTS, RelationKind.EXTENDS, RelationKind.IMPLEMENTS, RelationKind.CALLS);
    /** Genres structurels du graphe, dans l'ordre de service : les imports ont leurs propres requêtes. */
    private static final List<RelationKind> STRUCTURAL_RELATION_KINDS = GRAPH_RELATION_KINDS.stream()
            .filter(kind -> kind != RelationKind.IMPORTS)
            .toList();
    /** Mêmes genres, en tableau JSON. */
    static final String STRUCTURAL_KINDS = serializePaths(STRUCTURAL_RELATION_KINDS.stream()
            .map(RelationKind::name)
            .toList());

    private static final String SEED_PATH_COLUMN = "seed_path";
    private static final int MIN_OUTGOING_SCAN_PAGE_SIZE = 64;
    private static final int OUTGOING_SCAN_PAGE_SIZE = ResultLimitPolicy.MAX_INTERNAL_RETRIEVAL_LIMIT;

    // Keyset pagination: each page starts strictly after the last (source_ref, target_ref)
    // pair read. DISTINCT makes the pairs unique, so no row is skipped or repeated.
    // A null ?4 marks the first page.
    static final String OUTGOING_GRAPH_SQL = """
            WITH requested(path) AS (
                SELECT value FROM json_each(?1)
            )
            SELECT DISTINCT r.source_ref AS seed_path, r.target_ref
            FROM requested q
            CROSS JOIN symbol_relations r
            WHERE r.project_id = ?2 AND r.kind = ?3 AND r.source_ref = q.path
              AND (?4 IS NULL OR (r.source_ref, r.target_ref) > (?4, ?5))
            ORDER BY r.source_ref, r.target_ref
            LIMIT ?6
            """;

    static final String TARGET_TYPE_OWNERS_SQL = """
            WITH requested(qualified_name) AS (
                SELECT value FROM json_each(?)
            )
            SELECT s.qualified_name, MIN(f.relative_path) AS relative_path
            FROM requested q
            CROSS JOIN symbols s
            CROSS JOIN indexed_files f
            WHERE s.qualified_name = q.qualified_name AND f.id = s.file_id
              AND f.project_id = ?
              AND s.kind IN ('CLASS', 'INTERFACE', 'RECORD', 'ENUM', 'ANNOTATION', 'TYPE')
            GROUP BY s.qualified_name
            ORDER BY s.qualified_name
            """;

    // Equality and prefix lookups are separated so SQLite can constrain target_ref
    // through idx_symbol_relations_project_kind_target in both branches.
    static final String INCOMING_GRAPH_SQL = """
            WITH requested(path) AS (
                SELECT value FROM json_each(?1)
            ),
            requested_types AS MATERIALIZED (
                SELECT DISTINCT s.qualified_name, f.relative_path
                FROM requested q
                CROSS JOIN indexed_files f
                CROSS JOIN symbols s
                WHERE f.project_id = ?2 AND f.relative_path = q.path
                  AND s.file_id = f.id
                  AND s.kind IN ('CLASS', 'INTERFACE', 'RECORD', 'ENUM', 'ANNOTATION', 'TYPE')
            ),
            incoming(seed_path, neighbor_path) AS (
                SELECT rt.relative_path, r.source_ref
                FROM requested_types rt
                CROSS JOIN symbol_relations r INDEXED BY idx_symbol_relations_project_kind_target
                WHERE r.project_id = ?3 AND r.kind = ?4
                  AND r.target_ref = rt.qualified_name
                  AND r.source_ref <> rt.relative_path
                UNION
                SELECT rt.relative_path, r.source_ref
                FROM requested_types rt
                CROSS JOIN symbol_relations r INDEXED BY idx_symbol_relations_project_kind_target
                WHERE r.project_id = ?3 AND r.kind = ?4
                  AND r.target_ref >= rt.qualified_name || '.'
                  AND r.target_ref < rt.qualified_name || '/'
                  AND r.source_ref <> rt.relative_path
            )
            SELECT seed_path, neighbor_path
            FROM incoming
            ORDER BY seed_path, neighbor_path
            LIMIT ?5
            """;

    // One file and one kind at a time, read to the end by a single cursor: a query restarted for each page
    // would read and sort the relations of the file again. The bearer is file_id: source_ref is a symbol
    // name for these relations. A target that the bearer defines itself is an internal relation, dropped
    // here so that it never resolves to a homonym elsewhere. Those own names are read once per query: a
    // correlated lookup would read every homonym per relation.
    static final String STRUCTURAL_OUTGOING_SQL = """
            SELECT DISTINCT r.target_ref
            FROM indexed_files f
            CROSS JOIN symbol_relations r INDEXED BY idx_symbol_relations_file_provider
            WHERE f.project_id = ?1 AND f.relative_path = ?2
              AND r.file_id = f.id AND r.kind = ?3
              AND r.project_id = ?1
              AND r.target_ref NOT IN (
                  SELECT own.qualified_name
                  FROM indexed_files bearer
                  CROSS JOIN symbols own
                  WHERE bearer.project_id = ?1 AND bearer.relative_path = ?2
                    AND own.file_id = bearer.id)
            ORDER BY r.target_ref
            """;

    static final String TARGET_SYMBOL_OWNERS_SQL = """
            WITH requested(qualified_name) AS (
                SELECT value FROM json_each(?)
            )
            SELECT s.qualified_name, MIN(f.relative_path) AS relative_path
            FROM requested q
            CROSS JOIN symbols s
            CROSS JOIN indexed_files f
            WHERE s.qualified_name = q.qualified_name AND f.id = s.file_id
              AND f.project_id = ?
            GROUP BY s.qualified_name
            ORDER BY s.qualified_name
            """;

    // Same split between equality and prefix lookups as INCOMING_GRAPH_SQL. A call may target a
    // member that no provider defined as a symbol: '.' and '#' prefixes attach it to its type.
    // The definitions of the reached targets are read once, whatever the number of relations, then sought by
    // both columns: NOT IN on a row value would read the whole list for each relation.
    static final String STRUCTURAL_INCOMING_SQL = """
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
            ),
            own_targets(file_id, qualified_name) AS MATERIALIZED (
                SELECT own.file_id, own.qualified_name
                FROM (SELECT DISTINCT target_ref FROM incoming) t
                CROSS JOIN symbols own INDEXED BY idx_symbols_qualified_name
                WHERE own.qualified_name = t.target_ref
            )
            SELECT DISTINCT i.seed_path, bearer.relative_path AS neighbor_path
            FROM incoming i
            CROSS JOIN indexed_files bearer
            WHERE bearer.id = i.bearer_id AND bearer.project_id = ?2
              AND NOT EXISTS (
                  SELECT 1 FROM own_targets o
                  WHERE o.file_id = i.bearer_id AND o.qualified_name = i.target_ref)
            ORDER BY i.seed_path, bearer.relative_path
            LIMIT ?4
            """;

    private final SqliteDatabase database;

    SqliteGraphQueries(SqliteDatabase database) {
        this.database = database;
    }

    Map<String, Set<String>> findGraphNeighbors(
            UUID projectId,
            Set<String> relativePaths,
            int maxEdges) {
        Objects.requireNonNull(relativePaths, "relativePaths");
        relativePaths.forEach(path -> Objects.requireNonNull(path, "relativePaths must not contain null"));
        ResultLimitPolicy.validateInternalRetrieval(maxEdges);
        if (relativePaths.isEmpty()) {
            return Map.of();
        }

        try (Connection connection = database.openConnection()) {
            return projectNeighbors(connection, projectId, relativePaths, maxEdges);
        } catch (SQLException exception) {
            throw persistence("Impossible de projeter le voisinage graphe du projet " + projectId, exception);
        }
    }

    static Map<String, Set<String>> projectNeighbors(
            Connection connection,
            UUID projectId,
            Set<String> relativePaths,
            int maxEdges) throws SQLException {
        List<String> sortedPaths = relativePaths.stream().sorted().toList();
        String requestedPaths = serializePaths(sortedPaths);
        Map<String, Set<String>> neighbors = new LinkedHashMap<>();
        int projectedEdges = projectOutgoingNeighbors(
                connection,
                projectId,
                requestedPaths,
                maxEdges,
                neighbors);
        projectedEdges += projectIncomingNeighbors(
                connection,
                projectId,
                requestedPaths,
                maxEdges - projectedEdges,
                neighbors);
        projectedEdges += projectStructuralOutgoingNeighbors(
                connection,
                projectId,
                sortedPaths,
                maxEdges - projectedEdges,
                neighbors);
        projectStructuralIncomingNeighbors(
                connection,
                projectId,
                requestedPaths,
                projectedEdges,
                maxEdges,
                neighbors);
        return immutableNeighbors(neighbors);
    }

    private static int projectOutgoingNeighbors(
            Connection connection,
            UUID projectId,
            String requestedPaths,
            int maxEdges,
            Map<String, Set<String>> neighbors) throws SQLException {
        int pageSize = Math.min(OUTGOING_SCAN_PAGE_SIZE, Math.max(MIN_OUTGOING_SCAN_PAGE_SIZE, maxEdges));
        GraphImportTarget lastRead = null;
        int projectedEdges = 0;
        boolean exhausted = false;

        while (projectedEdges < maxEdges && !exhausted) {
            List<GraphImportTarget> relations = loadOutgoingRelations(
                    connection,
                    projectId,
                    requestedPaths,
                    pageSize,
                    lastRead);
            exhausted = relations.size() < pageSize;
            if (!relations.isEmpty()) {
                lastRead = relations.get(relations.size() - 1);
            }
            projectedEdges += projectResolvedOutgoingRelations(
                    connection,
                    projectId,
                    relations,
                    maxEdges - projectedEdges,
                    neighbors);
        }
        return projectedEdges;
    }

    private static List<GraphImportTarget> loadOutgoingRelations(
            Connection connection,
            UUID projectId,
            String requestedPaths,
            int pageSize,
            GraphImportTarget after) throws SQLException {
        List<GraphImportTarget> relations = new ArrayList<>();
        try (PreparedStatement outgoing = connection.prepareStatement(OUTGOING_GRAPH_SQL)) {
            outgoing.setString(1, requestedPaths);
            outgoing.setString(2, projectId.toString());
            outgoing.setString(3, RelationKind.IMPORTS.name());
            outgoing.setString(4, after == null ? null : after.seedPath());
            outgoing.setString(5, after == null ? null : after.targetRef());
            outgoing.setInt(6, pageSize);
            try (ResultSet resultSet = outgoing.executeQuery()) {
                while (resultSet.next()) {
                    relations.add(new GraphImportTarget(
                            resultSet.getString(SEED_PATH_COLUMN),
                            resultSet.getString("target_ref")));
                }
            }
        }
        return List.copyOf(relations);
    }

    private static int projectResolvedOutgoingRelations(
            Connection connection,
            UUID projectId,
            List<GraphImportTarget> relations,
            int edgeBudget,
            Map<String, Set<String>> neighbors) throws SQLException {
        Map<String, String> typeOwners = findTypeOwners(
                connection,
                projectId,
                collectTypeOwnerCandidates(relations));
        int projectedEdges = 0;
        for (GraphImportTarget relation : relations) {
            if (projectedEdges < edgeBudget) {
                String neighborPath = resolveTypeOwner(typeOwners, relation.targetRef());
                if (addGraphNeighbor(neighbors, relation.seedPath(), neighborPath)) {
                    projectedEdges++;
                }
            }
        }
        return projectedEdges;
    }

    private static int projectIncomingNeighbors(
            Connection connection,
            UUID projectId,
            String requestedPaths,
            int edgeBudget,
            Map<String, Set<String>> neighbors) throws SQLException {
        if (edgeBudget <= 0) {
            return 0;
        }

        int projectedEdges = 0;
        try (PreparedStatement incoming = connection.prepareStatement(INCOMING_GRAPH_SQL)) {
            incoming.setString(1, requestedPaths);
            incoming.setString(2, projectId.toString());
            incoming.setString(3, projectId.toString());
            incoming.setString(4, RelationKind.IMPORTS.name());
            incoming.setInt(5, edgeBudget);
            try (ResultSet resultSet = incoming.executeQuery()) {
                while (resultSet.next() && projectedEdges < edgeBudget) {
                    if (addGraphNeighbor(
                            neighbors,
                            resultSet.getString(SEED_PATH_COLUMN),
                            resultSet.getString("neighbor_path"))) {
                        projectedEdges++;
                    }
                }
            }
        }
        return projectedEdges;
    }

    /**
     * Lit les relations structurelles des fichiers demandés au fil du curseur et les résout par pages de
     * taille fixe ; une page réduite au reste de la borne multiplierait les résolutions.
     */
    private static int projectStructuralOutgoingNeighbors(
            Connection connection,
            UUID projectId,
            List<String> sortedPaths,
            int edgeBudget,
            Map<String, Set<String>> neighbors) throws SQLException {
        if (edgeBudget <= 0) {
            return 0;
        }
        OutgoingProjection projection = new OutgoingProjection(connection, projectId, edgeBudget, neighbors);
        try (PreparedStatement outgoing = connection.prepareStatement(STRUCTURAL_OUTGOING_SQL)) {
            outgoing.setString(1, projectId.toString());
            for (String seedPath : sortedPaths) {
                outgoing.setString(2, seedPath);
                for (RelationKind kind : STRUCTURAL_RELATION_KINDS) {
                    outgoing.setString(3, kind.name());
                    projection.readAll(outgoing, seedPath, kind);
                }
            }
        }
        projection.resolvePage();
        return projection.projectedEdges;
    }

    /** Résout les relations lues par pages de taille fixe et cesse de lire une fois la borne d'arêtes atteinte. */
    private static final class OutgoingProjection {
        private final Connection connection;
        private final UUID projectId;
        private final int edgeBudget;
        private final Map<String, Set<String>> neighbors;
        private final List<StructuralTarget> page = new ArrayList<>();
        private int projectedEdges;

        private OutgoingProjection(
                Connection connection, UUID projectId, int edgeBudget, Map<String, Set<String>> neighbors) {
            this.connection = connection;
            this.projectId = projectId;
            this.edgeBudget = edgeBudget;
            this.neighbors = neighbors;
        }

        private void readAll(PreparedStatement outgoing, String seedPath, RelationKind kind) throws SQLException {
            if (projectedEdges == edgeBudget) {
                return;
            }
            try (ResultSet resultSet = outgoing.executeQuery()) {
                while (projectedEdges < edgeBudget && resultSet.next()) {
                    page.add(new StructuralTarget(seedPath, resultSet.getString("target_ref"), kind));
                    if (page.size() == OUTGOING_SCAN_PAGE_SIZE) {
                        resolvePage();
                    }
                }
            }
        }

        private void resolvePage() throws SQLException {
            projectedEdges += addEdges(
                    neighbors, resolveStructuralTargets(connection, projectId, page), edgeBudget - projectedEdges);
            page.clear();
        }
    }

    /** Une cible sans fichier dans le projet est écartée : elle ne consomme pas la borne. */
    private static List<GraphEdge> resolveStructuralTargets(
            Connection connection,
            UUID projectId,
            List<StructuralTarget> targets) throws SQLException {
        Set<String> targetRefs = new LinkedHashSet<>();
        targets.forEach(target -> targetRefs.add(target.targetRef()));
        Map<String, String> symbolOwners = findOwners(
                connection, TARGET_SYMBOL_OWNERS_SQL, projectId, targetRefs);

        List<GraphImportTarget> unresolvedCalls = targets.stream()
                .filter(target -> target.kind() == RelationKind.CALLS)
                .filter(target -> !symbolOwners.containsKey(target.targetRef()))
                .map(target -> new GraphImportTarget(target.seedPath(), memberOwner(target.targetRef())))
                .toList();
        Map<String, String> typeOwners = findTypeOwners(
                connection, projectId, collectTypeOwnerCandidates(unresolvedCalls));

        List<GraphEdge> edges = new ArrayList<>();
        for (StructuralTarget target : targets) {
            String owner = symbolOwners.get(target.targetRef());
            if (owner == null && target.kind() == RelationKind.CALLS) {
                owner = resolveTypeOwner(typeOwners, memberOwner(target.targetRef()));
            }
            if (owner != null) {
                edges.add(new GraphEdge(target.seedPath(), owner));
            }
        }
        return edges;
    }

    /** Partie d'une référence de membre qui nomme son type : {@code demo.Type#run(int)} donne {@code demo.Type}. */
    private static String memberOwner(String targetRef) {
        int separator = targetRef.indexOf('#');
        return separator < 0 ? targetRef : targetRef.substring(0, separator);
    }

    /**
     * Une arête déjà fondée revient ici sans consommer la borne. Il y en a au plus {@code projectedEdges} :
     * une lecture limitée à {@code maxEdges} suffit donc à remplir la borne, sans page suivante.
     */
    private static void projectStructuralIncomingNeighbors(
            Connection connection,
            UUID projectId,
            String requestedPaths,
            int projectedEdges,
            int maxEdges,
            Map<String, Set<String>> neighbors) throws SQLException {
        if (projectedEdges >= maxEdges) {
            return;
        }
        List<GraphEdge> edges = new ArrayList<>();
        try (PreparedStatement incoming = connection.prepareStatement(STRUCTURAL_INCOMING_SQL)) {
            incoming.setString(1, requestedPaths);
            incoming.setString(2, projectId.toString());
            incoming.setString(3, STRUCTURAL_KINDS);
            incoming.setInt(4, maxEdges);
            try (ResultSet resultSet = incoming.executeQuery()) {
                while (resultSet.next()) {
                    edges.add(new GraphEdge(
                            resultSet.getString(SEED_PATH_COLUMN),
                            resultSet.getString("neighbor_path")));
                }
            }
        }
        addEdges(neighbors, edges, maxEdges - projectedEdges);
    }

    /** Ajoute les arêtes dans l'ordre reçu, sous la borne ; rend le nombre d'arêtes nouvelles. */
    private static int addEdges(Map<String, Set<String>> neighbors, List<GraphEdge> edges, int edgeBudget) {
        int added = 0;
        for (GraphEdge edge : edges) {
            if (added == edgeBudget) {
                break;
            }
            if (addGraphNeighbor(neighbors, edge.seedPath(), edge.neighborPath())) {
                added++;
            }
        }
        return added;
    }

    private static Map<String, Set<String>> immutableNeighbors(Map<String, Set<String>> neighbors) {
        Map<String, Set<String>> immutable = new LinkedHashMap<>();
        neighbors.forEach((path, values) -> immutable.put(path, Set.copyOf(values)));
        return Map.copyOf(immutable);
    }

    static Map<String, String> findTypeOwners(
            Connection connection,
            UUID projectId,
            Set<String> qualifiedNames) throws SQLException {
        return findOwners(connection, TARGET_TYPE_OWNERS_SQL, projectId, qualifiedNames);
    }

    private static Map<String, String> findOwners(
            Connection connection,
            String ownersSql,
            UUID projectId,
            Set<String> qualifiedNames) throws SQLException {
        if (qualifiedNames.isEmpty()) {
            return Map.of();
        }
        try (PreparedStatement statement = connection.prepareStatement(ownersSql)) {
            statement.setString(1, serializePaths(qualifiedNames.stream().sorted().toList()));
            statement.setString(2, projectId.toString());
            try (ResultSet resultSet = statement.executeQuery()) {
                Map<String, String> owners = new LinkedHashMap<>();
                while (resultSet.next()) {
                    owners.put(resultSet.getString(QUALIFIED_NAME_COLUMN), resultSet.getString(RELATIVE_PATH_COLUMN));
                }
                return Map.copyOf(owners);
            }
        }
    }

    static Set<String> collectTypeOwnerCandidates(List<GraphImportTarget> relations) {
        Set<String> candidates = new LinkedHashSet<>();
        for (GraphImportTarget relation : relations) {
            String candidate = relation.targetRef();
            while (candidate != null && !candidate.isBlank()) {
                candidates.add(candidate);
                int separator = candidate.lastIndexOf('.');
                if (separator < 0) {
                    break;
                }
                candidate = candidate.substring(0, separator);
            }
        }
        return candidates;
    }

    static String resolveTypeOwner(Map<String, String> typeOwners, String targetRef) {
        if (targetRef == null || targetRef.isBlank()) {
            return null;
        }
        String candidate = targetRef;
        while (true) {
            String owner = typeOwners.get(candidate);
            if (owner != null) {
                return owner;
            }
            int separator = candidate.lastIndexOf('.');
            if (separator < 0) {
                return null;
            }
            candidate = candidate.substring(0, separator);
        }
    }

    static boolean addGraphNeighbor(
            Map<String, Set<String>> neighbors,
            String seedPath,
            String neighborPath) {
        if (neighborPath == null || neighborPath.equals(seedPath)) {
            return false;
        }
        return neighbors.computeIfAbsent(seedPath, ignored -> new LinkedHashSet<>()).add(neighborPath);
    }

    record GraphImportTarget(String seedPath, String targetRef) {
    }

    private record StructuralTarget(String seedPath, String targetRef, RelationKind kind) {
    }

    private record GraphEdge(String seedPath, String neighborPath) {
    }
}
