package com.nexus.exposure;

import com.nexus.context.ContextMaterializationBudget;
import com.nexus.context.ContextMaterializationLimits;
import com.nexus.context.ContextMetadata;
import com.nexus.context.ContextMetadata.CandidateCounts;
import com.nexus.context.ContextMetadata.GitUsage;
import com.nexus.context.ContextMetadata.InstructionUsage;
import com.nexus.context.ContextMetadata.SelectionTotals;
import com.nexus.context.ContextMetadata.SkillUsage;
import com.nexus.context.FederatedContextMetadata;
import com.nexus.context.FederatedContextMetadata.ProjectBudgets;
import com.nexus.context.FederatedContextMetadata.RefillTotals;
import com.nexus.context.model.GitCacheStatistics;
import com.nexus.context.source.ContextDiscoveryBudget;
import com.nexus.context.source.ContextDiscoveryLimits;

/**
 * Copie des métadonnées internes d'un bundle, déjà filtrées par {@link PublicContextPolicy}, vers les records plats
 * de {@link PublicOutput}. Le compilateur vérifie que chaque composante publique reçoit une valeur ; les arguments
 * suivent l'ordre des composantes, et {@code ContextMetadataReferenceTest} repère deux valeurs interverties.
 *
 * <p>Le record « expliqué » n'est rendu que si les compteurs du cache Git sont présents (BE-0070).</p>
 */
final class ContextMetadataProjection {

    private ContextMetadataProjection() {
    }

    static PublicOutput.ContextMetadata context(ContextMetadata metadata) {
        return metadata.git().cache() == null ? standard(metadata) : explained(metadata);
    }

    static PublicOutput.FederatedContextMetadata federated(FederatedContextMetadata metadata) {
        return metadata.gitContextCache() == null ? standard(metadata) : explained(metadata);
    }

    private static PublicOutput.StandardContextMetadata standard(ContextMetadata metadata) {
        CandidateCounts candidates = metadata.candidates();
        InstructionUsage instructions = metadata.instructions();
        SkillUsage skills = metadata.skills();
        GitUsage git = metadata.git();
        SelectionTotals selection = metadata.selection();
        return new PublicOutput.StandardContextMetadata(
                selection.availableEstimatedTokens(), candidates.crossSourceDeduplicatedFragments(),
                candidates.documentation(), selection.excludedItems(), git.budget(), git.coChangeLinks(),
                git.commitsInspected(), git.diagnostics(), git.enabled(), git.provider(), git.relatedCommits(),
                git.repositoryAvailable(), git.selectedItems(), git.selectedTokens(), instructions.budget(),
                instructions.providers(), instructions.selectedItems(), instructions.selectedTokens(),
                candidates.materializedFragments(), candidates.mergedFragments(),
                metadata.nativeCustomizationsDetected(), limits(metadata.work().discoveryLimits()),
                work(metadata.work().discoveryWork()), instructions.sourcesDeduplicated(),
                instructions.sourcesDiscovered(), metadata.query(), candidates.ranked(), selection.reductionRatio(),
                selection.selectedEstimatedTokens(), selection.selectedItems(), skills.budget(), skills.diagnostics(),
                skills.providers(), skills.resourcesDiscovered(), skills.selectedItems(), skills.selectedTokens(),
                skills.activated(), skills.deduplicated(), skills.discovered(), skills.executed(), skills.matched(),
                skills.selected(), candidates.sourceEligible(), candidates.fragmentsAfterCrossSourceDeduplication(),
                metadata.materializationDiagnostics(), limits(metadata.work().materializationLimits()),
                work(metadata.work().materializationWork()), metadata.tokenEstimator(), selection.truncatedItems());
    }

    private static PublicOutput.ExplainedContextMetadata explained(ContextMetadata metadata) {
        CandidateCounts candidates = metadata.candidates();
        InstructionUsage instructions = metadata.instructions();
        SkillUsage skills = metadata.skills();
        GitUsage git = metadata.git();
        SelectionTotals selection = metadata.selection();
        return new PublicOutput.ExplainedContextMetadata(
                selection.availableEstimatedTokens(), candidates.crossSourceDeduplicatedFragments(),
                candidates.documentation(), selection.excludedItems(), git.budget(), git.coChangeLinks(),
                git.commitsInspected(), cache(git.cache()), git.diagnostics(), git.enabled(), git.provider(),
                git.relatedCommits(), git.repositoryAvailable(), git.selectedItems(), git.selectedTokens(),
                instructions.budget(), instructions.providers(), instructions.selectedItems(),
                instructions.selectedTokens(), candidates.materializedFragments(), candidates.mergedFragments(),
                metadata.nativeCustomizationsDetected(), limits(metadata.work().discoveryLimits()),
                work(metadata.work().discoveryWork()), instructions.sourcesDeduplicated(),
                instructions.sourcesDiscovered(), metadata.query(), candidates.ranked(), selection.reductionRatio(),
                selection.selectedEstimatedTokens(), selection.selectedItems(), skills.budget(), skills.diagnostics(),
                skills.providers(), skills.resourcesDiscovered(), skills.selectedItems(), skills.selectedTokens(),
                skills.activated(), skills.deduplicated(), skills.discovered(), skills.executed(), skills.matched(),
                skills.selected(), candidates.sourceEligible(), candidates.fragmentsAfterCrossSourceDeduplication(),
                metadata.materializationDiagnostics(), limits(metadata.work().materializationLimits()),
                work(metadata.work().materializationWork()), metadata.tokenEstimator(), selection.truncatedItems());
    }

    private static PublicOutput.StandardFederatedContextMetadata standard(FederatedContextMetadata metadata) {
        ProjectBudgets budgets = metadata.budgets();
        RefillTotals refill = metadata.refill();
        return new PublicOutput.StandardFederatedContextMetadata(
                budgets.allocated(), budgets.candidate(), budgets.candidateOverfetchFactor(),
                budgets.candidateTotal(), metadata.crossProjectDeduplicatedItems(), budgets.localItems(),
                budgets.localTokens(), metadata.mergePolicy(), limits(metadata.work().discoveryLimits()),
                work(metadata.work().discoveryWork()), metadata.nativeSourceScope(), metadata.projectIds().size(),
                metadata.projectIds(), refill.items(), refill.tokens(), budgets.selectedItems(),
                budgets.selectedTokens(), metadata.starvedProjects().size(), metadata.starvedProjects(),
                limits(metadata.work().materializationLimits()), work(metadata.work().materializationWork()),
                refill.unusedTokens());
    }

    private static PublicOutput.ExplainedFederatedContextMetadata explained(FederatedContextMetadata metadata) {
        ProjectBudgets budgets = metadata.budgets();
        RefillTotals refill = metadata.refill();
        return new PublicOutput.ExplainedFederatedContextMetadata(
                budgets.allocated(), budgets.candidate(), budgets.candidateOverfetchFactor(),
                budgets.candidateTotal(), metadata.crossProjectDeduplicatedItems(), cache(metadata.gitContextCache()),
                budgets.localItems(), budgets.localTokens(), metadata.mergePolicy(),
                limits(metadata.work().discoveryLimits()), work(metadata.work().discoveryWork()),
                metadata.nativeSourceScope(), metadata.projectIds().size(), metadata.projectIds(), refill.items(),
                refill.tokens(), budgets.selectedItems(), budgets.selectedTokens(), metadata.starvedProjects().size(),
                metadata.starvedProjects(), limits(metadata.work().materializationLimits()),
                work(metadata.work().materializationWork()), refill.unusedTokens());
    }

    private static PublicOutput.GitContextCache cache(GitCacheStatistics cache) {
        return new PublicOutput.GitContextCache(
                cache.capacity(), cache.entries(), cache.evictions(), cache.hits(), cache.misses());
    }

    private static PublicOutput.NativeDiscoveryLimits limits(ContextDiscoveryLimits limits) {
        return new PublicOutput.NativeDiscoveryLimits(limits.maxVisitedEntries(), limits.maxCandidateResources(),
                limits.maxCumulativeBytes(), limits.maxElapsedMillis());
    }

    private static PublicOutput.NativeDiscoveryWork work(ContextDiscoveryBudget.Snapshot work) {
        return new PublicOutput.NativeDiscoveryWork(work.visitedEntries(), work.candidateResources(),
                work.cumulativeBytes(), work.elapsedMillis());
    }

    private static PublicOutput.TaskMaterializationLimits limits(ContextMaterializationLimits limits) {
        return new PublicOutput.TaskMaterializationLimits(
                limits.maxCumulativeBytes(), limits.maxOpenedFiles(), limits.maxDurationMillis());
    }

    private static PublicOutput.TaskMaterializationWork work(ContextMaterializationBudget.Snapshot work) {
        return new PublicOutput.TaskMaterializationWork(work.openedFiles(), work.cumulativeBytes(),
                work.remainingBytes(), work.remainingFiles(), work.elapsedMillis(), work.remainingDurationMillis());
    }
}
