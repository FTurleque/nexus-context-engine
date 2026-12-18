package com.nexus.persistence.sqlite;

import com.nexus.index.CodeSymbol;
import com.nexus.index.IndexedSymbol;
import com.nexus.config.ResultLimitPolicy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.nexus.persistence.sqlite.SqliteIndexSql.*;
import static com.nexus.persistence.sqlite.SqliteIndexRows.*;

/**
 * Capacité interne de persistance ; partage les sessions et transactions de SqliteDatabase.
 *
 * <p>La recherche de symboles est scopée au projet ciblé (AUD-PRF-09) : pour un projet minoritaire dans la
 * base, le préfiltre approché part des fichiers du projet puis sonde {@code idx_symbols_file_fuzzy_prefilter}
 * (V015), donc son coût ne dépend pas des autres projets ; pour un projet qui tient au moins la moitié des
 * fichiers, il parcourt l'intervalle de l'index global {@code idx_symbols_fuzzy_prefilter} (V017,
 * AUD-PRF-29). Les termes d'une requête sont interrogés en lot : le nombre de requêtes
 * SQL ne dépend pas du nombre de termes, chaque terme étant borné par son propre {@code LIMIT} dans une
 * requête composée.</p>
 *
 * <p>Une requête de moins de trois points de code ne cherche que l'égalité puis le préfixe du nom en
 * minuscules (AUD-PRF-01, V024) : par intervalle de {@code idx_symbols_lower_name} (projet qui tient au
 * moins la moitié des fichiers) ou de {@code idx_symbols_file_lower_name} (projet minoritaire), ou, quand
 * les candidats dépassent {@link SqliteIndexSql#FUZZY_SMALL_CANDIDATE_THRESHOLD}, par le parcours ordonné de
 * {@code idx_symbols_qualified_name} qui s'arrête à la limite. Aucune sous-chaîne n'est cherchée.</p>
 */
final class SqliteSymbolSearch {
    /** Marge sur les 8 termes de SymbolSearchStrategy plus la requête entière. */
    static final int MAX_QUERIES_PER_BATCH = 16;

    private final SqliteDatabase database;
    SqliteSymbolSearch(SqliteDatabase database) { this.database = database; }

    List<IndexedSymbol> searchSymbols(UUID projectId, String query, int limit) {
        Objects.requireNonNull(query, "query");
        return searchSymbols(projectId, List.of(query), limit);
    }

    /**
     * Résultat de chaque requête, dans l'ordre des requêtes distinctes, chacune limitée à {@code limit} :
     * identique à la concaténation de {@link #searchSymbols(UUID, String, int)} par requête.
     */
    List<IndexedSymbol> searchSymbols(UUID projectId, List<String> queries, int limit) {
        Objects.requireNonNull(projectId, "projectId");
        LinkedHashSet<String> normalizedQueries = normalize(queries, limit);
        if (normalizedQueries.isEmpty()) {
            return List.of();
        }
        // Toutes les requêtes du lot appartiennent à la même opération de lecture : une seule connexion.
        try (Connection connection = database.openConnection()) {
            return searchNormalized(connection, projectId, normalizedQueries, limit);
        } catch (SQLException exception) {
            throw persistence("Impossible de rechercher les symboles du projet " + projectId, exception);
        }
    }

    /** Variante sur une connexion fournie par l'appelant, pour mesurer les requêtes SQL émises. */
    static List<IndexedSymbol> searchSymbols(
            Connection connection, UUID projectId, List<String> queries, int limit) throws SQLException {
        Objects.requireNonNull(projectId, "projectId");
        LinkedHashSet<String> normalizedQueries = normalize(queries, limit);
        return normalizedQueries.isEmpty()
                ? List.of() : searchNormalized(connection, projectId, normalizedQueries, limit);
    }

    private static LinkedHashSet<String> normalize(List<String> queries, int limit) {
        Objects.requireNonNull(queries, "queries");
        ResultLimitPolicy.validateInternalRetrieval(limit);
        LinkedHashSet<String> normalizedQueries = new LinkedHashSet<>();
        for (String query : queries) {
            Objects.requireNonNull(query, "query");
            if (query.isBlank()) {
                throw new IllegalArgumentException("La requête ne peut pas être vide");
            }
            normalizedQueries.add(query.trim().toLowerCase(Locale.ROOT));
        }
        if (normalizedQueries.size() > MAX_QUERIES_PER_BATCH) {
            throw new IllegalArgumentException(
                    "Une recherche de symboles par lot accepte au plus " + MAX_QUERIES_PER_BATCH + " requêtes");
        }
        return normalizedQueries;
    }

    private static List<IndexedSymbol> searchNormalized(
            Connection connection,
            UUID projectId,
            LinkedHashSet<String> normalizedQueries,
            int limit) throws SQLException {
        List<String> trigramQueries = normalizedQueries.stream().filter(SqliteIndexSql::usesTrigramIndex).toList();
        List<String> shortQueries = normalizedQueries.stream().filter(query -> !usesTrigramIndex(query)).toList();
        Map<String, List<IndexedSymbol>> trigramRows = trigramQueries.isEmpty()
                ? Map.of() : searchSymbolsWithTrigram(connection, projectId, trigramQueries, limit);
        Map<String, List<IndexedSymbol>> fuzzyRows = trigramQueries.isEmpty()
                ? Map.of() : searchFuzzySymbols(connection, projectId, trigramQueries, limit);
        Map<String, List<IndexedSymbol>> shortRows = shortQueries.isEmpty()
                ? Map.of() : searchSymbolsByNamePrefix(connection, projectId, shortQueries, limit);
        List<IndexedSymbol> result = new ArrayList<>();
        for (String normalized : normalizedQueries) {
            if (usesTrigramIndex(normalized)) {
                result.addAll(mergeSymbolCandidates(
                        normalized,
                        trigramRows.getOrDefault(normalized, List.of()),
                        fuzzyRows.getOrDefault(normalized, List.of()),
                        limit));
            } else {
                result.addAll(mergeSymbolCandidates(
                        normalized, shortRows.getOrDefault(normalized, List.of()), List.of(), limit));
            }
        }
        return List.copyOf(result);
    }

    private static final String SYMBOL_COLUMNS = """
            f.relative_path AS relative_path, s.kind AS kind, s.name AS name,
                           s.qualified_name AS qualified_name, s.signature AS signature,
                           s.start_line AS start_line, s.end_line AS end_line,
                           s.source_provider AS source_provider""";

    /**
     * Bras d'une requête composée : chaque terme est borné par son propre {@code LIMIT}, ce qui laisse SQLite
     * s'arrêter tôt par terme. Paramètres : terme, motif FTS, projet, contains, contains, normalisé,
     * normalisé, préfixe, limite.
     */
    static final String TRIGRAM_ARM_SQL = """
            SELECT * FROM (
                SELECT ? AS term_index, %s
                FROM symbol_search_fts search
                JOIN symbols s ON s.id = search.rowid
                JOIN indexed_files f ON f.id = s.file_id
                WHERE symbol_search_fts MATCH ?
                  AND f.project_id = ?
                  AND (LOWER(s.name) LIKE ? ESCAPE '\\'
                       OR LOWER(s.qualified_name) LIKE ? ESCAPE '\\')
                ORDER BY
                    CASE
                        WHEN LOWER(s.name) = ? THEN 0
                        WHEN LOWER(s.qualified_name) = ? THEN 1
                        WHEN LOWER(s.name) LIKE ? ESCAPE '\\' THEN 2
                        ELSE 3
                    END,
                    s.qualified_name, f.relative_path, s.start_line, s.source_provider
                LIMIT ?)
            """.formatted(SYMBOL_COLUMNS);

    /** Index du préfiltre approché scopé par fichier (V015), pour un projet minoritaire dans la base. */
    static final String FILE_SCOPED_FUZZY_INDEX = "idx_symbols_file_fuzzy_prefilter";
    /** Index global du préfiltre approché (V017), pour un projet qui tient au moins la moitié de la base. */
    static final String GLOBAL_FUZZY_INDEX = "idx_symbols_fuzzy_prefilter";

    private static final String FUZZY_BATCH_TEMPLATE = """
            SELECT * FROM (
                SELECT ? AS term_index, %s
                FROM symbols s INDEXED BY %s
                JOIN indexed_files f ON f.id = s.file_id
                WHERE f.project_id = ?
                  AND SUBSTR(LOWER(s.name), 1, 1) = ?
                  AND LENGTH(s.name) BETWEEN ? AND ?
                ORDER BY s.qualified_name, f.relative_path, s.start_line, s.source_provider
                LIMIT ?)
            """;

    private static final String FUZZY_COUNT_TEMPLATE = """
            SELECT ? AS term_index, COUNT(*) AS candidate_count FROM (
                SELECT 1
                FROM symbols s INDEXED BY %s
                JOIN indexed_files f ON f.id = s.file_id
                WHERE f.project_id = ?
                  AND SUBSTR(LOWER(s.name), 1, 1) = ?
                  AND LENGTH(s.name) BETWEEN ? AND ?
                LIMIT ?)
            """;

    /**
     * Préfiltre approché quand peu de candidats existent : parcours de l'index scopé par fichier.
     * Paramètres : terme, projet, premier caractère, longueur minimale, longueur maximale, limite.
     */
    static final String FUZZY_BATCH_SQL = FUZZY_BATCH_TEMPLATE.formatted(SYMBOL_COLUMNS, FILE_SCOPED_FUZZY_INDEX);

    /**
     * Variante de {@link #FUZZY_BATCH_SQL} pour un projet qui tient au moins la moitié de la base :
     * intervalle de l'index global (premier caractère, longueur), puis filtre par projet. Mêmes paramètres.
     */
    static final String FUZZY_GLOBAL_BATCH_SQL = FUZZY_BATCH_TEMPLATE.formatted(SYMBOL_COLUMNS, GLOBAL_FUZZY_INDEX);

    /**
     * Préfiltre approché quand de nombreux candidats existent : parcours dans l'ordre de
     * {@code idx_symbols_qualified_name}, qui s'arrête dès que la limite est atteinte. Mêmes paramètres
     * que {@link #FUZZY_BATCH_SQL}.
     */
    static final String FUZZY_ORDERED_ARM_SQL = """
            SELECT * FROM (
                SELECT ? AS term_index, %s
                FROM symbols s INDEXED BY idx_symbols_qualified_name
                JOIN indexed_files f ON f.id = s.file_id
                WHERE f.project_id = ?
                  AND SUBSTR(LOWER(s.name), 1, 1) = ?
                  AND LENGTH(s.name) BETWEEN ? AND ?
                ORDER BY s.qualified_name, f.relative_path, s.start_line, s.source_provider
                LIMIT ?)
            """.formatted(SYMBOL_COLUMNS);

    /** Nombre de candidats du préfiltre, plafonné ; mêmes paramètres que {@link #FUZZY_BATCH_SQL}. */
    static final String FUZZY_COUNT_ARM_SQL = FUZZY_COUNT_TEMPLATE.formatted(FILE_SCOPED_FUZZY_INDEX);

    /** Comptage de {@link #FUZZY_GLOBAL_BATCH_SQL} ; mêmes paramètres que {@link #FUZZY_BATCH_SQL}. */
    static final String FUZZY_GLOBAL_COUNT_ARM_SQL = FUZZY_COUNT_TEMPLATE.formatted(GLOBAL_FUZZY_INDEX);

    /** Fichiers du projet ciblé et de toute la base ; paramètre : projet. */
    static final String PROJECT_FILE_SHARE_SQL = """
            SELECT (SELECT COUNT(*) FROM indexed_files WHERE project_id = ?) AS project_files,
                   (SELECT COUNT(*) FROM indexed_files) AS total_files
            """;

    private static final String UNION_ALL = " UNION ALL ";
    private static final String TERM_INDEX_COLUMN = "term_index";

    /** Index scopé par fichier du nom en minuscules (V024), pour un projet minoritaire dans la base. */
    static final String FILE_SCOPED_LOWER_NAME_INDEX = "idx_symbols_file_lower_name";
    /** Index global du nom en minuscules (V024), pour un projet qui tient au moins la moitié de la base. */
    static final String GLOBAL_LOWER_NAME_INDEX = "idx_symbols_lower_name";
    /** Parcours ordonné qui s'arrête dès que la limite est atteinte, quand les candidats sont nombreux. */
    private static final String ORDERED_INDEX = "idx_symbols_qualified_name";

    private static final String NAME_EQUALS = "LOWER(s.name) = ?";
    /** Préfixe strict : l'égalité a son propre bras, qui passe avant. */
    private static final String NAME_STRICT_PREFIX = "LOWER(s.name) > ? AND LOWER(s.name) < ?";

    private static final String SHORT_BATCH_TEMPLATE = """
            SELECT * FROM (
                SELECT ? AS term_index, %s
                FROM symbols s INDEXED BY %s
                JOIN indexed_files f ON f.id = s.file_id
                WHERE f.project_id = ?
                  AND %s
                ORDER BY s.qualified_name, f.relative_path, s.start_line, s.source_provider
                LIMIT ?)
            """;

    private static final String SHORT_COUNT_TEMPLATE = """
            SELECT ? AS term_index, COUNT(*) AS candidate_count FROM (
                SELECT 1
                FROM symbols s INDEXED BY %s
                JOIN indexed_files f ON f.id = s.file_id
                WHERE f.project_id = ?
                  AND %s
                LIMIT ?)
            """;

    /**
     * Bras d'une requête de moins de trois points de code : les symboles dont le nom en minuscules est égal
     * ({@code range} faux) ou strictement préfixé ({@code range} vrai) par la requête, par l'index de nom
     * {@code nameIndex}. Paramètres : bras, projet, borne (égalité) ou bornes basse et haute exclusives
     * (préfixe), limite.
     */
    static String shortBatchSql(String nameIndex, boolean range) {
        return SHORT_BATCH_TEMPLATE.formatted(SYMBOL_COLUMNS, nameIndex, range ? NAME_STRICT_PREFIX : NAME_EQUALS);
    }

    /** Parcours de {@code idx_symbols_qualified_name} filtré par nom ; mêmes paramètres que {@link #shortBatchSql}. */
    static String shortOrderedSql(boolean range) {
        return shortBatchSql(ORDERED_INDEX, range);
    }

    /** Nombre de candidats du bras, plafonné ; mêmes paramètres que {@link #shortBatchSql}. */
    static String shortCountSql(String nameIndex, boolean range) {
        return SHORT_COUNT_TEMPLATE.formatted(nameIndex, range ? NAME_STRICT_PREFIX : NAME_EQUALS);
    }

    /** Plein texte trigram : au plus {@code limit} symboles par requête, requêtes d'au moins trois points de code. */
    static Map<String, List<IndexedSymbol>> searchSymbolsWithTrigram(
            Connection connection, UUID projectId, List<String> queries, int limit) throws SQLException {
        List<String> arms = new ArrayList<>();
        List<Object[]> parameters = new ArrayList<>();
        for (int index = 0; index < queries.size(); index++) {
            String normalized = queries.get(index);
            String contains = "%" + escapeLike(normalized) + "%";
            arms.add(TRIGRAM_ARM_SQL);
            parameters.add(new Object[] {index, ftsTrigramQuery(normalized), projectId.toString(), contains,
                    contains, normalized, normalized, escapeLike(normalized) + "%", limit});
        }
        return runArms(connection, arms, parameters, queries);
    }

    /**
     * Préfiltre approché (premier caractère, longueur à plus ou moins trois), filtré par projet. L'index
     * parcouru dépend de la part du projet dans la base ({@link #usesGlobalFuzzyPrefilter}) : l'index scopé
     * par fichier pour un projet minoritaire, dont le coût ne dépend pas des autres projets, l'index global
     * sinon, dont l'intervalle coûte moins que le sondage de chacun des fichiers du projet (AUD-PRF-29).
     * Une requête compte ensuite les candidats de chaque terme (plafonné au seuil) pour choisir, par terme,
     * le parcours de cet index ou le parcours ordonné qui s'arrête à la limite.
     */
    static Map<String, List<IndexedSymbol>> searchFuzzySymbols(
            Connection connection, UUID projectId, List<String> queries, int limit) throws SQLException {
        boolean global = usesGlobalFuzzyPrefilter(connection, projectId);
        String countArm = global ? FUZZY_GLOBAL_COUNT_ARM_SQL : FUZZY_COUNT_ARM_SQL;
        String batchArm = global ? FUZZY_GLOBAL_BATCH_SQL : FUZZY_BATCH_SQL;
        List<Object[]> fuzzyParameters = new ArrayList<>();
        for (int index = 0; index < queries.size(); index++) {
            String normalized = queries.get(index);
            int queryLength = normalized.codePointCount(0, normalized.length());
            fuzzyParameters.add(new Object[] {index, projectId.toString(), firstCodePoint(normalized),
                    Math.max(0, queryLength - 3), queryLength + 3, limit});
        }
        List<Object[]> countParameters = new ArrayList<>();
        for (Object[] row : fuzzyParameters) {
            Object[] counted = row.clone();
            counted[5] = FUZZY_SMALL_CANDIDATE_THRESHOLD + 1L;
            countParameters.add(counted);
        }
        Map<Integer, Long> counts = new HashMap<>();
        try (PreparedStatement statement = connection.prepareStatement(
                String.join(UNION_ALL, Collections.nCopies(countParameters.size(), countArm)))) {
            bind(statement, countParameters);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    counts.put(resultSet.getInt(TERM_INDEX_COLUMN), resultSet.getLong("candidate_count"));
                }
            }
        }
        List<String> arms = new ArrayList<>();
        List<Object[]> parameters = new ArrayList<>();
        for (Object[] row : fuzzyParameters) {
            long count = counts.getOrDefault((Integer) row[0], 0L);
            if (count == 0L) {
                continue;
            }
            arms.add(count <= FUZZY_SMALL_CANDIDATE_THRESHOLD ? batchArm : FUZZY_ORDERED_ARM_SQL);
            parameters.add(row);
        }
        return arms.isEmpty() ? Map.of() : runArms(connection, arms, parameters, queries);
    }

    /**
     * Vrai quand le projet possède au moins la moitié des fichiers indexés de la base : ses symboles sont
     * alors la majorité des candidats de l'index global, et sonder chacun de ses fichiers coûte plus que
     * l'intervalle de cet index. Un projet seul dans sa base, l'usage principal, est dans ce cas.
     */
    static boolean usesGlobalFuzzyPrefilter(Connection connection, UUID projectId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(PROJECT_FILE_SHARE_SQL)) {
            statement.setString(1, projectId.toString());
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return false;
                }
                long projectFiles = resultSet.getLong("project_files");
                long totalFiles = resultSet.getLong("total_files");
                return projectFiles > 0L && projectFiles * 2L >= totalFiles;
            }
        }
    }

    /**
     * Requêtes de moins de trois points de code : égalité du nom en minuscules, puis préfixe strict, chacun
     * dans un bras. Comme le préfiltre approché, un comptage plafonné par bras choisit entre le parcours de
     * l'index de nom, trié ensuite, et le parcours ordonné qui s'arrête à la limite : le coût d'une requête
     * large (préfixe de presque tous les symboles) ne dépend plus du nombre de symboles. Aucune recherche par
     * sous-chaîne : un nom qui contient la requête sans la commencer n'est pas candidat.
     */
    static Map<String, List<IndexedSymbol>> searchSymbolsByNamePrefix(
            Connection connection, UUID projectId, List<String> queries, int limit) throws SQLException {
        String nameIndex = usesGlobalFuzzyPrefilter(connection, projectId)
                ? GLOBAL_LOWER_NAME_INDEX : FILE_SCOPED_LOWER_NAME_INDEX;
        List<String> armQueries = new ArrayList<>();
        List<Boolean> armRanges = new ArrayList<>();
        List<Object[]> armBounds = new ArrayList<>();
        for (String normalized : queries) {
            armQueries.add(normalized);
            armRanges.add(false);
            armBounds.add(new Object[] {normalized});
            prefixUpperBound(normalized).ifPresent(upperBound -> {
                armQueries.add(normalized);
                armRanges.add(true);
                armBounds.add(new Object[] {normalized, upperBound});
            });
        }
        List<String> countArms = new ArrayList<>();
        List<Object[]> countParameters = new ArrayList<>();
        for (int arm = 0; arm < armQueries.size(); arm++) {
            countArms.add(shortCountSql(nameIndex, armRanges.get(arm)));
            countParameters.add(armParameters(arm, projectId, armBounds.get(arm), FUZZY_SMALL_CANDIDATE_THRESHOLD + 1L));
        }
        Map<Integer, Long> counts = new HashMap<>();
        try (PreparedStatement statement = connection.prepareStatement(String.join(UNION_ALL, countArms))) {
            bind(statement, countParameters);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    counts.put(resultSet.getInt(TERM_INDEX_COLUMN), resultSet.getLong("candidate_count"));
                }
            }
        }
        List<String> arms = new ArrayList<>();
        List<Object[]> parameters = new ArrayList<>();
        for (int arm = 0; arm < armQueries.size(); arm++) {
            long count = counts.getOrDefault(arm, 0L);
            if (count == 0L) {
                continue;
            }
            arms.add(count <= FUZZY_SMALL_CANDIDATE_THRESHOLD
                    ? shortBatchSql(nameIndex, armRanges.get(arm)) : shortOrderedSql(armRanges.get(arm)));
            parameters.add(armParameters(arm, projectId, armBounds.get(arm), limit));
        }
        return arms.isEmpty() ? Map.of() : runArms(connection, arms, parameters, armQueries);
    }

    private static Object[] armParameters(int arm, UUID projectId, Object[] bounds, long limit) {
        Object[] row = new Object[bounds.length + 3];
        row[0] = arm;
        row[1] = projectId.toString();
        System.arraycopy(bounds, 0, row, 2, bounds.length);
        row[row.length - 1] = limit;
        return row;
    }

    /**
     * Plus petite chaîne qui dépasse toutes celles qui commencent par {@code prefix} : le dernier point de
     * code est incrémenté (l'ordre binaire UTF-8 de SQLite suit l'ordre des points de code), en sautant les
     * substituts et en retirant un dernier point de code déjà maximal. Rend un résultat vide si tous les points de
     * code valent U+10FFFF : le bras de préfixe est alors omis, l'égalité reste cherchée.
     */
    static Optional<String> prefixUpperBound(String prefix) {
        int[] codePoints = prefix.codePoints().toArray();
        int length = codePoints.length;
        while (length > 0 && codePoints[length - 1] == Character.MAX_CODE_POINT) {
            length--;
        }
        if (length == 0) {
            return Optional.empty();
        }
        int next = codePoints[length - 1] + 1;
        if (next == Character.MIN_SURROGATE) {
            next = Character.MAX_SURROGATE + 1;
        }
        codePoints[length - 1] = next;
        return Optional.of(new String(codePoints, 0, length));
    }

    private static Map<String, List<IndexedSymbol>> runArms(
            Connection connection,
            List<String> arms,
            List<Object[]> parameters,
            List<String> queries) throws SQLException {
        Map<String, List<IndexedSymbol>> byQuery = new HashMap<>();
        try (PreparedStatement statement = connection.prepareStatement(String.join(UNION_ALL, arms))) {
            bind(statement, parameters);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    String query = queries.get(resultSet.getInt(TERM_INDEX_COLUMN));
                    byQuery.computeIfAbsent(query, ignored -> new ArrayList<>()).add(readSymbol(resultSet));
                }
            }
        }
        return byQuery;
    }

    private static void bind(PreparedStatement statement, List<Object[]> parameters) throws SQLException {
        int position = 1;
        for (Object[] row : parameters) {
            for (Object value : row) {
                statement.setObject(position++, value);
            }
        }
    }

    static List<IndexedSymbol> mergeSymbolCandidates(
            String normalized,
            List<IndexedSymbol> trigramCandidates,
            List<IndexedSymbol> fuzzyCandidates,
            int limit) {
        LinkedHashSet<IndexedSymbol> unique = new LinkedHashSet<>(trigramCandidates);
        unique.addAll(fuzzyCandidates);
        Comparator<IndexedSymbol> ordering = Comparator
                .comparingInt((IndexedSymbol symbol) -> symbolSearchRank(symbol, normalized))
                .thenComparing(symbol -> symbol.symbol().qualifiedName())
                .thenComparing(IndexedSymbol::relativePath)
                .thenComparingInt(symbol -> symbol.symbol().startLine())
                .thenComparing(symbol -> symbol.symbol().sourceProvider());
        return unique.stream().sorted(ordering).limit(limit).toList();
    }

    static int symbolSearchRank(IndexedSymbol indexedSymbol, String normalized) {
        CodeSymbol symbol = indexedSymbol.symbol();
        String name = symbol.name().toLowerCase(Locale.ROOT);
        String qualifiedName = symbol.qualifiedName().toLowerCase(Locale.ROOT);
        if (name.equals(normalized)) {
            return 0;
        }
        if (qualifiedName.equals(normalized)) {
            return 1;
        }
        if (name.startsWith(normalized)) {
            return 2;
        }
        return 3;
    }
}
