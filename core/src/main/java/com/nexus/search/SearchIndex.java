package com.nexus.search;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

public interface SearchIndex extends AutoCloseable {

    List<LexicalSearchHit> search(UUID projectId, String query, int limit) throws IOException;

    /**
     * Ouvre les écritures d'une indexation, seule voie d'écriture du port. Avec {@code rebuild}, le
     * contenu du projet est vidé dans la session ; rien n'est visible avant
     * {@link SearchIndexSession#commit()}, et fermer sans commit annule les écritures.
     */
    SearchIndexSession openSession(UUID projectId, boolean rebuild) throws IOException;

    /**
     * Supprime l'index du projet et ferme ses ressources en cache. L'appelant tient le verrou exclusif
     * du projet ; un index absent n'est pas une erreur, et aucun lien n'est suivi.
     */
    void delete(UUID projectId) throws IOException;

    /** Indique si l'index dérivé existe et peut être ouvert pour le projet. */
    default boolean isPresent(UUID projectId) throws IOException {
        return true;
    }

    /**
     * Libère les ressources persistantes éventuelles. Les implémentations
     * operation-scoped historiques n'ont rien à fermer et restent compatibles.
     */
    @Override
    default void close() throws IOException {
        // no-op par défaut
    }
}
