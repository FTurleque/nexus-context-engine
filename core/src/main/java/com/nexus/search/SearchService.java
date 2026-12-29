package com.nexus.search;

import com.nexus.config.ResultLimitPolicy;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectReadiness;
import com.nexus.ranking.ContextRanker;
import com.nexus.ranking.RankedCandidate;
import com.nexus.ranking.RankingRequest;
import com.nexus.ranking.graph.GraphCandidateEnricher;
import com.nexus.search.candidate.CandidateEnricher;
import com.nexus.search.candidate.CandidateMerger;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.search.candidate.SearchExplanations;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class SearchService {

    private final List<SearchStrategy> strategies;
    private final CandidateMerger candidateMerger;
    private final List<CandidateEnricher> enrichers;
    private final ContextRanker ranker;

    public SearchService(
            List<SearchStrategy> strategies,
            GraphCandidateEnricher graphEnricher,
            ContextRanker ranker) {
        this(strategies, List.of(graphEnricher), ranker);
    }

    public SearchService(
            List<SearchStrategy> strategies,
            List<CandidateEnricher> enrichers,
            ContextRanker ranker) {
        this.strategies = List.copyOf(Objects.requireNonNull(strategies, "strategies"));
        this.enrichers = List.copyOf(Objects.requireNonNull(enrichers, "enrichers"));
        this.ranker = Objects.requireNonNull(ranker, "ranker");
        this.candidateMerger = new CandidateMerger();
    }

    public List<RankedCandidate> search(
            ProjectDescriptor project,
            String query,
            int limit,
            boolean explain) throws IOException {
        return search(project, query, limit, explain, SearchQueryContext.create());
    }

    /**
     * Recherche d'un projet avec le contexte de requête d'une requête fédérée :
     * les coûts qui ne dépendent que de la requête sont mutualisés entre projets.
     */
    public List<RankedCandidate> search(
            ProjectDescriptor project,
            String query,
            int limit,
            boolean explain,
            SearchQueryContext queryContext) throws IOException {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(queryContext, "queryContext");
        String normalizedQuery = QueryPolicy.normalize(query);
        ResultLimitPolicy.validate(limit);
        ProjectReadiness.requireReady(project);

        int retrievalLimit = Math.clamp((long) limit * 3, 20, ResultLimitPolicy.MAX_RESULT_LIMIT);
        ExplanationCollector explanations = new ExplanationCollector();
        List<SearchCandidate> rawCandidates = new ArrayList<>();
        for (SearchStrategy strategy : strategies) {
            rawCandidates.addAll(strategy.search(project, normalizedQuery, retrievalLimit, queryContext, explanations));
        }

        List<SearchCandidate> enriched = candidateMerger.merge(rawCandidates);
        for (CandidateEnricher enricher : enrichers) {
            enriched = enricher.enrich(project, enriched, explanations);
        }
        List<RankedCandidate> ranked = ranker.rank(new RankingRequest(normalizedQuery, limit, explain), enriched);
        if (!explain) {
            return ranked;
        }
        return ranked.stream()
                .map(explanations::explain)
                .toList();
    }

    /** Raisons d'une recherche : ajoutées après celles du classement, dans l'ordre d'arrivée et sans doublon. */
    private static final class ExplanationCollector implements SearchExplanations {
        private final Map<String, Set<String>> byCandidate = new LinkedHashMap<>();
        private final Set<String> forEveryResult = new LinkedHashSet<>();

        @Override
        public void result(String reason) {
            forEveryResult.add(Objects.requireNonNull(reason, "reason"));
        }

        @Override
        public void candidate(String candidateId, String reason) {
            byCandidate.computeIfAbsent(Objects.requireNonNull(candidateId, "candidateId"), id -> new LinkedHashSet<>())
                    .add(Objects.requireNonNull(reason, "reason"));
        }

        private RankedCandidate explain(RankedCandidate ranked) {
            Set<String> added = new LinkedHashSet<>(byCandidate.getOrDefault(ranked.candidate().id(), Set.of()));
            added.addAll(forEveryResult);
            if (added.isEmpty()) {
                return ranked;
            }
            List<String> reasons = new ArrayList<>(ranked.reasons());
            reasons.addAll(added);
            return new RankedCandidate(ranked.candidate(), ranked.score(), ranked.components(), reasons);
        }
    }
}
