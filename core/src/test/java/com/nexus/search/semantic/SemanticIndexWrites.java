package com.nexus.search.semantic;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Fabrique de test : écrit des vecteurs dans un index sémantique par session, seule voie d'écriture du
 * port {@link SemanticSearchIndex}. La provenance est toujours transmise ; les surcharges sans provenance
 * utilisent {@link #testProvenance(SemanticSearchIndex)}.
 */
public final class SemanticIndexWrites {

    private SemanticIndexWrites() {
    }

    /** Provenance par défaut des tests qui n'en vérifient pas le contenu. */
    public static SemanticIndexProvenance testProvenance(SemanticSearchIndex index) {
        return new SemanticIndexProvenance(
                "test-fingerprint", "test-provider", "test-model", index.dimensions(), "test-profile", 1);
    }

    /** Remplace le contenu du projet, avec la provenance par défaut des tests. */
    public static void rebuild(SemanticSearchIndex index, UUID projectId, List<SemanticVectorDocument> documents)
            throws IOException {
        rebuild(index, projectId, testProvenance(index), documents);
    }

    /** Remplace le contenu du projet et persiste {@code provenance}. */
    public static void rebuild(
            SemanticSearchIndex index,
            UUID projectId,
            SemanticIndexProvenance provenance,
            List<SemanticVectorDocument> documents) throws IOException {
        write(index, projectId, provenance, true, documents, Set.of());
    }

    /** Applique un delta, avec la provenance par défaut des tests. */
    public static void applyChanges(
            SemanticSearchIndex index,
            UUID projectId,
            List<SemanticVectorDocument> documents,
            Set<String> removedRelativePaths) throws IOException {
        applyChanges(index, projectId, testProvenance(index), documents, removedRelativePaths);
    }

    /** Applique un delta et actualise la provenance persistée. */
    public static void applyChanges(
            SemanticSearchIndex index,
            UUID projectId,
            SemanticIndexProvenance provenance,
            List<SemanticVectorDocument> documents,
            Set<String> removedRelativePaths) throws IOException {
        write(index, projectId, provenance, false, documents, removedRelativePaths);
    }

    private static void write(
            SemanticSearchIndex index,
            UUID projectId,
            SemanticIndexProvenance provenance,
            boolean rebuild,
            List<SemanticVectorDocument> documents,
            Set<String> removedRelativePaths) throws IOException {
        Objects.requireNonNull(index, "index");
        try (SemanticIndexSession session = index.openSession(projectId, provenance, rebuild)) {
            session.applyChanges(documents, removedRelativePaths);
            session.commit();
        }
    }
}
