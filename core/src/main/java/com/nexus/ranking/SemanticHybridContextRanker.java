package com.nexus.ranking;

import com.nexus.search.candidate.SearchCandidate;
import com.nexus.search.candidate.SearchSignals;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Fusionne le ranking historique et le ranking sémantique par Reciprocal Rank Fusion.
 *
 * <p>La fusion travaille sur les rangs plutôt que sur les scores bruts afin de ne pas
 * mélanger directement BM25, similarité de symboles, graphe et cosine kNN, dont les
 * échelles ne sont pas comparables. Sans signal sémantique, le ranking historique est
 * délégué tel quel.</p>
 */
public final class SemanticHybridContextRanker implements ContextRanker {

    public static final int DEFAULT_RRF_K = 60;
    public static final double DEFAULT_SEMANTIC_RRF_WEIGHT = 8.0d;
    public static final double MAX_SEMANTIC_RRF_WEIGHT = 10.0d;
    public static final String BASELINE_RRF_COMPONENT = "baselineRrfScore";
    public static final String SEMANTIC_RRF_COMPONENT = "semanticRrfScore";

    private static final double BASELINE_RRF_WEIGHT = 1.0d;

    private final ContextRanker baselineRanker;
    private final int rrfK;
    private final double semanticRrfWeight;

    public SemanticHybridContextRanker() {
        this(DEFAULT_SEMANTIC_RRF_WEIGHT);
    }

    public SemanticHybridContextRanker(double semanticRrfWeight) {
        this(
                new DeterministicContextRanker(
                        DeterministicContextRanker.DEFAULT_GIT_RECENCY_WEIGHT,
                        0.0d),
                DEFAULT_RRF_K,
                semanticRrfWeight);
    }

    SemanticHybridContextRanker(
            ContextRanker baselineRanker,
            int rrfK,
            double semanticRrfWeight) {
        this.baselineRanker = Objects.requireNonNull(baselineRanker, "baselineRanker");
        if (rrfK <= 0) {
            throw new IllegalArgumentException("rrfK doit être strictement positif");
        }
        if (!Double.isFinite(semanticRrfWeight)
                || semanticRrfWeight <= 0.0d
                || semanticRrfWeight > MAX_SEMANTIC_RRF_WEIGHT) {
            throw new IllegalArgumentException(
                    "semanticRrfWeight doit être strictement supérieur à 0.0 et au plus " + MAX_SEMANTIC_RRF_WEIGHT);
        }
        this.rrfK = rrfK;
        this.semanticRrfWeight = semanticRrfWeight;
    }

    @Override
    public List<RankedCandidate> rank(RankingRequest request, List<SearchCandidate> candidates) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(candidates, "candidates");

        if (candidates.stream().noneMatch(SemanticHybridContextRanker::hasSemanticSignal)) {
            return baselineRanker.rank(request, candidates);
        }

        RankingRequest fullRequest = new RankingRequest(
                request.query(),
                Math.max(1, candidates.size()),
                request.explain());
        List<RankedCandidate> baselineRanking = baselineRanker.rank(fullRequest, candidates);
        Map<String, Integer> baselineRanks = ranksOfRankedCandidates(baselineRanking);
        Map<String, RankedCandidate> baselineById = new HashMap<>();
        for (RankedCandidate candidate : baselineRanking) {
            baselineById.put(candidate.candidate().id(), candidate);
        }
        Map<String, Integer> semanticRanks = ranksOfSearchCandidates(semanticRanking(candidates));

        double normalizer = reciprocalRank(1) * (BASELINE_RRF_WEIGHT + semanticRrfWeight);
        List<FusedCandidate> fused = new ArrayList<>(candidates.size());
        for (SearchCandidate candidate : candidates) {
            Integer baselineRank = baselineRanks.get(candidate.id());
            Integer semanticRank = semanticRanks.get(candidate.id());
            if (baselineRank != null || semanticRank != null) {
                fused.add(fuse(candidate, baselineRank, semanticRank, normalizer, request.explain(),
                        baselineById));
            }
        }

        return fused.stream()
                .sorted(Comparator
                        .comparingDouble((FusedCandidate candidate) -> candidate.ranked().score()).reversed()
                        .thenComparingInt(FusedCandidate::baselineRank)
                        .thenComparingInt(FusedCandidate::semanticRank)
                        .thenComparing(candidate -> candidate.ranked().candidate().path().toString())
                        .thenComparing(candidate -> candidate.ranked().candidate().id()))
                .limit(request.limit())
                .map(FusedCandidate::ranked)
                .toList();
    }

    private static boolean hasSemanticSignal(SearchCandidate candidate) {
        return candidate.signals().getOrDefault(SearchSignals.SEMANTIC, 0.0d) > 0.0d;
    }

    private static List<SearchCandidate> semanticRanking(List<SearchCandidate> candidates) {
        return candidates.stream()
                .filter(SemanticHybridContextRanker::hasSemanticSignal)
                .sorted(Comparator
                        .comparingDouble((SearchCandidate candidate) ->
                                candidate.signals().getOrDefault(SearchSignals.SEMANTIC, 0.0d))
                        .reversed()
                        .thenComparing(candidate -> candidate.path().toString())
                        .thenComparing(SearchCandidate::id))
                .toList();
    }

    private FusedCandidate fuse(
            SearchCandidate candidate,
            Integer baselineRank,
            Integer semanticRank,
            double normalizer,
            boolean explain,
            Map<String, RankedCandidate> baselineById) {
        double baselineContribution = baselineRank == null
                ? 0.0d
                : BASELINE_RRF_WEIGHT * reciprocalRank(baselineRank) / normalizer;
        double semanticContribution = semanticRank == null
                ? 0.0d
                : semanticRrfWeight * reciprocalRank(semanticRank) / normalizer;
        double score = baselineContribution + semanticContribution;

        Map<String, Double> components = new LinkedHashMap<>();
        if (baselineContribution > 0.0d) {
            components.put(BASELINE_RRF_COMPONENT, baselineContribution);
        }
        if (semanticContribution > 0.0d) {
            components.put(SEMANTIC_RRF_COMPONENT, semanticContribution);
        }

        List<String> reasons = new ArrayList<>();
        if (explain) {
            addFusionReasons(reasons, candidate, baselineRank, baselineContribution, semanticRank,
                    semanticContribution, baselineById);
        }
        return new FusedCandidate(
                new RankedCandidate(candidate, score, components, reasons),
                baselineRank == null ? Integer.MAX_VALUE : baselineRank,
                semanticRank == null ? Integer.MAX_VALUE : semanticRank);
    }

    private void addFusionReasons(
            List<String> reasons,
            SearchCandidate candidate,
            Integer baselineRank,
            double baselineContribution,
            Integer semanticRank,
            double semanticContribution,
            Map<String, RankedCandidate> baselineById) {
        if (baselineRank != null) {
            reasons.add("fusion RRF baseline: rang " + baselineRank
                    + " x" + formatWeight(BASELINE_RRF_WEIGHT)
                    + " -> +" + format(baselineContribution));
            RankedCandidate baseline = baselineById.get(candidate.id());
            if (baseline != null) {
                baseline.reasons().forEach(reason -> reasons.add("baseline: " + reason));
            }
        }
        if (semanticRank != null) {
            reasons.add("fusion RRF sémantique: rang " + semanticRank
                    + " x" + formatWeight(semanticRrfWeight)
                    + " -> +" + format(semanticContribution));
        }
    }

    private double reciprocalRank(int rank) {
        return 1.0d / (rrfK + rank);
    }

    private static Map<String, Integer> ranksOfRankedCandidates(List<RankedCandidate> candidates) {
        Map<String, Integer> ranks = new HashMap<>();
        for (int index = 0; index < candidates.size(); index++) {
            ranks.putIfAbsent(candidates.get(index).candidate().id(), index + 1);
        }
        return ranks;
    }

    private static Map<String, Integer> ranksOfSearchCandidates(List<SearchCandidate> candidates) {
        Map<String, Integer> ranks = new HashMap<>();
        for (int index = 0; index < candidates.size(); index++) {
            ranks.putIfAbsent(candidates.get(index).id(), index + 1);
        }
        return ranks;
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static String formatWeight(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private record FusedCandidate(RankedCandidate ranked, int baselineRank, int semanticRank) {
    }
}
