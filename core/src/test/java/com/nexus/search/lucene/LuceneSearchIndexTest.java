package com.nexus.search.lucene;

import com.nexus.search.SearchIndexWrites;
import com.nexus.config.NexusPaths;
import com.nexus.index.CodeSymbol;
import com.nexus.index.FileCategory;
import com.nexus.index.SymbolKind;
import com.nexus.search.LexicalSearchHit;
import com.nexus.security.redaction.RedactedTextFixtures;
import com.nexus.security.redaction.SensitiveContentRedactor;
import com.nexus.index.SearchDocument;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.MultiTerms;
import org.apache.lucene.index.TermsEnum;
import org.apache.lucene.store.FSDirectory;
import org.apache.lucene.util.BytesRef;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LuceneSearchIndexTest {

    private static final String HOME = "analysis-home";

    @TempDir
    Path temporaryDirectory;

    @Test
    void excludesSingleUniqueTermEvenWhenItMatchesSeveralFields() throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(new NexusPaths(temporaryDirectory.resolve("nexus-home")));
        UUID projectId = UUID.randomUUID();
        SearchIndexWrites.rebuild(index, projectId, List.of(
                document("orchard-only.md", "orchard orchard orchard unrelated"),
                document("compass-guide.md", "orchard compass")));
        List<LexicalSearchHit> hits = index.search(projectId, "orchard-compass", 10);

        assertFalse(hits.isEmpty());
        assertEquals("compass-guide.md", hits.getFirst().relativePath());
        assertTrue(hits.stream().noneMatch(hit -> "orchard-only.md".equals(hit.relativePath())));
    }

    @Test
    void keepsPartialRecallForQueriesLongerThanTwoUniqueTerms() throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(new NexusPaths(temporaryDirectory.resolve("nexus-home")));
        UUID projectId = UUID.randomUUID();
        SearchIndexWrites.rebuild(index, projectId, List.of(
                document("two-terms.md", "layered boundary"),
                document("one-term.md", "layered layered layered")));
        List<LexicalSearchHit> hits = index.search(projectId, "layered boundary ports", 10);

        assertFalse(hits.isEmpty());
        assertEquals("two-terms.md", hits.getFirst().relativePath());
        assertTrue(hits.stream().noneMatch(hit -> "one-term.md".equals(hit.relativePath())));
    }

    @Test
    void leavesSingleTermQueriesUnchanged() throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(new NexusPaths(temporaryDirectory.resolve("nexus-home")));
        UUID projectId = UUID.randomUUID();
        SearchIndexWrites.rebuild(index, projectId, List.of(document("singleton.md", "singleton")));
        List<LexicalSearchHit> hits = index.search(projectId, "singleton", 10);

        assertEquals(1, hits.size());
        assertEquals("singleton.md", hits.getFirst().relativePath());
    }

    @Test
    void doesNotRedactAgainContentMarkedAtTheCurrentPolicyButRedactsOtherMarks() throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(new NexusPaths(temporaryDirectory.resolve("marked-home")));
        UUID projectId = UUID.randomUUID();
        String text = "password=\"forgedmarkedvalue2026\"; markerword";
        SearchIndexWrites.rebuild(index, projectId, List.of(
                SearchDocument.redacted("trusted.md", "markdown", FileCategory.DOCUMENTATION,
                        RedactedTextFixtures.forged(text, SensitiveContentRedactor.POLICY_VERSION), List.of()),
                SearchDocument.redacted("stale.md", "markdown", FileCategory.DOCUMENTATION,
                        RedactedTextFixtures.forged(text, "secret-redaction-v0"), List.of()),
                document("raw.md", text),
                SearchDocument.redacted("pipeline.md", "markdown", FileCategory.DOCUMENTATION,
                        SensitiveContentRedactor.redactMarked(text), List.of())));

        List<String> paths = index.search(projectId, "forgedmarkedvalue2026", 10).stream()
                .map(LexicalSearchHit::relativePath)
                .toList();

        assertEquals(List.of("trusted.md"), paths, "seul le contenu marqué à la version courante est indexé tel quel");
        assertEquals(4, index.search(projectId, "markerword", 10).size());
    }

    @Test
    void redactsSensitiveContentBeforeBuildingInvertedTerms() throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(new NexusPaths(temporaryDirectory.resolve("redacted-home")));
        UUID projectId = UUID.randomUUID();
        SearchIndexWrites.rebuild(index, projectId, List.of(document(
                "secret.md",
                "password=\"uniquesecretvalue2026\"; searchableMarker remains visible")));

        assertTrue(index.search(projectId, "uniquesecretvalue2026", 10).isEmpty());
        assertEquals(1, index.search(projectId, "searchableMarker", 10).size());
    }

    @Test
    void boundsHighCardinalityQueriesInsteadOfTriggeringTooManyClauses() throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(new NexusPaths(temporaryDirectory.resolve("bounded-home")));
        UUID projectId = UUID.randomUUID();
        SearchIndexWrites.rebuild(index, projectId, List.of(document("bounded.md", "q0 q1 q2")));
        String query = IntStream.range(0, 1_500)
                .mapToObj(indexValue -> "q" + indexValue)
                .collect(Collectors.joining(" "));

        List<LexicalSearchHit> hits = assertDoesNotThrow(() -> index.search(projectId, query, 10));

        assertFalse(hits.isEmpty());
        assertEquals("bounded.md", hits.getFirst().relativePath());
        assertEquals(128, LuceneSearchIndex.MAX_ANALYZED_QUERY_TERMS);
    }

    @Test
    void boundsRepeatedSingleTermQueriesWithoutPassingTheRawQueryToLucene() throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(new NexusPaths(temporaryDirectory.resolve("repeated-home")));
        UUID projectId = UUID.randomUUID();
        SearchIndexWrites.rebuild(index, projectId, List.of(document("repeated.md", "alpha")));

        String query = "alpha ".repeat(1_100);

        List<LexicalSearchHit> hits = assertDoesNotThrow(() -> index.search(projectId, query, 10));

        assertEquals(1, hits.size());
        assertEquals("repeated.md", hits.getFirst().relativePath());
    }

    @Test
    void deleteClosesTheCachedReaderAndLeavesTheOtherProjects() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("delete-home"));
        UUID removed = UUID.randomUUID();
        UUID kept = UUID.randomUUID();
        try (PersistentLuceneSearchIndex index = new PersistentLuceneSearchIndex(paths)) {
            for (UUID project : List.of(removed, kept)) {
                SearchIndexWrites.rebuild(index, project, List.of(document("cache.md", "cache")));
                assertEquals(1, index.search(project, "cache", 5).size());
            }
            assertEquals(2, index.cachedProjectCount());

            index.delete(removed);

            assertEquals(1, index.cachedProjectCount());
            assertFalse(Files.exists(paths.projectLuceneIndex(removed)));
            assertFalse(index.isPresent(removed));
            assertEquals(List.of(), index.search(removed, "cache", 5));
            assertEquals(1, index.search(kept, "cache", 5).size());
            assertDoesNotThrow(() -> index.delete(removed));
        }
    }

    @Test
    void closesAllHandlesAfterRebuildAndSearch() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("lifecycle-home"));
        LuceneSearchIndex index = new LuceneSearchIndex(paths);
        UUID projectId = UUID.randomUUID();
        SearchIndexWrites.rebuild(index, projectId, List.of(document("lifecycle.md", "lifecycle resource handles")));
        assertEquals(1, index.search(projectId, "lifecycle", 10).size());

        deleteTree(paths.projectLuceneIndex(projectId));
        assertFalse(Files.exists(paths.projectLuceneIndex(projectId)));
    }

    private static void deleteTree(Path root) throws Exception {
        try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }

    @Test
    void excludesOnlyTheDocumentWhoseSecretExceedsTheRedactionBound() throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(new NexusPaths(temporaryDirectory.resolve("oversized-home")));
        UUID projectId = UUID.randomUUID();
        String oversized = "password = \"" + "x".repeat(5_000) + "\" oversizedMarker";

        SearchIndexWrites.rebuild(index, projectId, List.of(document("big.md", oversized), document("small.md", "visibleMarker")));
        assertEquals(1, index.search(projectId, "visibleMarker", 10).size());
        assertTrue(index.search(projectId, "oversizedMarker", 10).isEmpty());

        SearchIndexWrites.applyChanges(index, projectId, List.of(document("small.md", oversized)), java.util.Set.of());
        assertTrue(index.search(projectId, "visibleMarker", 10).isEmpty());
        assertTrue(index.search(projectId, "oversizedMarker", 10).isEmpty());
    }

    @Test
    void persistentPresenceProbeOpensNoReaderOutsideTheCache() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("presence-home"));
        UUID projectId = UUID.randomUUID();
        try (PersistentLuceneSearchIndex index = new PersistentLuceneSearchIndex(paths)) {
            // Répertoire absent : « absent » sans erreur.
            assertFalse(index.isPresent(projectId));
            assertFalse(index.isPresent(UUID.randomUUID()));

            SearchIndexWrites.rebuild(index, projectId, List.of(document("guide.md", "orchard compass")));

            // Sonde répétée sans reader en cache : dernier commit lu, aucun DirectoryReader ouvert.
            assertTrue(index.isPresent(projectId));
            assertTrue(index.isPresent(projectId));
            assertEquals(0, index.openedReaderCount());

            // Une recherche ouvre le reader en cache une fois ; les sondes suivantes le réutilisent.
            assertEquals(1, index.search(projectId, "orchard", 5).size());
            assertEquals(1, index.openedReaderCount());
            assertTrue(index.isPresent(projectId));
            assertTrue(index.isPresent(projectId));
            assertEquals(1, index.openedReaderCount());
        }
    }

    @Test
    void redactionPolicyCheckRejectsMissingOrObsoleteCommitPolicy() {
        assertFalse(LuceneSearchIndex.hasCurrentRedactionPolicy(java.util.Map.of()));
        assertFalse(LuceneSearchIndex.hasCurrentRedactionPolicy(
                java.util.Map.of("nexus.redaction.policy", "obsolete-policy")));
    }

    @Test
    void commitCheckRequiresTheRedactionPolicyAndTheAnalysisVersion() {
        String policyKey = "nexus.redaction.policy";
        String analysisKey = "nexus.lexical.analysis";
        String policy = SensitiveContentRedactor.POLICY_VERSION;
        String analysis = NexusTextAnalyzer.LEXICAL_ANALYSIS_VERSION;

        assertTrue(LuceneSearchIndex.hasCurrentVersions(Map.of(policyKey, policy, analysisKey, analysis)));
        assertFalse(LuceneSearchIndex.hasCurrentVersions(Map.of(policyKey, policy)));
        assertFalse(LuceneSearchIndex.hasCurrentVersions(Map.of(policyKey, policy, analysisKey, "obsolete-analysis")));
        assertFalse(LuceneSearchIndex.hasCurrentVersions(Map.of(analysisKey, analysis)));
    }

    @Test
    void anUnaccentedQueryFindsTheAccentedDocument() throws Exception {
        assertEquals(List.of("accented.md"), pathsFoundBy("redaction",
                document("accented.md", "guide de rédaction"), document("other.md", "guide")));
    }

    @Test
    void anAccentedQueryFindsTheUnaccentedDocumentWhateverTheCase() throws Exception {
        assertEquals(List.of("plain.md"), pathsFoundBy("Rédaction",
                document("plain.md", "guide de redaction"), document("other.md", "guide")));
    }

    @Test
    void anUnaccentedQueryFindsTheAccentedPath() throws Exception {
        assertEquals(List.of("docs/développeur/guide.md"), pathsFoundBy("developpeur",
                document("docs/développeur/guide.md", "contenu"), document("docs/user/guide.md", "contenu")));
    }

    @Test
    void aCharacterWithoutDecompositionIsNotFolded() throws Exception {
        assertEquals(List.of(), pathsFoundBy("coeur", document("ligature.md", "cœur")));
    }

    @Test
    void symbolNamesAreFoldedLikeTheContent() throws Exception {
        CodeSymbol symbol = new CodeSymbol(SymbolKind.CLASS, "CaféService", "demo.CaféService",
                "class CaféService", 1, 2);

        assertEquals(List.of("Service.java"), pathsFoundBy("cafeservice",
                new SearchDocument("Service.java", "java", FileCategory.SOURCE, "", List.of(symbol)),
                document("other.md", "contenu")));
    }

    @Test
    void theIndexHoldsTheTermsThatTheQueryAnalysisProduces() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve(HOME));
        UUID projectId = UUID.randomUUID();
        String text = "Été RÉDACTION garçon cœur OrderService 2026";
        SearchIndexWrites.rebuild(new LuceneSearchIndex(paths), projectId, List.of(document("terms.md", text)));

        Set<String> indexedTerms = new TreeSet<>();
        try (var directory = FSDirectory.open(paths.projectLuceneIndex(projectId));
             var reader = DirectoryReader.open(directory)) {
            TermsEnum terms = MultiTerms.getTerms(reader, "content").iterator();
            for (BytesRef term = terms.next(); term != null; term = terms.next()) {
                indexedTerms.add(term.utf8ToString());
            }
        }

        Set<String> queryTerms = new TreeSet<>();
        try (var analyzer = new NexusTextAnalyzer()) {
            queryTerms.addAll(LuceneSearchIndex.analyzeUniqueTerms(text, analyzer));
        }
        assertEquals(queryTerms, indexedTerms);
    }

    @Test
    void fallsBackToOneTermWhenNoDocumentHoldsTwo() throws Exception {
        List<LexicalSearchHit> hits = hitsOf("OrderService timeout",
                document("order.md", "class OrderService"), document("other.md", "unrelated"));

        assertEquals(List.of("order.md"), hits.stream().map(LexicalSearchHit::relativePath).toList());
        assertTrue(hits.getFirst().singleTermFallback());
    }

    @Test
    void doesNotFallBackWhenADocumentHoldsTwoTerms() throws Exception {
        List<LexicalSearchHit> hits = hitsOf("order timeout",
                document("both.md", "order timeout"), document("one.md", "order order order"));

        assertEquals(List.of("both.md"), hits.stream().map(LexicalSearchHit::relativePath).toList());
        assertFalse(hits.getFirst().singleTermFallback());
    }

    @Test
    void returnsNothingWhenNoTermExists() throws Exception {
        assertEquals(List.of(), hitsOf("zzalpha zzbeta", document("other.md", "unrelated")));
    }

    @Test
    void aSingleTermQueryIsNotAFallback() throws Exception {
        assertFalse(hitsOf("order", document("one.md", "order")).getFirst().singleTermFallback());
    }

    @Test
    void theFallbackKeepsTheBoundOnQueryTerms() throws Exception {
        int bound = LuceneSearchIndex.MAX_ANALYZED_QUERY_TERMS;
        String query = IntStream.rangeClosed(1, bound + 1)
                .mapToObj(rank -> "q" + rank)
                .collect(Collectors.joining(" "));

        assertEquals(List.of("last-kept.md"), pathsFoundBy(query,
                document("last-kept.md", "q" + bound), document("first-dropped.md", "q" + (bound + 1))));
    }

    @Test
    void tiedFallbackHitsAreOrderedByPath() throws Exception {
        assertEquals(List.of("a.md", "b.md", "c.md"), pathsFoundBy("order timeout",
                document("c.md", "order"), document("a.md", "order"), document("b.md", "order")));
    }

    @Test
    void theLimitCutsATieByPathWhateverTheIndexingOrder() throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(new NexusPaths(temporaryDirectory.resolve(HOME)));
        UUID projectId = UUID.randomUUID();
        SearchIndexWrites.rebuild(index, projectId, List.of(
                document("best.md", "order order order"),
                document("d.md", "order"), document("c.md", "order"),
                document("a.md", "order"), document("b.md", "order")));

        assertEquals(List.of("best.md", "a.md", "b.md"), index.search(projectId, "order", 3).stream()
                .map(LexicalSearchHit::relativePath).toList());
    }

    @Test
    void aDecomposedIdentifierIsSplitLikeItsComposedForm() throws Exception {
        String decomposed = Normalizer.normalize("créerDépôt", Normalizer.Form.NFD);

        assertEquals(List.of("decomposed.md"), pathsFoundBy("depot",
                document("decomposed.md", decomposed), document("other.md", "unrelated")));
    }

    @Test
    void composedAndDecomposedHangulAreTheSameTerm() throws Exception {
        String decomposed = Normalizer.normalize("한국어", Normalizer.Form.NFD);

        assertEquals(List.of("composed.md", "decomposed.md"), pathsFoundBy(decomposed,
                document("composed.md", "한국어"), document("decomposed.md", decomposed)));
    }

    @Test
    void theCachedReaderAppliesTheSameAnalysisAndFallback() throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve(HOME));
        UUID projectId = UUID.randomUUID();
        try (PersistentLuceneSearchIndex index = new PersistentLuceneSearchIndex(paths)) {
            SearchIndexWrites.rebuild(index, projectId, List.of(document("accented.md", "rédaction")));

            List<LexicalSearchHit> hits = index.search(projectId, "redaction timeout", 10);

            assertEquals(1, index.cachedProjectCount());
            assertEquals(new LuceneSearchIndex(paths).search(projectId, "redaction timeout", 10), hits);
            assertTrue(hits.getFirst().singleTermFallback());
        }
    }

    private List<String> pathsFoundBy(String query, SearchDocument... documents) throws Exception {
        return hitsOf(query, documents).stream().map(LexicalSearchHit::relativePath).toList();
    }

    private List<LexicalSearchHit> hitsOf(String query, SearchDocument... documents) throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(new NexusPaths(temporaryDirectory.resolve(HOME)));
        UUID projectId = UUID.randomUUID();
        SearchIndexWrites.rebuild(index, projectId, List.of(documents));
        return index.search(projectId, query, 10);
    }

    private static SearchDocument document(String relativePath, String content) {
        return new SearchDocument(relativePath, "markdown", FileCategory.DOCUMENTATION, content, List.of());
    }
}
