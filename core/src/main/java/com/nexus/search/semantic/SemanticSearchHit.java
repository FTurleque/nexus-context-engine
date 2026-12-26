package com.nexus.search.semantic;

import com.nexus.index.FileCategory;
import com.nexus.search.candidate.LineRange;

import java.util.Objects;

/**
 * Résultat brut d'un index vectoriel avant fusion avec les autres stratégies : un fichier, la note et la
 * plage de lignes de son segment le mieux noté.
 */
public record SemanticSearchHit(
        String relativePath,
        FileCategory category,
        String excerpt,
        double score,
        int startLine,
        int endLine) {

    public SemanticSearchHit {
        Objects.requireNonNull(relativePath, "relativePath");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(excerpt, "excerpt");
        LineRange.requireValid(startLine, endLine);
        if (!Double.isFinite(score) || score < 0.0d || score > 1.0d) {
            throw new IllegalArgumentException("score must be finite and between 0.0 and 1.0");
        }
    }

    /** Plage de lignes du segment. */
    LineRange lines() {
        return new LineRange(startLine, endLine);
    }
}
