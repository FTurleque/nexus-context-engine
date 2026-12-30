package com.nexus.persistence.sqlite;

import com.nexus.index.SymbolRelation;
import com.nexus.config.ResultLimitPolicy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import static com.nexus.persistence.sqlite.SqliteIndexSql.*;
import static com.nexus.persistence.sqlite.SqliteIndexRows.*;

/** Capacité interne de persistance ; partage les sessions et transactions de SqliteDatabase. */
final class SqliteRelationQueries {
    private final SqliteDatabase database;
    SqliteRelationQueries(SqliteDatabase database) { this.database = database; }

    List<SymbolRelation> searchRelations(UUID projectId, String symbol, int limit) {
        Objects.requireNonNull(symbol, "symbol");
        if (symbol.isBlank()) {
            throw new IllegalArgumentException("Le symbole ne peut pas être vide");
        }
        ResultLimitPolicy.validate(limit);
        String normalized = symbol.trim().toLowerCase(Locale.ROOT);
        if (!usesTrigramIndex(normalized)) {
            return searchRelationsByExactName(projectId, normalized, limit);
        }
        String contains = "%" + escapeLike(normalized) + "%";
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT r.kind, r.source_ref, r.target_ref, r.confidence, r.source_provider
                     FROM relation_search_fts search
                     JOIN symbol_relations r ON r.id = search.rowid
                     WHERE relation_search_fts MATCH ?
                       AND r.project_id = ?
                       AND (LOWER(r.source_ref) LIKE ? ESCAPE '\\'
                            OR LOWER(r.target_ref) LIKE ? ESCAPE '\\')
                     ORDER BY r.kind, r.source_ref, r.target_ref, r.source_provider
                     LIMIT ?
                     """)) {
            statement.setString(1, ftsTrigramQuery(normalized));
            statement.setString(2, projectId.toString());
            statement.setString(3, contains);
            statement.setString(4, contains);
            statement.setInt(5, limit);
            return readRelations(statement);
        } catch (SQLException exception) {
            throw persistence("Impossible de rechercher les relations du projet " + projectId, exception);
        }
    }

    /** Nom trop court pour l'index trigram : relations dont une extrémité est un symbole du projet de ce nom exact. */
    private List<SymbolRelation> searchRelationsByExactName(UUID projectId, String normalized, int limit) {
        try (Connection connection = database.openConnection()) {
            String nameIndex = SqliteSymbolSearch.usesGlobalFuzzyPrefilter(connection, projectId)
                    ? SqliteSymbolSearch.GLOBAL_LOWER_NAME_INDEX : SqliteSymbolSearch.FILE_SCOPED_LOWER_NAME_INDEX;
            try (PreparedStatement statement = connection.prepareStatement(exactNameSql(nameIndex))) {
                statement.setString(1, projectId.toString());
                statement.setString(2, normalized);
                statement.setString(3, projectId.toString());
                statement.setString(4, projectId.toString());
                statement.setInt(5, limit);
                return readRelations(statement);
            }
        } catch (SQLException exception) {
            throw persistence("Impossible de rechercher les relations du projet " + projectId, exception);
        }
    }

    /**
     * {@code CROSS JOIN} fait lire les noms avant les relations : sans lui, SQLite peut parcourir toutes celles du
     * projet. Paramètres : projet, nom en minuscules, projet, projet, limite.
     */
    static String exactNameSql(String nameIndex) {
        return """
                WITH named AS MATERIALIZED (
                    SELECT DISTINCT s.qualified_name AS ref
                    FROM symbols s INDEXED BY %s
                    JOIN indexed_files f ON f.id = s.file_id
                    WHERE f.project_id = ? AND LOWER(s.name) = ?
                ),
                usages(id) AS (
                    SELECT bySource.id
                    FROM named CROSS JOIN symbol_relations bySource
                    WHERE bySource.project_id = ? AND bySource.source_ref = named.ref
                    UNION
                    SELECT byTarget.id
                    FROM named CROSS JOIN symbol_relations byTarget
                    WHERE byTarget.project_id = ? AND byTarget.target_ref = named.ref
                )
                SELECT r.kind, r.source_ref, r.target_ref, r.confidence, r.source_provider
                FROM usages CROSS JOIN symbol_relations r
                WHERE r.id = usages.id
                ORDER BY r.kind, r.source_ref, r.target_ref, r.source_provider
                LIMIT ?
                """.formatted(nameIndex);
    }
}
