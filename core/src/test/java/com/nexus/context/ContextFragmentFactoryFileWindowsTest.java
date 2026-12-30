package com.nexus.context;

import com.nexus.context.model.ContextFragment;
import com.nexus.context.model.ContextItem;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import com.nexus.ranking.RankedCandidate;
import com.nexus.search.candidate.CandidateType;
import com.nexus.search.candidate.LineRange;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.testsupport.LogCapture;
import com.nexus.token.TokenEstimator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Découpage d'un fichier sans candidat symbole : fichier entier sous le seuil plein, sinon fenêtres
 * autour des termes de la requête, fusionnées et plafonnées, avec repli sur le début du fichier
 * (capacité OpenSpec {@code context-file-fragments}).
 *
 * <p>Estimateur de tokens : un token par caractère. Avec un budget de 1 000 tokens, le seuil plein vaut
 * {@code max(120, min(800, 1000 / 4))} = 250 tokens ; les fichiers de plusieurs centaines de lignes de
 * ces fixtures le dépassent largement.</p>
 */
class ContextFragmentFactoryFileWindowsTest {

    private static final int BUDGET = 1_000;
    private static final String TERM = "needle";
    private static final String FILLER = "padding";
    private static final String TOKEN = "token";
    private static final String TOKEN_ROTATION_QUERY = "token rotation";

    @TempDir
    Path temporaryDirectory;

    @Test
    void smallFileBelowTheFullFileThresholdIsServedWhole() throws IOException {
        Path source = write("Small.txt", lines(10, Set.of(), "short"));

        List<ContextFragment> fragments = fragments(source, TERM, 4_000);

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 1, 10);
    }

    @Test
    void termInTheMiddleOpensOneWindowOfFiveLinesEachSide() throws IOException {
        Path source = write("Middle.txt", lines(200, Set.of(100), "padding", "refreshToken"));

        List<ContextFragment> fragments = fragments(source, "refreshtoken", BUDGET);

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 95, 105);
        assertTrue(fragments.getFirst().content().contains("refreshToken"));
    }

    @Test
    void termsNearTheEdgesAreClampedToTheFirstAndLastLine() throws IOException {
        Path source = write("Edges.txt", lines(200, Set.of(2, 199), "padding"));

        List<ContextFragment> fragments = fragments(source, TERM, BUDGET);

        assertEquals(2, fragments.size());
        assertRange(fragments.get(0), 1, 7);
        assertRange(fragments.get(1), 194, 200);
    }

    @Test
    void termsOnTheFirstAndLastLineAreClampedToTheFile() throws IOException {
        Path source = write("Bounds.txt", lines(200, Set.of(1, 200), "padding"));

        List<ContextFragment> fragments = fragments(source, TERM, BUDGET);

        assertEquals(2, fragments.size());
        assertRange(fragments.get(0), 1, 6);
        assertRange(fragments.get(1), 195, 200);
    }

    @Test
    void aSingleCharacterTermIsIgnored() throws IOException {
        Path source = write("OneChar.txt", lines(200, Set.of(), "xray"));

        List<ContextFragment> fragments = fragments(source, "x zz", BUDGET);

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 1, 40);
    }

    @Test
    void termsAreMatchedWithoutRegardToCase() throws IOException {
        Path source = write("Case.txt", lines(200, Set.of(80), "padding", "NEEDLE"));

        List<ContextFragment> fragments = fragments(source, "Needle", BUDGET);

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 75, 85);
    }

    @Test
    void overlappingWindowsAreMergedIntoOneFragment() throws IOException {
        Path source = write("Overlap.txt", lines(200, Set.of(50, 56), "padding"));

        List<ContextFragment> fragments = fragments(source, TERM, BUDGET);

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 45, 61);
    }

    @Test
    void contiguousWindowsAreMergedIntoOneFragment() throws IOException {
        Path source = write("Contiguous.txt", lines(200, Set.of(50, 61), "padding"));

        List<ContextFragment> fragments = fragments(source, TERM, BUDGET);

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 45, 66);
    }

    @Test
    void separatedWindowsStayDistinct() throws IOException {
        Path source = write("Separated.txt", lines(200, Set.of(50, 62), "padding"));

        List<ContextFragment> fragments = fragments(source, TERM, BUDGET);

        assertEquals(2, fragments.size());
        assertRange(fragments.get(0), 45, 55);
        assertRange(fragments.get(1), 57, 67);
    }

    @Test
    void onlyTheFirstFourDistantMatchingLinesOpenAWindow() throws IOException {
        Path source = write("Five.txt", lines(300, Set.of(20, 80, 140, 200, 260), "padding"));

        List<ContextFragment> fragments = fragments(source, TERM, BUDGET);

        assertEquals(4, fragments.size());
        assertRange(fragments.get(0), 15, 25);
        assertRange(fragments.get(1), 75, 85);
        assertRange(fragments.get(2), 135, 145);
        assertRange(fragments.get(3), 195, 205);
        assertTrue(fragments.stream().noneMatch(fragment -> contains(fragment, 260)));
    }

    @Test
    void closeMatchesCountTowardsTheCapBeforeMerging() throws IOException {
        Path source = write("Close.txt", lines(300, Set.of(20, 21, 22, 23, 200), "padding"));

        List<ContextFragment> fragments = fragments(source, TERM, BUDGET);

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 15, 28);
        assertFalse(contains(fragments.getFirst(), 200));
    }

    @Test
    void withoutAnyMatchTheFirstFortyLinesAreServed() throws IOException {
        Path source = write("NoMatch.txt", lines(200, Set.of(), "padding"));

        List<ContextFragment> fragments = fragments(source, TERM, BUDGET);

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 1, 40);
    }

    @Test
    void aBetterScoredLineFurtherDownReplacesTheLowestTiedLine() throws IOException {
        Path source = write("Better.txt", content(300, FILLER,
                Map.of(20, TOKEN, 40, TOKEN, 60, TOKEN, 80, TOKEN, 250, "token rotation")));

        List<ContextFragment> fragments = fragments(source, TOKEN_ROTATION_QUERY, BUDGET);

        assertEquals(4, fragments.size());
        assertRange(fragments.get(0), 15, 25);
        assertRange(fragments.get(1), 35, 45);
        assertRange(fragments.get(2), 55, 65);
        assertRange(fragments.get(3), 245, 255);
    }

    @Test
    void repeatingATermDoesNotRaiseTheScoreOfALine() throws IOException {
        String repeated = "token token token";
        Path source = write("Repeated.txt", content(300, FILLER,
                Map.of(20, repeated, 60, repeated, 100, repeated, 140, repeated, 250, "rotation token")));

        List<ContextFragment> fragments = fragments(source, TOKEN_ROTATION_QUERY, BUDGET);

        assertEquals(4, fragments.size());
        assertRange(fragments.get(2), 95, 105);
        assertRange(fragments.get(3), 245, 255);
    }

    @Test
    void frenchStopWordsDoNotOpenAWindow() throws IOException {
        Map<Integer, String> marked = new HashMap<>(IntStream.rangeClosed(1, 10).boxed()
                .collect(Collectors.toMap(line -> line, line -> line % 2 == 0 ? "de" : "le")));
        marked.put(150, "budget");
        Path source = write("French.txt", content(300, FILLER, marked));

        List<ContextFragment> fragments = fragments(source, "le budget de contexte", BUDGET);

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 145, 155);
    }

    @Test
    void aQueryMadeOnlyOfStopWordsKeepsItsTerms() throws IOException {
        Path source = write("OnlyStopWords.txt", content(200, FILLER, Map.of(100, "the")));

        List<ContextFragment> fragments = fragments(source, "the an", BUDGET);

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 95, 105);
    }

    /** Chaque ligne de remplissage contient {@code de} : seul le terme {@code deploy} peut ouvrir la fenêtre. */
    @Test
    void anIdentifierThatContainsAStopWordStillOpensItsWindow() throws IOException {
        Path source = write("Identifier.txt", content(200, "code", Map.of(100, "deploy")));

        List<ContextFragment> fragments = fragments(source, "de deploy", BUDGET);

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 95, 105);
    }

    @Test
    void commentOpensAWindowInAnEnglishQuery() throws IOException {
        Path source = write("EnglishComment.txt", content(200, FILLER, Map.of(100, "comment")));

        List<ContextFragment> fragments = fragments(source, "strip the comment", BUDGET);

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 95, 105);
    }

    @Test
    void commentDoesNotOpenAWindowInAFrenchQuestion() throws IOException {
        Map<Integer, String> marked = new HashMap<>(IntStream.rangeClosed(1, 10).boxed()
                .collect(Collectors.toMap(line -> line, line -> "comment")));
        marked.put(150, "budget");
        Path source = write("FrenchComment.txt", content(300, FILLER, marked));

        List<ContextFragment> fragments = fragments(source, "comment calculer le budget", BUDGET);

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 145, 155);
    }

    @Test
    void explainedWindowsGiveTheMatchingAndRetainedLineCounts() throws IOException {
        List<ContextItem> items = selectedItems(sevenMatches(), true);

        assertEquals(4, items.size());
        for (ContextItem item : items) {
            assertEquals(List.of("fixture", "fenêtres : 4 ligne(s) retenue(s) sur 7"), item.reasons());
        }
    }

    @Test
    void windowsAreNotExplainedWithoutExplain() throws IOException {
        List<ContextItem> items = selectedItems(sevenMatches(), false);

        assertEquals(4, items.size());
        for (ContextItem item : items) {
            assertEquals(List.of(), item.reasons());
        }
    }

    @Test
    void aFragmentThatIsNotAWindowCarriesNoWindowReason() throws IOException {
        Path whole = write("Whole.txt", lines(10, Set.of(5), "short"));
        Path fallback = write("Fallback.txt", lines(200, Set.of(), "padding"));

        assertEquals(List.of("fixture"), fragments(whole, TERM, 4_000).getFirst().reasons());
        assertEquals(List.of("fixture"), fragments(fallback, TERM, BUDGET).getFirst().reasons());
    }

    @Test
    void aTermWithoutDiacriticsOpensTheWindowOfAnAccentedLineServedAsWritten() throws IOException {
        assertWindowAround100("La Rédaction des secrets", "redaction");
    }

    @Test
    void anAccentedTermOpensTheWindowOfALineWithoutDiacritics() throws IOException {
        assertWindowAround100("La redaction des secrets", "RÉDACTION");
    }

    @Test
    void composedAndDecomposedFormsOpenTheSameWindow() throws IOException {
        String composed = "rédaction";
        String decomposed = Normalizer.normalize(composed, Normalizer.Form.NFD);

        assertWindowAround100(decomposed, composed);
        assertWindowAround100(composed, decomposed);
    }

    /** « sûr » n'est pas le mot vide « sur » : la requête garde ce terme, puis le compare sans accent. */
    @Test
    void anAccentedTermIsNotDroppedAsTheStopWordItFoldsTo() throws IOException {
        assertWindowAround100("un canal sûr", "sûr absent");
    }

    @Test
    void twoFormsOfTheSameTermCountOnce() throws IOException {
        Path source = write("Forms.txt", content(300, FILLER,
                Map.of(20, TOKEN, 60, TOKEN, 100, TOKEN, 140, TOKEN, 250, "dépôt")));

        List<ContextFragment> fragments = fragments(source, "token dépôt depot", BUDGET);

        assertRange(fragments.getLast(), 135, 145);
    }

    @Test
    void theHundredAndTwentyEighthTermIsScoredWithoutDiagnostic() throws IOException {
        Path source = write("Terms.txt", content(200, FILLER, Map.of(100, "term128x")));

        var result = materialize(source, distinctTerms(128), text -> text.length(), unlimited());

        assertRange(result.fragments().getFirst(), 95, 105);
        assertEquals(List.of(), result.diagnostics());
    }

    @Test
    void termsBeyondTheLimitAreIgnoredWithOneDiagnostic() throws IOException {
        Path source = write("Terms.txt", content(200, FILLER, Map.of(100, "term129x")));

        var result = materialize(source, distinctTerms(129), text -> text.length(), unlimited());

        assertRange(result.fragments().getFirst(), 1, 40);
        assertEquals(List.of("CONTEXT_QUERY_TERM_LIMIT: fenêtres choisies avec les 128 premiers termes de la requête,"
                + " 1 terme(s) ignoré(s)"), result.diagnostics());
    }

    @Test
    void aFileThatBecameBinaryAfterItsIndexingIsRefused() throws IOException {
        Path source = write("Replaced.txt", "needle\0binaire");

        var result = materialize(source, TERM, text -> text.length(), unlimited());

        assertEquals(List.of(), result.fragments());
        assertEquals(1, result.diagnostics().size());
        assertTrue(result.diagnostics().getFirst().startsWith("CONTEXT_READ_REFUSED"),
                result.diagnostics().getFirst());
        assertFalse(result.diagnostics().getFirst().contains(temporaryDirectory.toString()));
    }

    @Test
    void theTermLimitIsNotReportedWhenNoWindowIsChosen() throws IOException {
        Path source = write("Short.txt", FILLER);

        assertEquals(List.of(),
                materialize(source, distinctTerms(129), text -> text.length(), unlimited()).diagnostics());
    }

    @Test
    void theMaterializationDeadlineStopsTheScoringOfLines() throws IOException {
        Path source = write("Deadline.txt", lines(200, Set.of(100), FILLER));
        AtomicLong clock = new AtomicLong();
        ContextMaterializationBudget budget = new ContextMaterializationBudget(
                new ContextMaterializationLimits(1_000_000L, 10, 5L), clock::get);

        // L'estimation du fichier entier précède la notation : elle consomme ici tout le délai.
        var result = materialize(source, TERM, text -> {
            clock.addAndGet(5_000_000L);
            return text.length();
        }, budget);

        assertEquals(List.of(), result.fragments());
        assertEquals(1, result.diagnostics().size());
        assertTrue(result.diagnostics().getFirst().startsWith("CONTEXT_READ_REFUSED"),
                result.diagnostics().getFirst());
    }

    @Test
    void withoutAnyMatchTheRangeOfTheSemanticSegmentIsServed() throws IOException {
        Path source = write("Semantic.txt", lines(3_000, Set.of(), FILLER));

        List<ContextFragment> fragments = semanticFragments(source, new LineRange(2_400, 2_650));

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 2_400, 2_650);
        assertTrue(fragments.getFirst().content().startsWith(FILLER + " 2400" + System.lineSeparator()));
        assertEquals(List.of("fixture"), fragments.getFirst().reasons());
    }

    @Test
    void aMatchingLineTakesPrecedenceOverTheRangeOfTheSemanticSegment() throws IOException {
        Path source = write("SemanticMatch.txt", lines(3_000, Set.of(100), FILLER));

        List<ContextFragment> fragments = semanticFragments(source, new LineRange(2_400, 2_650));

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 95, 105);
    }

    @Test
    void aSemanticRangeBeyondTheCurrentContentFallsBackToTheFirstLines() throws IOException {
        Path source = write("Stale.txt", lines(200, Set.of(), FILLER));

        assertRange(semanticFragments(source, new LineRange(150, 200)).getFirst(), 150, 200);
        assertRange(semanticFragments(source, new LineRange(150, 201)).getFirst(), 1, 40);
    }

    @Test
    void onlyASemanticRangeBeyondTheContentIsReportedAsStale() throws IOException {
        Path empty = write("Empty.txt", "");
        Path shortened = write("Shortened.txt", "une ligne");
        try (LogCapture capture = LogCapture.attach(ContextFragmentFactory.class)) {
            assertEquals(List.of(), semanticFragments(empty, new LineRange(1, 1)));
            assertEquals(List.of(), capture.records());

            assertEquals(1, semanticFragments(shortened, new LineRange(1, 2)).size());
            assertEquals(1, capture.records().size());
            assertTrue(capture.records().getFirst().getMessage().contains("stale semantic range"));
        }
    }

    @Test
    void theRangeOfALowerRankedCandidateOfTheSameFileIsUsed() throws IOException {
        Path source = write("Ranked.txt", lines(200, Set.of(), FILLER));

        List<ContextFragment> fragments = new ContextFragmentFactory(text -> text.length()).create(project(), TERM,
                List.of(candidate(source), candidate(source, new LineRange(50, 90))), BUDGET);

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 50, 90);
    }

    @Test
    void aSegmentLargerThanTheBudgetIsTruncatedInsteadOfBeingDropped() throws IOException {
        Path source = write("Large.txt", lines(3_000, Set.of(), FILLER));

        List<ContextItem> items = selectedItems(semanticFragments(source, new LineRange(2_000, 2_900)), true);

        assertEquals(1, items.size());
        assertTrue(items.getFirst().truncated());
        assertEquals(2_000, items.getFirst().startLine());
        assertTrue(items.getFirst().endLine() > 2_000 && items.getFirst().endLine() < 2_900);
        assertTrue(items.getFirst().estimatedTokens() <= BUDGET);
    }

    private List<ContextFragment> semanticFragments(Path source, LineRange range) throws IOException {
        return new ContextFragmentFactory(text -> text.length())
                .create(project(), TERM, List.of(candidate(source, range)), BUDGET);
    }

    private static RankedCandidate candidate(Path source, LineRange range) {
        return new RankedCandidate(new SearchCandidate(
                source.toString(), CandidateType.FILE, source, null, "", Map.of(), range),
                1.0d, Map.of(), List.of("fixture"));
    }

    private void assertWindowAround100(String line, String query) throws IOException {
        Path source = write("Accents.txt", content(200, FILLER, Map.of(100, line)));

        List<ContextFragment> fragments = fragments(source, query, BUDGET);

        assertEquals(1, fragments.size());
        assertRange(fragments.getFirst(), 95, 105);
        assertTrue(fragments.getFirst().content().contains(line), "le texte servi est l'original");
    }

    /** Le suffixe évite qu'un terme soit contenu dans un autre. */
    private static String distinctTerms(int count) {
        return IntStream.rangeClosed(1, count).mapToObj(index -> "term" + index + "x")
                .collect(Collectors.joining(" "));
    }

    private static ContextMaterializationBudget unlimited() {
        return ContextMaterializationLimits.defaults().newBudget();
    }

    private ContextFragmentFactory.MaterializationResult materialize(
            Path source, String query, TokenEstimator estimator, ContextMaterializationBudget budget)
            throws IOException {
        return new ContextFragmentFactory(estimator)
                .materialize(project(), query, List.of(candidate(source)), BUDGET, budget);
    }

    private List<ContextFragment> sevenMatches() throws IOException {
        Path source = write("Seven.txt", lines(300, Set.of(20, 60, 100, 140, 180, 220, 260), "padding"));
        return fragments(source, TERM, BUDGET);
    }

    private static List<ContextItem> selectedItems(List<ContextFragment> fragments, boolean explain) {
        return new BudgetedContextSelector(CharSequence::length).select(fragments, BUDGET, explain).items();
    }

    private List<ContextFragment> fragments(Path source, String query, int tokenBudget) throws IOException {
        return new ContextFragmentFactory(text -> text.length())
                .create(project(), query, List.of(candidate(source)), tokenBudget);
    }

    private static RankedCandidate candidate(Path source) {
        SearchCandidate searchCandidate = new SearchCandidate(
                source.toString(), CandidateType.FILE, source, null, "", Map.of());
        return new RankedCandidate(searchCandidate, 1.0d, Map.of(), List.of("fixture"));
    }

    private ProjectDescriptor project() {
        return new ProjectDescriptor(
                UUID.randomUUID(),
                "fixture",
                temporaryDirectory,
                ProjectSourceType.LOCAL,
                Set.of("txt"),
                Set.of(),
                null,
                IndexStatus.READY);
    }

    private Path write(String name, String content) throws IOException {
        Path source = temporaryDirectory.resolve(name);
        Files.writeString(source, content);
        return source;
    }

    /** Fichier de {@code count} lignes ; les lignes de {@code matching} portent le terme. */
    private static String lines(int count, Set<Integer> matching, String filler) {
        return lines(count, matching, filler, TERM);
    }

    private static String lines(int count, Set<Integer> matching, String filler, String term) {
        return IntStream.rangeClosed(1, count)
                .mapToObj(line -> matching.contains(line) ? filler + " " + term + " " + line : filler + " " + line)
                .collect(Collectors.joining("\n"));
    }

    /** Fichier de {@code count} lignes de remplissage, sauf celles de {@code marked}, prises telles quelles. */
    private static String content(int count, String filler, Map<Integer, String> marked) {
        return IntStream.rangeClosed(1, count)
                .mapToObj(line -> marked.getOrDefault(line, filler))
                .collect(Collectors.joining("\n"));
    }

    private static boolean contains(ContextFragment fragment, int line) {
        return fragment.startLine() <= line && line <= fragment.endLine();
    }

    private static void assertRange(ContextFragment fragment, int startLine, int endLine) {
        assertEquals(startLine, fragment.startLine(), "début du fragment");
        assertEquals(endLine, fragment.endLine(), "fin du fragment");
    }
}
