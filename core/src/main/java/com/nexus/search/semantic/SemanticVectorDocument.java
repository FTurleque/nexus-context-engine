package com.nexus.search.semantic;

import com.nexus.index.FileCategory;

import java.util.Arrays;
import java.util.Objects;

/**
 * Document vectoriel dérivé d'un fichier canonique NEXUS.
 */
public record SemanticVectorDocument(
        String relativePath,
        FileCategory category,
        String excerpt,
        float[] vector) {

    public SemanticVectorDocument {
        Objects.requireNonNull(relativePath, "relativePath");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(excerpt, "excerpt");
        Objects.requireNonNull(vector, "vector");
        if (relativePath.isBlank()) {
            throw new IllegalArgumentException("relativePath must not be blank");
        }
        if (vector.length == 0) {
            throw new IllegalArgumentException("vector must not be empty");
        }
        vector = vector.clone();
    }

    @Override
    public float[] vector() {
        return vector.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof SemanticVectorDocument(
                String otherPath, FileCategory otherCategory, String otherExcerpt, float[] otherVector)
                && relativePath.equals(otherPath)
                && category == otherCategory
                && excerpt.equals(otherExcerpt)
                && Arrays.equals(vector, otherVector);
    }

    @Override
    public int hashCode() {
        return Objects.hash(relativePath, category, excerpt, Arrays.hashCode(vector));
    }

    /** Décrit le document par ses tailles : ni l'extrait ni les composantes du vecteur n'y figurent. */
    @Override
    public String toString() {
        return "SemanticVectorDocument[relativePath=" + relativePath + ", category=" + category
                + ", excerptLength=" + excerpt.length() + ", vectorDimension=" + vector.length + "]";
    }
}
