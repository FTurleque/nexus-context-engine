package com.nexus.context;

import com.nexus.context.model.GitCacheStatistics;
import com.nexus.security.PublicDiagnosticPolicy;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Métadonnées d'un contexte fédéré ; même règle de filtrage que {@link ContextMetadata}. Le nombre de projets, de
 * projets sans élément et le total des budgets candidats se déduisent des collections.
 *
 * @param projectIds projets du scope, dans l'ordre du scope
 * @param starvedProjects noms des projets sans élément retenu, dans l'ordre du scope
 * @param gitContextCache {@code null} hors {@code explain}, ou quand aucun provider n'a de cache
 */
public record FederatedContextMetadata(
        List<String> projectIds,
        ProjectBudgets budgets,
        RefillTotals refill,
        List<String> starvedProjects,
        int crossProjectDeduplicatedItems,
        String mergePolicy,
        String nativeSourceScope,
        ContextWork work,
        GitCacheStatistics gitContextCache) {

    public FederatedContextMetadata {
        projectIds = List.copyOf(projectIds);
        Objects.requireNonNull(budgets, "budgets");
        Objects.requireNonNull(refill, "refill");
        starvedProjects = List.copyOf(starvedProjects);
        Objects.requireNonNull(mergePolicy, "mergePolicy");
        Objects.requireNonNull(nativeSourceScope, "nativeSourceScope");
        Objects.requireNonNull(work, "work");
    }

    /** Copie dont chaque texte est filtré par {@code policy}. */
    public FederatedContextMetadata filtered(PublicDiagnosticPolicy policy) {
        return new FederatedContextMetadata(
                policy.texts(projectIds),
                budgets.filtered(policy),
                refill,
                policy.texts(starvedProjects),
                crossProjectDeduplicatedItems,
                policy.text(mergePolicy),
                policy.text(nativeSourceScope),
                work,
                gitContextCache);
    }

    /** Budgets et consommation de chaque projet, par identifiant de projet. */
    public record ProjectBudgets(
            SortedMap<String, Integer> allocated,
            SortedMap<String, Integer> candidate,
            int candidateOverfetchFactor,
            SortedMap<String, Integer> localTokens,
            SortedMap<String, Integer> localItems,
            SortedMap<String, Integer> selectedTokens,
            SortedMap<String, Integer> selectedItems) {
        public ProjectBudgets {
            allocated = sorted(allocated);
            candidate = sorted(candidate);
            localTokens = sorted(localTokens);
            localItems = sorted(localItems);
            selectedTokens = sorted(selectedTokens);
            selectedItems = sorted(selectedItems);
        }

        /** Somme des budgets candidats des projets. */
        public int candidateTotal() {
            return candidate.values().stream().mapToInt(Integer::intValue).sum();
        }

        private ProjectBudgets filtered(PublicDiagnosticPolicy policy) {
            return new ProjectBudgets(policy.keys(allocated), policy.keys(candidate), candidateOverfetchFactor,
                    policy.keys(localTokens), policy.keys(localItems), policy.keys(selectedTokens),
                    policy.keys(selectedItems));
        }

        private static SortedMap<String, Integer> sorted(Map<String, Integer> values) {
            return Collections.unmodifiableSortedMap(new TreeMap<>(values));
        }
    }

    /** Redistribution du budget libéré après le plancher équitable. */
    public record RefillTotals(int tokens, int items, int unusedTokens) {
    }
}
