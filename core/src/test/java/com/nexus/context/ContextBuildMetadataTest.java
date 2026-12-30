package com.nexus.context;

import com.nexus.context.ContextFragmentFactory.MaterializationResult;
import com.nexus.context.ContextMetadata.CandidateCounts;
import com.nexus.context.ContextMetadata.GitUsage;
import com.nexus.context.ContextMetadata.InstructionUsage;
import com.nexus.context.ContextMetadata.SelectionTotals;
import com.nexus.context.ContextMetadata.SkillUsage;
import com.nexus.context.ContextPipelineState.Completion;
import com.nexus.context.ContextPipelineState.NativeSources;
import com.nexus.context.ContextPipelineState.Selections;
import com.nexus.context.ContextPipelineState.TaskFragments;
import com.nexus.context.model.ContextFragment;
import com.nexus.context.model.ContextItem;
import com.nexus.context.model.ContextSelectionResult;
import com.nexus.context.source.ContextSourceDescriptor;
import com.nexus.context.source.ContextSourceDiscoveryResult;
import com.nexus.context.source.ContextSourceScope;
import com.nexus.context.source.git.GitContextResult;
import com.nexus.context.source.skill.ActivatedSkill;
import com.nexus.context.source.skill.SkillActivationResult;
import com.nexus.context.source.skill.SkillDescriptor;
import com.nexus.context.source.skill.SkillDiscoveryResult;
import com.nexus.context.source.skill.SkillMatch;
import com.nexus.context.source.skill.SkillResourceDescriptor;
import com.nexus.context.source.skill.SkillResourceType;
import com.nexus.ranking.RankedCandidate;
import com.nexus.search.candidate.CandidateType;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.token.HeuristicTokenEstimator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static java.util.Collections.nCopies;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Producteur des métadonnées : chaque compteur a une valeur propre, deux compteurs intervertis se voient. */
class ContextBuildMetadataTest {

    private static final Path PATH = Path.of("a.md");

    @Test
    void everyCounterReachesItsOwnComponent() {
        List<RankedCandidate> filtered = new ArrayList<>(nCopies(3, candidate(CandidateType.DOCUMENTATION)));
        filtered.addAll(nCopies(34, candidate(CandidateType.FILE)));
        var fragment = new ContextFragment(CandidateType.FILE, PATH, null, 1, 1, "x", 0.0d, Map.of(), List.of());
        TaskFragments task = new TaskFragments(new MaterializationResult(nCopies(29, fragment), List.of()),
                nCopies(24, fragment), nCopies(19, fragment));
        SkillDescriptor skill = skill("found", 13);
        NativeSources sources = new NativeSources(
                new ContextSourceDiscoveryResult(nCopies(7, instruction()), List.of("instruction-dup")), List.of(),
                new SkillDiscoveryResult(List.of(skill, skill("other", 2)), List.of("skill-dup"), List.of("found-diag")),
                List.of(new SkillMatch(skill("matched", 0), 1.0d, List.of())),
                new SkillActivationResult(
                        List.of(new ActivatedSkill(skill("activated", 0), 1.0d, "x", List.of())), List.of("active-diag")),
                new GitContextResult(List.of(), true, false, 43, 17, 11, List.of("git-diag")));
        Selections selections = new Selections(101, selection(4, 5, 201, 61), 103, selection(1, 6, 202, 67),
                107, selection(9, 8, 203, 71), new ContextSelectionResult(items(10), nCopies(12, "x"), 200, 50, 14));

        ContextMetadata metadata = new ContextBuildMetadata(new HeuristicTokenEstimator(), List.of(), List.of(), null)
                .metadata(new ContextRequest(UUID.randomUUID(), "q", 100, Set.of(), Map.of(), true),
                        nCopies(41, candidate(CandidateType.FILE)), filtered, sources, task, selections,
                        new Completion(Map.of(), ContextMetadataFixtures.neutral().work(), List.of()));

        assertEquals(new CandidateCounts(41, 37, 3L, 29, 5, 24, 19), metadata.candidates());
        assertEquals(new InstructionUsage(List.of(), 7, List.of("instruction-dup"), 101, 4, 61),
                metadata.instructions());
        assertEquals(new SkillUsage(List.of(), 2, List.of("skill-dup"), List.of("found-diag", "active-diag"),
                List.of("matched"), List.of("activated"), 15, 103, 1, 67, List.of("a.md"), false), metadata.skills());
        assertEquals(new GitUsage("", true, false, List.of("git-diag"), 43, 17, 11, 107, 9, 71, null), metadata.git());
        assertEquals(new SelectionTotals(10, 12, 14, 200, 50, 0.75d), metadata.selection());
    }

    @ParameterizedTest
    @ValueSource(doubles = {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
    void aReductionRatioThatIsNotFiniteIsRefused(double ratio) {
        assertThrows(IllegalArgumentException.class, () -> new SelectionTotals(0, 0, 0, 0, 0, ratio));
    }

    private static RankedCandidate candidate(CandidateType type) {
        return new RankedCandidate(new SearchCandidate("id", type, PATH, null, "x", Map.of()), 0.0d, Map.of(), List.of());
    }

    private static ContextSourceDescriptor instruction() {
        return new ContextSourceDescriptor("id", CandidateType.INSTRUCTION, "p", "o", PATH,
                ContextSourceScope.values()[0], List.of(), 0, "x", Map.of(), List.of());
    }

    private static SkillDescriptor skill(String name, int resources) {
        return new SkillDescriptor(name, "p", name, "d", PATH, PATH, null, null, Map.of(), List.of(),
                nCopies(resources, new SkillResourceDescriptor(PATH, SkillResourceType.values()[0], 0L)), 0, List.of());
    }

    private static ContextSelectionResult selection(int items, int truncated, int available, int selected) {
        return new ContextSelectionResult(items(items), List.of(), available, selected, truncated);
    }

    private static List<ContextItem> items(int count) {
        return nCopies(count,
                new ContextItem(CandidateType.FILE, PATH, null, 1, 1, "x", 0.0d, Map.of(), List.of(), 1, false));
    }
}
