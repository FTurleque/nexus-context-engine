package com.nexus.search;

import com.nexus.paths.RepositoryPath;

import com.nexus.index.FileCategory;

import java.util.Objects;

/**
 * Résultat de l'index lexical. {@code singleTermFallback} est vrai quand aucun document ne contient
 * deux termes de la requête et que ce résultat n'en contient qu'un.
 */
public record LexicalSearchHit(
        String relativePath,
        String language,
        FileCategory category,
        double score,
        boolean singleTermFallback) {

    public LexicalSearchHit {
        new RepositoryPath(relativePath);
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(category, "category");
        if (score < 0.0d) {
            throw new IllegalArgumentException("score must be greater than or equal to zero");
        }
    }
}
