package com.nexus.ranking;

import com.nexus.index.CodeSymbol;
import com.nexus.index.FileCategory;
import com.nexus.index.SymbolKind;
import com.nexus.search.candidate.CandidateMerger;
import com.nexus.search.candidate.CandidateType;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.search.candidate.SearchSignals;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeterministicContextRankerTestFileTest {

    private static final String WEIGHT_REASON = "fichier de test : poids 0.50 appliqué à chaque contribution";

    private final DeterministicContextRanker ranker = new DeterministicContextRanker();

    @Test
    void halvesEveryContributionOfATestFileAndSaysSo() {
        RankedCandidate ranked = rank("order service", file("OrderServiceTest.java", 1.0d)
                .inCategory(FileCategory.TEST)).getFirst();

        assertEquals(0.20d, ranked.score(), 0.000001d);
        assertEquals(0.20d, ranked.components().get(SearchSignals.LEXICAL), 0.000001d);
        assertEquals(
                List.of("correspondance lexicale BM25: 1.000 -> +0.200", WEIGHT_REASON),
                ranked.reasons());
    }

    @ParameterizedTest
    @ValueSource(strings = {"SOURCE", "RESOURCE", "DOCUMENTATION", "OTHER"})
    void keepsTheScoreOfEveryOtherCategory(String category) {
        RankedCandidate ranked = rank("order service", file("OrderService.java", 1.0d)
                .inCategory(FileCategory.valueOf(category))).getFirst();

        assertEquals(0.40d, ranked.score(), 0.000001d);
        assertEquals(1, ranked.reasons().size());
    }

    @Test
    void ranksProductionCodeBeforeATestThatMatchesBetter() {
        List<RankedCandidate> ranked = rank(
                "order service",
                file("OrderServiceTest.java", 1.0d).inCategory(FileCategory.TEST),
                file("OrderService.java", 0.6d));

        assertEquals("file:OrderService.java", ranked.getFirst().candidate().id());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "OrderServiceTest",
            "orderservicetest",
            "OrderServiceTest.java",
            "src/test/java/demo/OrderServiceTest.java",
            "why does OrderServiceTest fail",
            "look at OrderServiceTest.",
            "OrderServiceTest#rejectsAnEmptyOrder",
            "OrderServiceTest.rejectsAnEmptyOrder",
            "why does com.x.OrderServiceTest fail"})
    void aQueryThatNamesTheTestKeepsItFirst(String query) {
        List<RankedCandidate> ranked = rank(
                query,
                file("OrderServiceTest.java", 1.0d).inCategory(FileCategory.TEST),
                file("notes.md", 0.9d));

        assertEquals("file:OrderServiceTest.java", ranked.getFirst().candidate().id());
        assertEquals(0.40d, ranked.getFirst().score(), 0.000001d);
        assertTrue(ranked.getFirst().reasons()
                .contains("fichier de test visé par la requête : poids de test non appliqué"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "rejectsAnEmptyOrder",
            "demo.OrderServiceTest#rejectsAnEmptyOrder()",
            "demo.OrderServiceTest.rejectsAnEmptyOrder",
            "OrderServiceTest#rejectsAnEmptyOrder",
            "see OrderServiceTest.rejectsAnEmptyOrder() please"})
    void aQueryThatIsTheExactIdentifierOfATestSymbolKeepsIt(String query) {
        RankedCandidate ranked = rank(query, symbol("rejectsAnEmptyOrder")).getFirst();

        assertEquals(0.30d, ranked.score(), 0.000001d);
    }

    @Test
    void anOrdinaryWordInASentenceDoesNotTargetATestFileOfThatName() {
        RankedCandidate ranked = rank("how does search work", file("search.py", 1.0d)
                .inCategory(FileCategory.TEST)).getFirst();

        assertEquals(0.20d, ranked.score(), 0.000001d);
        assertTrue(ranked.reasons().contains(WEIGHT_REASON));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SymlinkSupport#create", "why does SymlinkSupport.create fail"})
    void aMemberOfAHelperWithoutATestNameIsTargetedThroughItsType(String query) {
        SearchCandidate helper = new SearchCandidate(
                "symbol:SymlinkSupport.java:demo.SymlinkSupport#create()",
                CandidateType.SYMBOL,
                Path.of("SymlinkSupport.java"),
                new CodeSymbol(SymbolKind.METHOD, "create", "demo.SymlinkSupport#create()", "void create()", 1, 2),
                "create",
                Map.of(SearchSignals.SYMBOL_EXACT, 1.0d)).inCategory(FileCategory.TEST);

        assertEquals(0.30d, rank(query, helper).getFirst().score(), 0.000001d);
    }

    @ParameterizedTest
    @ValueSource(strings = {"StoreIT", "test_parser", "parser_test", "order.spec", "order.test", "OrderTests"})
    void aTestNameInASentenceTargetsItsFile(String stem) {
        RankedCandidate ranked = rank("why does " + stem + " fail", file(stem + ".x", 1.0d)
                .inCategory(FileCategory.TEST)).getFirst();

        assertEquals(0.40d, ranked.score(), 0.000001d);
    }

    @ParameterizedTest
    @ValueSource(strings = {"latest", "contest", "attestation", "testing"})
    void aWordThatMerelyContainsTestDoesNotTargetItsFile(String stem) {
        RankedCandidate ranked = rank("show the " + stem + " result", file(stem + ".java", 1.0d)
                .inCategory(FileCategory.TEST)).getFirst();

        assertEquals(0.20d, ranked.score(), 0.000001d);
    }

    @Test
    void mergingKeepsTheTestMark() {
        SearchCandidate unmarked = file("OrderServiceTest.java", 1.0d);
        CandidateMerger merger = new CandidateMerger();

        assertTrue(merger.merge(unmarked, unmarked.inCategory(FileCategory.TEST)).testFile());
        assertTrue(merger.merge(unmarked.inCategory(FileCategory.TEST), unmarked).testFile());
    }

    private List<RankedCandidate> rank(String query, SearchCandidate... candidates) {
        return ranker.rank(new RankingRequest(query, 10, true), List.of(candidates));
    }

    private static SearchCandidate file(String name, double lexical) {
        return new SearchCandidate(
                "file:" + name,
                CandidateType.FILE,
                Path.of(name),
                null,
                name,
                Map.of(SearchSignals.LEXICAL, lexical));
    }

    private static SearchCandidate symbol(String name) {
        String qualifiedName = "demo.OrderServiceTest#" + name + "()";
        return new SearchCandidate(
                "symbol:OrderServiceTest.java:" + qualifiedName,
                CandidateType.SYMBOL,
                Path.of("OrderServiceTest.java"),
                new CodeSymbol(SymbolKind.METHOD, name, qualifiedName, "void " + name + "()", 1, 2),
                name,
                Map.of(SearchSignals.SYMBOL_EXACT, 1.0d)).inCategory(FileCategory.TEST);
    }
}
