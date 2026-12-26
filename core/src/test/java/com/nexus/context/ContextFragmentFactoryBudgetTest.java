package com.nexus.context;

import com.nexus.context.model.ContextFragment;
import com.nexus.context.model.ContextSelectionResult;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import com.nexus.ranking.RankedCandidate;
import com.nexus.search.candidate.CandidateType;
import com.nexus.search.candidate.SearchCandidate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ordre de lecture des candidats quand le budget de matérialisation ne suffit pas à tous. */
class ContextFragmentFactoryBudgetTest {

    @TempDir
    Path temporaryDirectory;

    private Path root;

    @BeforeEach
    void createProject() throws Exception {
        root = temporaryDirectory.toRealPath();
    }

    @Test
    void aCandidateTooLargeForTheRemainingBytesLeavesItsPlaceToTheNext() throws Exception {
        write("a.json", "x".repeat(60));
        write("b.json", "y".repeat(41));
        write("c.json", "z".repeat(41));
        write("Geant.java", "class Geant { }".concat(" ".repeat(25)));
        ContextMaterializationBudget budget = new ContextMaterializationLimits(100L).newBudget();

        var result = materialize(budget, "a.json", "b.json", "c.json", "Geant.java");

        assertEquals(List.of("a.json", "Geant.java"), paths(result), "40 octets restants, 40 lus, 41 passés");
        assertEquals(1, result.diagnostics().size(), result.diagnostics().toString());
        assertTrue(result.diagnostics().getFirst().contains("2 candidat(s) non lu(s)"), result.diagnostics().toString());
        assertEquals(2, budget.snapshot().openedFiles());
    }

    @Test
    void anExhaustedFileBudgetStopsAndCountsTheUnreadCandidates() throws Exception {
        for (String name : List.of("a.txt", "b.txt", "c.txt", "d.txt")) {
            write(name, name);
        }

        var result = materialize(new ContextMaterializationLimits(1_000L, 1, 1_000L).newBudget(),
                "a.txt", "b.txt", "c.txt", "d.txt");

        assertEquals(List.of("a.txt"), paths(result));
        assertEquals(1, result.diagnostics().size());
        assertTrue(result.diagnostics().getFirst().contains("3 candidat(s) non lu(s)"), result.diagnostics().toString());
    }

    @Test
    void theLineLimitIsCheckedBeforeTheRedaction() throws Exception {
        // Une valeur trop longue ferait échouer la redaction : seul un contrôle antérieur nomme les lignes.
        write("lignes.txt", "password = \"" + "a".repeat(2_000_000) + "\"\n" + "x\n".repeat(100_000));

        var result = materialize(ContextMaterializationLimits.defaults().newBudget(), "lignes.txt");

        assertEquals(List.of(), paths(result));
        assertEquals(1, result.diagnostics().size());
        assertTrue(result.diagnostics().getFirst().contains("Trop de lignes"), result.diagnostics().toString());
    }

    @Test
    void theSelectionStopsRedactingWhenTheDelayIsOver() {
        AtomicLong seconds = new AtomicLong();
        ContextMaterializationBudget budget = new ContextMaterializationBudget(
                new ContextMaterializationLimits(1_000L, 10, 3_000L), () -> seconds.getAndIncrement() * 1_000_000_000L);
        List<ContextFragment> fragments = Stream.of(1, 2, 3, 4, 5).map(this::fragment).toList();

        ContextSelectionResult selection = new BudgetedContextSelector(CharSequence::length)
                .select(fragments, 1_000, true, budget);

        assertEquals(List.of("f5.txt", "f4.txt", "f3.txt"),
                selection.items().stream().map(item -> item.path().toString()).toList());
        assertEquals(2, budget.drainUnredacted());
        assertEquals(0, budget.drainUnredacted());
    }

    @Test
    void aDelayAlreadyOverStillKeepsTheBestFragment() {
        AtomicLong seconds = new AtomicLong();
        ContextMaterializationBudget budget = new ContextMaterializationBudget(
                new ContextMaterializationLimits(1_000L, 10, 1_000L), () -> seconds.getAndAdd(60) * 1_000_000_000L);

        ContextSelectionResult selection = new BudgetedContextSelector(CharSequence::length)
                .select(List.of(fragment(1), fragment(2)), 1_000, true, budget);

        assertEquals(List.of("f2.txt"), selection.items().stream().map(item -> item.path().toString()).toList());
        assertEquals(1, budget.drainUnredacted());
    }

    private ContextFragment fragment(int score) {
        Path path = Path.of("f" + score + ".txt");
        return new ContextFragment(
                CandidateType.FILE, path, null, 1, 1, "f" + score, score, Map.of(), List.of("fixture"));
    }

    private void write(String name, String content) throws Exception {
        Files.writeString(root.resolve(name), content);
    }

    private ContextFragmentFactory.MaterializationResult materialize(
            ContextMaterializationBudget budget, String... names) throws Exception {
        ProjectDescriptor project = new ProjectDescriptor(UUID.randomUUID(), "budget-fixture", root,
                ProjectSourceType.LOCAL, Set.of("java"), Set.of(), null, IndexStatus.READY);
        List<RankedCandidate> candidates = Stream.of(names)
                .map(name -> new SearchCandidate(
                        "fixture:" + name, CandidateType.FILE, Path.of(name), null, "fixture", Map.of()))
                .map(candidate -> new RankedCandidate(candidate, 1.0d, Map.of(), List.of("fixture")))
                .toList();
        return new ContextFragmentFactory(CharSequence::length).materialize(project, "geant", candidates, 1_000, budget);
    }

    private static List<String> paths(ContextFragmentFactory.MaterializationResult result) {
        return result.fragments().stream().map(fragment -> fragment.path().toString()).toList();
    }
}
