package com.nexus.search;

import com.nexus.project.ProjectDescriptor;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.search.candidate.SearchExplanations;

import java.io.IOException;
import java.util.List;
import java.util.Objects;

public interface SearchStrategy {

    List<SearchCandidate> search(ProjectDescriptor project, String query, int limit) throws IOException;

    /**
     * Recherche avec le contexte de la requête, partagé entre les projets d'une
     * requête fédérée, et le canal d'explication du projet. Le comportement par
     * défaut ignore les deux : seules le surchargent les stratégies qui mutualisent
     * un coût dépendant de la requête seule (vecteur d'embedding) ou qui donnent une
     * raison qu'aucun score ne porte (repli, signal absent).
     */
    default List<SearchCandidate> search(
            ProjectDescriptor project,
            String query,
            int limit,
            SearchQueryContext queryContext,
            SearchExplanations explanations) throws IOException {
        Objects.requireNonNull(queryContext, "queryContext");
        Objects.requireNonNull(explanations, "explanations");
        return search(project, query, limit);
    }
}
