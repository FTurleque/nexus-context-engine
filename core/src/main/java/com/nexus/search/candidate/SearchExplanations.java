package com.nexus.search.candidate;

/**
 * Raisons d'explication que donnent les stratégies et les enrichisseurs, à côté des candidats et sans
 * effet sur leur score. La recherche les ajoute après le classement, quand une explication est demandée.
 *
 * <p>Une raison est publique : elle ne cite ni chemin, ni requête, ni message d'un fournisseur.</p>
 */
public interface SearchExplanations {

    /** Raison qui porte sur chaque résultat, comme un signal indisponible. */
    void result(String reason);

    /** Raison qui porte sur le seul candidat {@code candidateId} ; oubliée s'il n'est pas rendu. */
    void candidate(String candidateId, String reason);

    /** Explications ignorées. */
    static SearchExplanations none() {
        return new SearchExplanations() {
            @Override
            public void result(String reason) {
                // Aucune explication n'est demandée.
            }

            @Override
            public void candidate(String candidateId, String reason) {
                // Aucune explication n'est demandée.
            }
        };
    }
}
