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
 * Métadonnées d'un contexte simple, regroupées par famille : une valeur non fournie ne compile pas.
 *
 * <p>Tout texte produit par NEXUS passe par {@link #filtered} avant une sortie ; un texte ajouté ici s'ajoute
 * donc aussi au {@code filtered} de sa famille.</p>
 *
 * @param query requête du client, jamais traitée comme un diagnostic
 */
public record ContextMetadata(
        String query,
        String tokenEstimator,
        CandidateCounts candidates,
        InstructionUsage instructions,
        SkillUsage skills,
        GitUsage git,
        SelectionTotals selection,
        ContextWork work,
        SortedMap<String, List<String>> nativeCustomizationsDetected,
        List<String> materializationDiagnostics) {

    public ContextMetadata {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(tokenEstimator, "tokenEstimator");
        Objects.requireNonNull(candidates, "candidates");
        Objects.requireNonNull(instructions, "instructions");
        Objects.requireNonNull(skills, "skills");
        Objects.requireNonNull(git, "git");
        Objects.requireNonNull(selection, "selection");
        Objects.requireNonNull(work, "work");
        nativeCustomizationsDetected = sortedLists(nativeCustomizationsDetected);
        materializationDiagnostics = List.copyOf(materializationDiagnostics);
    }

    /** Copie dont les textes de NEXUS sont filtrés par {@code policy} et dont la requête est {@code clientQuery}. */
    public ContextMetadata filtered(PublicDiagnosticPolicy policy, String clientQuery) {
        SortedMap<String, List<String>> customizations = new TreeMap<>();
        policy.keys(nativeCustomizationsDetected)
                .forEach((directory, files) -> customizations.put(directory, policy.texts(files)));
        return new ContextMetadata(
                clientQuery,
                policy.text(tokenEstimator),
                candidates,
                instructions.filtered(policy),
                skills.filtered(policy),
                git.filtered(policy),
                selection,
                work,
                customizations,
                policy.texts(materializationDiagnostics));
    }

    private static SortedMap<String, List<String>> sortedLists(Map<String, List<String>> values) {
        SortedMap<String, List<String>> copy = new TreeMap<>();
        values.forEach((key, list) -> copy.put(key, List.copyOf(list)));
        return Collections.unmodifiableSortedMap(copy);
    }

    /** Candidats de la recherche et fragments de tâche, à chaque étape. */
    public record CandidateCounts(
            int ranked,
            int sourceEligible,
            long documentation,
            int materializedFragments,
            int crossSourceDeduplicatedFragments,
            int fragmentsAfterCrossSourceDeduplication,
            int mergedFragments) {
    }

    /** Instructions natives découvertes et retenues. */
    public record InstructionUsage(
            List<String> providers,
            int sourcesDiscovered,
            List<String> sourcesDeduplicated,
            int budget,
            int selectedItems,
            int selectedTokens) {
        public InstructionUsage {
            providers = List.copyOf(providers);
            sourcesDeduplicated = List.copyOf(sourcesDeduplicated);
        }

        private InstructionUsage filtered(PublicDiagnosticPolicy policy) {
            return new InstructionUsage(policy.texts(providers), sourcesDiscovered,
                    policy.texts(sourcesDeduplicated), budget, selectedItems, selectedTokens);
        }
    }

    /** Skills découverts, activés et retenus. */
    public record SkillUsage(
            List<String> providers,
            int discovered,
            List<String> deduplicated,
            List<String> diagnostics,
            List<String> matched,
            List<String> activated,
            int resourcesDiscovered,
            int budget,
            int selectedItems,
            int selectedTokens,
            List<String> selected,
            boolean executed) {
        public SkillUsage {
            providers = List.copyOf(providers);
            deduplicated = List.copyOf(deduplicated);
            diagnostics = List.copyOf(diagnostics);
            matched = List.copyOf(matched);
            activated = List.copyOf(activated);
            selected = List.copyOf(selected);
        }

        private SkillUsage filtered(PublicDiagnosticPolicy policy) {
            return new SkillUsage(policy.texts(providers), discovered, policy.texts(deduplicated),
                    policy.texts(diagnostics), policy.texts(matched), policy.texts(activated), resourcesDiscovered,
                    budget, selectedItems, selectedTokens, policy.texts(selected), executed);
        }
    }

    /**
     * Contexte Git découvert et retenu.
     *
     * @param cache {@code null} hors {@code explain}, ou quand le provider n'a pas de cache
     */
    public record GitUsage(
            String provider,
            boolean enabled,
            boolean repositoryAvailable,
            List<String> diagnostics,
            int commitsInspected,
            int relatedCommits,
            int coChangeLinks,
            int budget,
            int selectedItems,
            int selectedTokens,
            GitCacheStatistics cache) {
        public GitUsage {
            Objects.requireNonNull(provider, "provider");
            diagnostics = List.copyOf(diagnostics);
        }

        private GitUsage filtered(PublicDiagnosticPolicy policy) {
            return new GitUsage(policy.text(provider), enabled, repositoryAvailable, policy.texts(diagnostics),
                    commitsInspected, relatedCommits, coChangeLinks, budget, selectedItems, selectedTokens, cache);
        }
    }

    /** Totaux de la sélection finale. */
    public record SelectionTotals(
            int selectedItems,
            int excludedItems,
            int truncatedItems,
            int availableEstimatedTokens,
            int selectedEstimatedTokens,
            double reductionRatio) {
        public SelectionTotals {
            if (!Double.isFinite(reductionRatio)) {
                throw new IllegalArgumentException("reductionRatio must be finite");
            }
        }
    }
}
