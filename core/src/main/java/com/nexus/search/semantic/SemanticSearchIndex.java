package com.nexus.search.semantic;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/**
 * Port d'un index vectoriel local dérivé et reconstructible.
 *
 * <p>Les documents ne s'écrivent que par {@link #openSession} : le port n'a ni reconstruction ni
 * application de lot hors d'une session, et aucune implémentation par défaut de l'ouverture ne peut
 * donc ignorer la provenance. Une recherche sémantique désactivée est {@link #disabled()}, jamais
 * {@code null}.</p>
 */
public interface SemanticSearchIndex extends AutoCloseable {

    /** Implémentation sans effet : aucun index vectoriel n'est composé. */
    static SemanticSearchIndex disabled() {
        return DisabledSemanticSearchIndex.INSTANCE;
    }

    /**
     * {@code true} lorsqu'un index vectoriel est réellement composé ; {@code false} pour
     * {@link #disabled()}. Source unique de l'état « recherche sémantique activée ».
     */
    default boolean enabled() {
        return true;
    }

    /**
     * Dimension attendue par l'index.
     */
    int dimensions();

    /**
     * Indique si l'index persistant correspond exactement à la provenance
     * attendue. Les implémentations historiques restent volontairement
     * incompatibles par défaut afin de forcer une reconstruction sûre.
     */
    default boolean isCompatible(UUID projectId, SemanticIndexProvenance provenance) throws IOException {
        return false;
    }

    /**
     * Empreinte du modèle qui a produit l'index persistant, vide sans index ou sans empreinte. Elle sert quand le
     * fournisseur ne répond pas : une indexation qui ne vectorise rien la conserve.
     */
    default String storedModelDigest(UUID projectId) throws IOException {
        return "";
    }

    /**
     * Ouvre les écritures d'une indexation, seule voie d'écriture du port. Avec {@code rebuild}, le
     * contenu du projet est remplacé par celui de la session. La provenance est obligatoire : elle
     * est persistée avec les vecteurs au {@link SemanticIndexSession#commit()}, et rien n'est visible
     * avant ce commit.
     *
     * @throws NullPointerException si {@code provenance} ou {@code projectId} est nul, avant toute
     *                              ouverture de writer
     */
    SemanticIndexSession openSession(
            UUID projectId,
            SemanticIndexProvenance provenance,
            boolean rebuild) throws IOException;

    /**
     * Supprime l'index du projet et ferme ses ressources en cache. L'appelant tient le verrou exclusif
     * du projet ; un index absent n'est pas une erreur, et aucun lien n'est suivi.
     */
    void delete(UUID projectId) throws IOException;

    /**
     * Recherche les fichiers sémantiquement les plus proches pour un projet : au plus {@code limit}
     * chemins distincts, chacun par son segment le mieux noté, par note décroissante puis par chemin.
     */
    List<SemanticSearchHit> search(UUID projectId, float[] queryVector, int limit) throws IOException;

    /**
     * Libère les readers persistants éventuels. Les implémentations historiques
     * operation-scoped restent no-op.
     */
    @Override
    default void close() throws IOException {
        // no-op par défaut
    }
}
