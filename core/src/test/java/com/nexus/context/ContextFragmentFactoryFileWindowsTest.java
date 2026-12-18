package com.nexus.context;

import com.nexus.context.model.ContextFragment;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import com.nexus.ranking.RankedCandidate;
import com.nexus.search.candidate.CandidateType;
import com.nexus.search.candidate.SearchCandidate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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

    private List<ContextFragment> fragments(Path source, String query, int tokenBudget) throws IOException {
        SearchCandidate searchCandidate = new SearchCandidate(
                source.toString(), CandidateType.FILE, source, null, "", Map.of());
        RankedCandidate ranked = new RankedCandidate(searchCandidate, 1.0d, Map.of(), List.of("fixture"));
        return new ContextFragmentFactory(text -> text.length()).create(project(), query, List.of(ranked), tokenBudget);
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

    private static boolean contains(ContextFragment fragment, int line) {
        return fragment.startLine() <= line && line <= fragment.endLine();
    }

    private static void assertRange(ContextFragment fragment, int startLine, int endLine) {
        assertEquals(startLine, fragment.startLine(), "début du fragment");
        assertEquals(endLine, fragment.endLine(), "fin du fragment");
    }
}
