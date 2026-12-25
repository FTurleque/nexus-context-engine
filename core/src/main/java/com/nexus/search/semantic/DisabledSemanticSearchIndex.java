package com.nexus.search.semantic;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Recherche sémantique désactivée : aucune écriture, aucune recherche, aucune ressource à fermer. */
final class DisabledSemanticSearchIndex implements SemanticSearchIndex {

    static final DisabledSemanticSearchIndex INSTANCE = new DisabledSemanticSearchIndex();

    private DisabledSemanticSearchIndex() {
    }

    @Override
    public boolean enabled() {
        return false;
    }

    @Override
    public int dimensions() {
        return 0;
    }

    @Override
    public boolean isCompatible(UUID projectId, SemanticIndexProvenance provenance) {
        return false;
    }

    /**
     * Aucun appel n'est attendu : {@code SemanticIndexing.disabled()} n'ouvre pas de session. Un appel
     * est un défaut de composition, pas une erreur utilisateur.
     */
    @Override
    public SemanticIndexSession openSession(UUID projectId, SemanticIndexProvenance provenance, boolean rebuild) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(provenance, "provenance");
        throw new IllegalStateException("La recherche sémantique est désactivée : aucune session d'index n'est possible");
    }

    @Override
    public List<SemanticSearchHit> search(UUID projectId, float[] queryVector, int limit) {
        return List.of();
    }

    @Override
    public void delete(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        // Aucun index composé : rien à supprimer par ce port.
    }

    @Override
    public void close() {
        // Aucune ressource ouverte.
    }
}
