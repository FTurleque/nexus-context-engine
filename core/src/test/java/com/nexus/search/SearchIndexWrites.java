package com.nexus.search;

import com.nexus.index.SearchDocument;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Fabrique de test : écrit des documents dans un index lexical par session, seule voie d'écriture du
 * port {@link SearchIndex}. Une session est ouverte, un lot appliqué, puis committée ; un échec avant le
 * commit referme la session sans commit, et l'index garde le contenu précédent.
 */
public final class SearchIndexWrites {

    private SearchIndexWrites() {
    }

    /** Remplace le contenu du projet par {@code documents}. */
    public static void rebuild(SearchIndex index, UUID projectId, List<SearchDocument> documents)
            throws IOException {
        write(index, projectId, true, documents, Set.of());
    }

    /** Applique un delta de documents et de chemins supprimés au contenu du projet. */
    public static void applyChanges(
            SearchIndex index,
            UUID projectId,
            List<SearchDocument> documents,
            Set<String> removedPaths) throws IOException {
        write(index, projectId, false, documents, removedPaths);
    }

    private static void write(
            SearchIndex index,
            UUID projectId,
            boolean rebuild,
            List<SearchDocument> documents,
            Set<String> removedPaths) throws IOException {
        Objects.requireNonNull(index, "index");
        try (SearchIndexSession session = index.openSession(projectId, rebuild)) {
            session.applyChanges(documents, removedPaths);
            session.commit();
        }
    }
}
