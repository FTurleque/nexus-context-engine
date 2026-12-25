package com.nexus.ranking;

import com.nexus.search.candidate.CandidateType;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.search.candidate.SearchSignals;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SemanticHybridContextRankerTest {

    @Test
    void delegatesExactlyToHistoricalRankingWithoutSemanticSignals() {
        SearchCandidate first = candidate(
                "file:src/SearchService.java",
                "src/SearchService.java",
                Map.of(SearchSignals.LEXICAL, 1.0d, SearchSignals.PATH, 0.5d));
        SearchCandidate second = candidate(
                "file:docs/search.md",
                "docs/search.md",
                Map.of(SearchSignals.LEXICAL, 0.7d));

        RankingRequest request = new RankingRequest("search", 5, true);
        List<RankedCandidate> historical = new DeterministicContextRanker().rank(request, List.of(first, second));
        List<RankedCandidate> hybrid = new SemanticHybridContextRanker().rank(request, List.of(first, second));

        assertEquals(historical, hybrid);
    }

    @Test
    void candidateSupportedByBothChannelsBeatsSingleChannelCandidates() {
        SearchCandidate baselineOnly = candidate(
                "file:src/Baseline.java",
                "src/Baseline.java",
                Map.of(SearchSignals.LEXICAL, 1.0d));
        SearchCandidate semanticOnly = candidate(
                "file:docs/semantic.md",
                "docs/semantic.md",
                Map.of(SearchSignals.SEMANTIC, 1.0d));
        SearchCandidate supportedByBoth = candidate(
                "file:docs/hybrid.md",
                "docs/hybrid.md",
                Map.of(
                        SearchSignals.LEXICAL, 0.8d,
                        SearchSignals.SEMANTIC, 0.9d));

        List<RankedCandidate> ranked = new SemanticHybridContextRanker().rank(
                new RankingRequest("hybrid retrieval", 3, true),
                List.of(baselineOnly, semanticOnly, supportedByBoth));

        assertEquals("file:docs/hybrid.md", ranked.getFirst().candidate().id());
        assertTrue(ranked.getFirst().components().containsKey("baselineRrfScore"));
        assertTrue(ranked.getFirst().components().containsKey("semanticRrfScore"));
        assertTrue(ranked.getFirst().reasons().stream().anyMatch(reason -> reason.contains("fusion RRF baseline")));
        assertTrue(ranked.getFirst().reasons().stream().anyMatch(reason -> reason.contains("fusion RRF sémantique")));
    }

    @Test
    void semanticOnlyCandidatesKeepTheirSemanticOrderDeterministically() {
        SearchCandidate semanticFirst = candidate(
                "file:docs/first.md",
                "docs/first.md",
                Map.of(SearchSignals.SEMANTIC, 0.90d));
        SearchCandidate semanticSecond = candidate(
                "file:docs/second.md",
                "docs/second.md",
                Map.of(SearchSignals.SEMANTIC, 0.80d));

        List<RankedCandidate> ranked = new SemanticHybridContextRanker().rank(
                new RankingRequest("paraphrased need", 2, false),
                List.of(semanticSecond, semanticFirst));

        assertEquals("file:docs/first.md", ranked.get(0).candidate().id());
        assertEquals("file:docs/second.md", ranked.get(1).candidate().id());
        assertTrue(ranked.get(0).score() > ranked.get(1).score());
    }

    @Test
    void semanticWeightCanFavorTheSemanticChannelWithoutChangingItsOrder() {
        SearchCandidate baselineOnly = candidate(
                "file:src/baseline.java",
                "src/baseline.java",
                Map.of(SearchSignals.LEXICAL, 1.0d));
        SearchCandidate semanticOnly = candidate(
                "file:docs/semantic.md",
                "docs/semantic.md",
                Map.of(SearchSignals.SEMANTIC, 1.0d));

        List<RankedCandidate> ranked = new SemanticHybridContextRanker(2.0d).rank(
                new RankingRequest("semantic rescue", 2, true),
                List.of(baselineOnly, semanticOnly));

        assertEquals("file:docs/semantic.md", ranked.getFirst().candidate().id());
        assertTrue(ranked.getFirst().reasons().stream().anyMatch(reason -> reason.contains("x2.00")));
    }

    @Test
    void theLexicalFallbackStaysExplainedAfterTheFusion() {
        SearchCandidate fallback = candidate(
                "file:docs/fallback.md",
                "docs/fallback.md",
                Map.of(SearchSignals.LEXICAL, 1.0d, SearchSignals.LEXICAL_FALLBACK, 1.0d));
        SearchCandidate semanticOnly = candidate(
                "file:docs/other.md",
                "docs/other.md",
                Map.of(SearchSignals.SEMANTIC, 1.0d));

        List<RankedCandidate> ranked = new SemanticHybridContextRanker().rank(
                new RankingRequest("order timeout", 2, true),
                List.of(fallback, semanticOnly));

        assertEquals(List.of("file:docs/fallback.md"), ranked.stream()
                .filter(result -> result.reasons().stream().anyMatch(reason -> reason.contains("repli lexical")))
                .map(result -> result.candidate().id())
                .toList());
    }

    @Test
    void rejectsInvalidSemanticWeights() {
        assertThrows(IllegalArgumentException.class, () -> new SemanticHybridContextRanker(0.0d));
        assertThrows(IllegalArgumentException.class, () -> new SemanticHybridContextRanker(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new SemanticHybridContextRanker(11.0d));
    }

    private static SearchCandidate candidate(String id, String path, Map<String, Double> signals) {
        return new SearchCandidate(
                id,
                CandidateType.DOCUMENTATION,
                Path.of(path),
                null,
                path,
                signals);
    }
}