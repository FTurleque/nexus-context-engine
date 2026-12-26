package com.nexus.search.candidate;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SearchCandidateValidationTest {

    @Test
    void acceptsFiniteSignals() {
        assertDoesNotThrow(() -> candidate(Map.of(
                SearchSignals.LEXICAL, 0.75d,
                SearchSignals.GRAPH, -0.0d)));
    }

    @Test
    void rejectsNaNAndInfiniteSignalsAtTheDomainBoundary() {
        assertThrows(
                IllegalArgumentException.class,
                () -> candidate(Map.of(SearchSignals.LEXICAL, Double.NaN)));
        assertThrows(
                IllegalArgumentException.class,
                () -> candidate(Map.of(SearchSignals.LEXICAL, Double.POSITIVE_INFINITY)));
        assertThrows(
                IllegalArgumentException.class,
                () -> candidate(Map.of(SearchSignals.LEXICAL, Double.NEGATIVE_INFINITY)));
    }

    @Test
    void mergingKeepsTheSemanticRangeOfEitherCandidate() {
        SearchCandidate lexical = candidate(Map.of(SearchSignals.LEXICAL, 0.5d));
        LineRange range = new LineRange(4, 8);
        SearchCandidate semantic = new SearchCandidate(lexical.id(), lexical.type(), lexical.path(), null, "extrait",
                Map.of(SearchSignals.SEMANTIC, 0.9d), range);
        CandidateMerger merger = new CandidateMerger();

        assertNull(lexical.semanticRange());
        assertEquals(range, merger.merge(lexical, semantic).semanticRange());
        assertEquals(range, merger.merge(semantic, lexical).semanticRange());
    }

    @Test
    void aLineRangeStartsAtOneAndNeverEndsBeforeItsStart() {
        assertDoesNotThrow(() -> new LineRange(1, 1));
        assertThrows(IllegalArgumentException.class, () -> new LineRange(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new LineRange(3, 2));
    }

    private static SearchCandidate candidate(Map<String, Double> signals) {
        return new SearchCandidate(
                "file:src/Main.java",
                CandidateType.FILE,
                Path.of("src/Main.java"),
                null,
                "class Main {}",
                signals);
    }
}
