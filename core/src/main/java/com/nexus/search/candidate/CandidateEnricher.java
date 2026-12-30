package com.nexus.search.candidate;

import com.nexus.project.ProjectDescriptor;

import java.io.IOException;
import java.util.List;

/**
 * Enrichit une liste de candidats avec des signaux ou des candidats dérivés
 * avant le classement final.
 */
public interface CandidateEnricher {

    List<SearchCandidate> enrich(ProjectDescriptor project, List<SearchCandidate> candidates) throws IOException;

    /** Enrichit les candidats et donne à {@code explanations} les raisons qui ne viennent pas d'un score. */
    default List<SearchCandidate> enrich(
            ProjectDescriptor project,
            List<SearchCandidate> candidates,
            SearchExplanations explanations) throws IOException {
        return enrich(project, candidates);
    }
}
