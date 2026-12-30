package com.nexus.persistence.sqlite;

import com.nexus.index.IndexedSymbol;
import com.nexus.index.SymbolRelation;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

/**
 * Lecture complète des symboles et des relations persistés d'un projet, réservée aux tests : le port de production
 * n'offre que des lectures bornées.
 */
public final class SqliteIndexReader {

    private SqliteIndexReader() {
    }

    /** Tous les symboles, triés par chemin, ligne, nom puis fournisseur. */
    public static List<IndexedSymbol> symbols(SqliteDatabase database, UUID projectId) {
        return read(database, projectId, """
                SELECT f.relative_path, s.kind, s.name, s.qualified_name,
                       s.signature, s.start_line, s.end_line, s.source_provider
                FROM symbols s
                JOIN indexed_files f ON f.id = s.file_id
                WHERE f.project_id = ?
                ORDER BY f.relative_path, s.start_line, s.name, s.source_provider
                """, SqliteIndexRows::readSymbols);
    }

    /** Toutes les relations, triées par source, genre, cible puis fournisseur. */
    public static List<SymbolRelation> relations(SqliteDatabase database, UUID projectId) {
        return read(database, projectId, """
                SELECT kind, source_ref, target_ref, confidence, source_provider
                FROM symbol_relations
                WHERE project_id = ?
                ORDER BY source_ref, kind, target_ref, source_provider
                """, SqliteIndexRows::readRelations);
    }

    private static <T> List<T> read(SqliteDatabase database, UUID projectId, String sql, RowReader<T> rows) {
        try (Connection connection = database.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, projectId.toString());
            return rows.read(statement);
        } catch (SQLException exception) {
            throw new IllegalStateException("Lecture de test impossible pour le projet " + projectId, exception);
        }
    }

    @FunctionalInterface
    private interface RowReader<T> {
        List<T> read(PreparedStatement statement) throws SQLException;
    }
}
