package com.nexus.index;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Port d'indexation sémantique consommé par l'orchestration de l'indexation.
 *
 * <p>Une recherche sémantique désactivée est représentée par {@link #disabled()}, implémentation
 * sans effet dont {@link #enabled()} vaut {@code false} : l'orchestration ne prépare alors aucun
 * document sémantique et n'ouvre aucune session.</p>
 */
public interface SemanticIndexing {

    /** Implémentation sans effet : aucune indexation sémantique n'est composée. */
    static SemanticIndexing disabled() {
        return NoopSemanticIndexing.INSTANCE;
    }

    /** {@code true} lorsqu'un provider d'embeddings et un index sémantique sont composés. */
    boolean enabled();

    /**
     * Indique si l'index sémantique du projet décrit {@code canonicalFingerprint} avec le fournisseur, le modèle et
     * le profil courants. Avant une indexation, cette empreinte est celle des fichiers déjà enregistrés, pas du nouveau
     * scan : un index compatible se met à jour par les seuls fichiers modifiés, un autre se reconstruit.
     */
    boolean isCompatible(UUID projectId, String canonicalFingerprint) throws IOException;

    /**
     * Ouvre les écritures d'une indexation : rien n'est visible avant {@link Session#commit()}, qui publie
     * {@code canonicalFingerprint}, l'empreinte des fichiers que cette indexation enregistre.
     */
    Session openSession(UUID projectId, String canonicalFingerprint, boolean rebuild) throws IOException;

    /** Écritures sémantiques d'une indexation. */
    interface Session extends AutoCloseable {

        /**
         * Applique un lot de documents et de suppressions.
         *
         * @return diagnostics publics du lot, dans l'ordre des documents : ce que l'index ne couvre pas
         */
        List<IndexingDiagnostic> applyChanges(List<SearchDocument> documents, Set<String> removedRelativePaths)
                throws IOException;

        void commit() throws IOException;

        @Override
        void close() throws IOException;
    }
}
