package com.nexus.context;

import com.nexus.context.ContextMetadata.CandidateCounts;
import com.nexus.context.ContextMetadata.GitUsage;
import com.nexus.context.ContextMetadata.InstructionUsage;
import com.nexus.context.ContextMetadata.SelectionTotals;
import com.nexus.context.ContextMetadata.SkillUsage;
import com.nexus.context.ContextPipelineState.Completion;
import com.nexus.context.ContextPipelineState.NativeSources;
import com.nexus.context.ContextPipelineState.Selections;
import com.nexus.context.ContextPipelineState.TaskFragments;
import com.nexus.context.model.ContextSelectionResult;
import com.nexus.context.source.ContextSourceProvider;
import com.nexus.context.source.git.GitContextSourceProvider;
import com.nexus.context.source.skill.SkillActivationResult;
import com.nexus.context.source.skill.SkillDiscoveryResult;
import com.nexus.context.source.skill.SkillSourceProvider;
import com.nexus.paths.RepositoryPath;
import com.nexus.ranking.RankedCandidate;
import com.nexus.search.candidate.CandidateType;
import com.nexus.token.TokenEstimator;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/** Étape interne et déterministe de construction du contexte. */
final class ContextBuildMetadata {
    private final TokenEstimator tokenEstimator;
    private final List<ContextSourceProvider> sourceProviders;
    private final List<SkillSourceProvider> skillProviders;
    private final GitContextSourceProvider gitContextProvider;

    ContextBuildMetadata(TokenEstimator estimator, List<ContextSourceProvider> sources,
            List<SkillSourceProvider> skills, GitContextSourceProvider git) {
        tokenEstimator = estimator;
        sourceProviders = List.copyOf(sources);
        skillProviders = List.copyOf(skills);
        gitContextProvider = git;
    }

    ContextMetadata metadata(ContextRequest request, List<RankedCandidate> ranked,
            List<RankedCandidate> filtered, NativeSources sources, TaskFragments task, Selections selections,
            Completion completion) {
        return new ContextMetadata(
                request.query(),
                tokenEstimator.toString(),
                candidates(ranked, filtered, task),
                instructions(sources, selections),
                skills(sources, selections),
                git(request, sources, selections),
                totals(selections.combined()),
                completion.work(),
                new TreeMap<>(completion.nativeCustomizations()),
                completion.readDiagnostics());
    }

    private static CandidateCounts candidates(
            List<RankedCandidate> ranked, List<RankedCandidate> filtered, TaskFragments task) {
        long documentation = filtered.stream()
                .filter(candidate -> candidate.candidate().type() == CandidateType.DOCUMENTATION)
                .count();
        return new CandidateCounts(ranked.size(), filtered.size(), documentation,
                task.materialization().fragments().size(), task.duplicates(), task.deduplicated().size(),
                task.merged().size());
    }

    private InstructionUsage instructions(NativeSources sources, Selections selections) {
        ContextSelectionResult selection = selections.instructionSelection();
        return new InstructionUsage(
                sourceProviders.stream().map(ContextSourceProvider::id).toList(),
                sources.nativeDiscovery().sources().size(),
                sources.nativeDiscovery().deduplicatedSources(),
                selections.instructionBudget(),
                selection.items().size(),
                selection.selectedEstimatedTokens());
    }

    private SkillUsage skills(NativeSources sources, Selections selections) {
        SkillDiscoveryResult discovery = sources.skillDiscovery();
        SkillActivationResult activation = sources.skillActivation();
        ContextSelectionResult selection = selections.skillSelection();
        List<String> diagnostics = new ArrayList<>(discovery.diagnostics());
        diagnostics.addAll(activation.diagnostics());
        return new SkillUsage(
                skillProviders.stream().map(SkillSourceProvider::id).toList(),
                discovery.skills().size(),
                discovery.deduplicatedSkills(),
                diagnostics,
                sources.skillMatches().stream().map(match -> match.skill().name()).toList(),
                activation.skills().stream().map(skill -> skill.descriptor().name()).toList(),
                discovery.skills().stream().mapToInt(skill -> skill.resources().size()).sum(),
                selections.skillBudget(),
                selection.items().size(),
                selection.selectedEstimatedTokens(),
                selection.items().stream().map(item -> RepositoryPath.encode(item.path())).toList(),
                false);
    }

    /** Les compteurs du cache Git d'un runtime longue durée ne sortent que sous {@code explain} (BE-0070). */
    private GitUsage git(ContextRequest request, NativeSources sources, Selections selections) {
        var context = sources.gitContext();
        ContextSelectionResult selection = selections.gitSelection();
        return new GitUsage(
                gitContextProvider == null ? "" : gitContextProvider.id(),
                context.enabled(),
                context.repositoryAvailable(),
                context.diagnostics(),
                context.commitsInspected(),
                context.relatedCommits(),
                context.coChangeLinks(),
                selections.gitBudget(),
                selection.items().size(),
                selection.selectedEstimatedTokens(),
                request.explain() && gitContextProvider != null
                        ? gitContextProvider.cacheStatistics().orElse(null) : null);
    }

    private static SelectionTotals totals(ContextSelectionResult combined) {
        return new SelectionTotals(combined.items().size(), combined.excluded().size(), combined.truncatedItems(),
                combined.availableEstimatedTokens(), combined.selectedEstimatedTokens(),
                reductionRatio(combined.availableEstimatedTokens(), combined.selectedEstimatedTokens()));
    }

    private static double reductionRatio(int availableTokens, int selectedTokens) {
        if (availableTokens <= 0) {
            return 0.0d;
        }
        return Math.max(0.0d, 1.0d - ((double) selectedTokens / availableTokens));
    }
}
