package com.nexus.context;

import com.nexus.context.ContextPipelineState.NativeSources;
import com.nexus.context.ContextPipelineState.Selections;
import com.nexus.context.model.ContextFragment;
import com.nexus.context.model.ContextItem;
import com.nexus.context.source.git.GitContextResult;
import com.nexus.context.source.skill.SkillActivationResult;
import com.nexus.search.candidate.CandidateType;
import com.nexus.security.redaction.OversizedSecretException;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Sources sans budget : rien n'est servi, l'exclusion est expliquée et le contenu compté est redigé. */
class ContextBudgetAllocatorTest {

    /** Le budget des instructions vaut au moins 24 tokens : à ce total, elles peuvent tout prendre. */
    private static final int WHOLE_BUDGET = 24;
    /** Git demande un budget total d'au moins 500 tokens. */
    private static final int BELOW_GIT_BUDGET = 499;

    @Test
    void instructionsThatTakeTheWholeBudgetExcludeTheTaskWithAReason() {
        ContextFragment instruction = fragment(CandidateType.INSTRUCTION, "AGENTS.md", "i".repeat(WHOLE_BUDGET));
        List<ContextFragment> task = List.of(
                fragment(CandidateType.FILE, "src/A.java", "aaaa"), fragment(CandidateType.FILE, "src/B.java", "bb"));

        Selections explained = select(WHOLE_BUDGET, true, List.of(instruction), noGit(), task, unlimited());

        assertEquals(List.of(Path.of("AGENTS.md")), paths(explained));
        assertEquals(WHOLE_BUDGET, explained.combined().selectedEstimatedTokens());
        assertEquals(WHOLE_BUDGET + 6, explained.combined().availableEstimatedTokens());
        assertEquals(0, explained.combined().truncatedItems());
        assertEquals(List.of(
                "%s exclu : budget épuisé pour contexte de tâche".formatted(Path.of("src/A.java")),
                "%s exclu : budget épuisé pour contexte de tâche".formatted(Path.of("src/B.java"))),
                explained.combined().excluded());

        Selections silent = select(WHOLE_BUDGET, false, List.of(instruction), noGit(), task, unlimited());

        assertEquals(List.of(), silent.combined().excluded());
        assertEquals(WHOLE_BUDGET + 6, silent.combined().availableEstimatedTokens());
        assertEquals(paths(explained), paths(silent));
    }

    @Test
    void oneTokenLeftByTheInstructionsStillGoesThroughTheSelection() {
        ContextFragment instruction = fragment(CandidateType.INSTRUCTION, "AGENTS.md", "i".repeat(WHOLE_BUDGET - 1));

        Selections selections = select(WHOLE_BUDGET, true, List.of(instruction), noGit(),
                List.of(fragment(CandidateType.FILE, "src/A.java", "a")), unlimited());

        assertEquals(List.of(Path.of("AGENTS.md"), Path.of("src/A.java")), paths(selections));
        assertEquals(List.of(), selections.combined().excluded());
    }

    @Test
    void gitWithoutBudgetIsExcludedWithAReason() {
        GitContextResult git = git(List.of(fragment(CandidateType.GIT, "historique", "commit")));

        Selections selections = select(BELOW_GIT_BUDGET, true, List.of(), git, List.of(), unlimited());

        assertEquals(0, selections.gitBudget());
        assertEquals(List.of(), selections.gitSelection().items());
        assertEquals(6, selections.gitSelection().availableEstimatedTokens());
        assertEquals(List.of("historique exclu : budget épuisé pour contexte Git"),
                selections.combined().excluded());
        assertEquals(List.of(), select(BELOW_GIT_BUDGET, false, List.of(), git, List.of(), unlimited())
                .combined().excluded());

        Selections served = select(BELOW_GIT_BUDGET + 1, true, List.of(), git, List.of(), unlimited());
        assertEquals(List.of(Path.of("historique")), paths(served));
    }

    @Test
    void contentWithoutBudgetIsRedactedBeforeItIsCountedAndAnOversizedSecretIsRefused() {
        String secret = "FAKE".repeat(4);
        String oversized = "FAKE".repeat(1_250);
        GitContextResult git = git(List.of(
                fragment(CandidateType.GIT, "trop-long", "password = \"" + oversized + "\""),
                fragment(CandidateType.GIT, "masque", "password = \"" + secret + "\"")));

        Selections explained = select(BELOW_GIT_BUDGET, true, List.of(), git, List.of(), unlimited());

        assertEquals(List.of(
                "trop-long exclu : " + OversizedSecretException.PUBLIC_REASON,
                "masque exclu : budget épuisé pour contexte Git"), explained.combined().excluded());
        assertEquals("password = \"[REDACTED]\"".length(), explained.combined().availableEstimatedTokens());
        assertEquals(List.of(), select(BELOW_GIT_BUDGET, false, List.of(), git, List.of(), unlimited())
                .combined().excluded());
    }

    @Test
    void anElapsedDelayStopsTheRedactionAndCountsTheRemainingFragments() {
        AtomicLong clock = new AtomicLong();
        ContextMaterializationBudget budget = new ContextMaterializationBudget(
                new ContextMaterializationLimits(1_000_000L, 10, 5L), clock::get);
        GitContextResult git = git(List.of(
                fragment(CandidateType.GIT, "premier", "a"),
                fragment(CandidateType.GIT, "deuxieme", "b"),
                fragment(CandidateType.GIT, "troisieme", "c")));

        // L'estimation du premier fragment consomme tout le délai : les deux suivants ne sont pas redigés.
        Selections selections = new ContextBudgetAllocator(new BudgetedContextSelector(CharSequence::length), text -> {
            clock.addAndGet(5_000_000L);
            return text.length();
        }).select(request(BELOW_GIT_BUDGET, true), sources(List.of(), git), List.of(), budget);

        assertEquals(List.of("premier exclu : budget épuisé pour contexte Git"), selections.combined().excluded());
        assertEquals(1, selections.combined().availableEstimatedTokens());
        assertEquals(2, budget.drainUnredacted());
    }

    private static Selections select(int tokenBudget, boolean explain, List<ContextFragment> instructions,
            GitContextResult git, List<ContextFragment> task, ContextMaterializationBudget budget) {
        return new ContextBudgetAllocator(new BudgetedContextSelector(CharSequence::length), CharSequence::length)
                .select(request(tokenBudget, explain), sources(instructions, git), task, budget);
    }

    private static ContextRequest request(int tokenBudget, boolean explain) {
        return new ContextRequest(new UUID(0L, 1L), "requête", tokenBudget, Set.of(), Map.of(), explain);
    }

    private static NativeSources sources(List<ContextFragment> instructions, GitContextResult git) {
        return new NativeSources(null, instructions, null, List.of(),
                new SkillActivationResult(List.of(), List.of()), git);
    }

    private static GitContextResult noGit() {
        return GitContextResult.disabled("désactivé");
    }

    private static GitContextResult git(List<ContextFragment> fragments) {
        return new GitContextResult(fragments, true, true, 1, 1, 0, List.of());
    }

    private static ContextMaterializationBudget unlimited() {
        return ContextMaterializationLimits.defaults().newBudget();
    }

    private static ContextFragment fragment(CandidateType type, String path, String content) {
        return new ContextFragment(type, Path.of(path), null, 1, 1, content, 1.0d, Map.of(), List.of());
    }

    private static List<Path> paths(Selections selections) {
        return selections.combined().items().stream().map(ContextItem::path).toList();
    }
}
