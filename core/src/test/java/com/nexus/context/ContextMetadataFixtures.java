package com.nexus.context;

import com.nexus.context.ContextMetadata.CandidateCounts;
import com.nexus.context.ContextMetadata.GitUsage;
import com.nexus.context.ContextMetadata.InstructionUsage;
import com.nexus.context.ContextMetadata.SelectionTotals;
import com.nexus.context.ContextMetadata.SkillUsage;
import com.nexus.context.FederatedContextMetadata.ProjectBudgets;
import com.nexus.context.FederatedContextMetadata.RefillTotals;
import com.nexus.context.model.GitCacheStatistics;
import com.nexus.context.source.ContextDiscoveryLimits;

import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

/** Métadonnées d'un test qui construit un bundle : compteurs nuls, bornes par défaut sans travail consommé. */
public final class ContextMetadataFixtures {

    private static final GitCacheStatistics UNUSED_CACHE = new GitCacheStatistics(1, 0, 0, 0, 0);

    private ContextMetadataFixtures() {
    }

    /** Textes et listes vides. */
    public static ContextMetadata neutral() {
        return context("", "", List.of(), List.of(), null);
    }

    public static ContextMetadata withGitCache(GitCacheStatistics cache) {
        return context("", "", List.of(), List.of(), cache);
    }

    public static ContextMetadata withReadDiagnostics(List<String> diagnostics) {
        return context("", "", List.of(), diagnostics, null);
    }

    /** Chaque texte de NEXUS, dans une liste ou en clé d'une map, vaut {@code text}. */
    public static ContextMetadata withEveryText(String query, String text) {
        return context(query, text, List.of(text), List.of(text), UNUSED_CACHE);
    }

    /** Textes, listes et budgets vides. */
    public static FederatedContextMetadata neutralFederated() {
        return federated("", List.of(), null);
    }

    /** Chaque texte de NEXUS, dans une liste ou en clé d'une map, vaut {@code text}. */
    public static FederatedContextMetadata federatedWithEveryText(String text) {
        return federated(text, List.of(text), UNUSED_CACHE);
    }

    private static ContextMetadata context(
            String query, String text, List<String> texts, List<String> readDiagnostics, GitCacheStatistics cache) {
        SortedMap<String, List<String>> customizations = new TreeMap<>();
        texts.forEach(key -> customizations.put(key, texts));
        return new ContextMetadata(query, text,
                new CandidateCounts(0, 0, 0L, 0, 0, 0, 0),
                new InstructionUsage(texts, 0, texts, 0, 0, 0),
                new SkillUsage(texts, 0, texts, texts, texts, texts, 0, 0, 0, 0, texts, false),
                new GitUsage(text, false, false, texts, 0, 0, 0, 0, 0, 0, cache),
                new SelectionTotals(0, 0, 0, 0, 0, 0.0d),
                unusedWork(), customizations, readDiagnostics);
    }

    private static FederatedContextMetadata federated(String text, List<String> texts, GitCacheStatistics cache) {
        SortedMap<String, Integer> budgets = new TreeMap<>();
        texts.forEach(key -> budgets.put(key, 0));
        return new FederatedContextMetadata(texts,
                new ProjectBudgets(budgets, budgets, 0, budgets, budgets, budgets, budgets),
                new RefillTotals(0, 0, 0), texts, 0, text, text, unusedWork(), cache);
    }

    private static ContextWork unusedWork() {
        return ContextWork.of(
                ContextDiscoveryLimits.defaults().newBudget(), ContextMaterializationLimits.defaults().newBudget());
    }
}
