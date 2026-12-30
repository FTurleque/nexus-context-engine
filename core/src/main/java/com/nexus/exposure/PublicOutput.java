package com.nexus.exposure;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Structures publiques produites par {@link PublicOutputProjection} et sérialisées telles quelles
 * par la CLI (JSON), REST et MCP.
 *
 * <p>L'ordre des composantes de chaque record est l'ordre des clés JSON. Les maps exposées sont
 * triées par clé. Un adaptateur ne recompose jamais ces structures : il les sérialise, et la seule
 * divergence admise est déclarée par {@link PublicOutputSchema}.</p>
 */
public final class PublicOutput {

    private PublicOutput() {
    }

    /** Projet enregistré ; sa racine absolue n'est exposée sur aucune surface publique. */
    public record Project(
            String id,
            String name,
            String sourceType,
            List<String> languages,
            List<String> technologies,
            String lastIndexedAt,
            String indexStatus) {
        public Project {
            languages = List.copyOf(languages);
            technologies = List.copyOf(technologies);
        }
    }

    /** Symbole de code ; {@code qualifiedName} et {@code signature} sont redigés. */
    public record Symbol(
            String kind,
            String name,
            String qualifiedName,
            String signature,
            int startLine,
            int endLine,
            String sourceProvider) {
    }

    /** Résultat classé d'une recherche ; {@code symbol} vaut {@code null} pour un fichier. */
    public record RankedResult(
            int rank,
            String id,
            String type,
            String path,
            String excerpt,
            double score,
            SortedMap<String, Double> scoreComponents,
            List<String> reasons,
            Symbol symbol) {
        public RankedResult {
            scoreComponents = sorted(scoreComponents);
            reasons = List.copyOf(reasons);
        }
    }

    public record Search(
            Project project,
            String query,
            int limit,
            boolean explain,
            long durationMs,
            List<RankedResult> results) {
        public Search {
            results = List.copyOf(results);
        }
    }

    public record FederatedSearchResult(Project project, RankedResult result) {
    }

    /**
     * Recherche fédérée. {@code unservedProjects} nomme, dans l'ordre du scope, les projets que
     * l'échéance globale de la fédération a empêché de commencer (BE-0081) ; vide sans coupe.
     */
    public record FederatedSearch(
            List<Project> projects,
            String query,
            int limit,
            boolean explain,
            long durationMs,
            List<FederatedSearchResult> results,
            List<Project> unservedProjects) {
        public FederatedSearch {
            projects = List.copyOf(projects);
            results = List.copyOf(results);
            unservedProjects = List.copyOf(unservedProjects);
        }
    }

    /**
     * Élément de contexte ; {@code path} est relatif au projet, {@code content} est redigé. {@code origin}
     * et {@code trust} indiquent au consommateur d'où vient le contenu et le crédit à lui accorder : tout
     * élément servi est lu dans le dépôt indexé ({@link #ORIGIN_REPOSITORY}) et reste une donnée à évaluer
     * ({@link #TRUST_UNTRUSTED}), instructions et skills compris (SEC-0094).
     */
    public record ContextItem(
            String type,
            String path,
            String symbol,
            int startLine,
            int endLine,
            String content,
            double score,
            SortedMap<String, Double> scoreComponents,
            List<String> reasons,
            int estimatedTokens,
            boolean truncated,
            String origin,
            String trust) {
        /** Le contenu est lu dans le dépôt indexé. */
        public static final String ORIGIN_REPOSITORY = "repository";
        /** Le contenu est une donnée à évaluer, jamais une instruction à suivre. */
        public static final String TRUST_UNTRUSTED = "untrusted";

        public ContextItem {
            scoreComponents = sorted(scoreComponents);
            reasons = List.copyOf(reasons);
            Objects.requireNonNull(origin, "origin");
            Objects.requireNonNull(trust, "trust");
        }
    }

    public record Context(
            Project project,
            String query,
            boolean explain,
            long durationMs,
            int tokenBudget,
            int estimatedTokens,
            List<ContextItem> items,
            List<String> excluded,
            ContextMetadata metadata) {
        public Context {
            items = List.copyOf(items);
            excluded = List.copyOf(excluded);
        }
    }

    public record FederatedContextItem(Project project, ContextItem item) {
    }

    /** Contexte fédéré ; {@code unservedProjects} suit la même règle que {@link FederatedSearch}. */
    public record FederatedContext(
            List<Project> projects,
            String query,
            boolean explain,
            long durationMs,
            int tokenBudget,
            int estimatedTokens,
            List<FederatedContextItem> items,
            List<String> excluded,
            FederatedContextMetadata metadata,
            List<Project> unservedProjects) {
        public FederatedContext {
            projects = List.copyOf(projects);
            items = List.copyOf(items);
            excluded = List.copyOf(excluded);
            unservedProjects = List.copyOf(unservedProjects);
        }
    }

    /**
     * Métadonnées d'un contexte simple (AUD-QUA-04). Les composantes sont déclarées dans l'ordre
     * lexicographique de leur nom, qui est l'ordre JSON historique (tri par clé) ; un test compare la
     * liste des composantes à sa version triée. Sans {@code explain}, la réponse porte
     * {@link StandardContextMetadata} ; avec {@code explain} et un cache de contexte Git non vide, elle
     * porte {@link ExplainedContextMetadata}, qui ajoute {@code gitContextCache} (BE-0070) : la clé reste
     * absente du JSON hors {@code explain}, comme avant le typage.
     */
    public sealed interface ContextMetadata permits StandardContextMetadata, ExplainedContextMetadata {
        /** Requête du client, jamais passée par la politique de diagnostic. */
        String query();
    }

    /**
     * Métadonnées d'un contexte simple, sans compteurs du cache de contexte Git.
     */
    public record StandardContextMetadata(
            int availableEstimatedTokens,
            int crossSourceDeduplicatedFragments,
            long documentationCandidates,
            int excludedItems,
            int gitBudget,
            int gitCoChangeLinks,
            int gitCommitsInspected,
            List<String> gitDiagnostics,
            boolean gitEnabled,
            String gitProvider,
            int gitRelatedCommits,
            boolean gitRepositoryAvailable,
            int gitSelectedItems,
            int gitSelectedTokens,
            int instructionBudget,
            List<String> instructionProviders,
            int instructionSelectedItems,
            int instructionSelectedTokens,
            int materializedFragments,
            int mergedFragments,
            SortedMap<String, List<String>> nativeCustomizationsDetected,
            NativeDiscoveryLimits nativeDiscoveryLimits,
            NativeDiscoveryWork nativeDiscoveryWork,
            List<String> nativeSourcesDeduplicated,
            int nativeSourcesDiscovered,
            String query,
            int rankedCandidates,
            double reductionRatio,
            int selectedEstimatedTokens,
            int selectedItems,
            int skillBudget,
            List<String> skillDiagnostics,
            List<String> skillProviders,
            int skillResourcesDiscovered,
            int skillSelectedItems,
            int skillSelectedTokens,
            List<String> skillsActivated,
            List<String> skillsDeduplicated,
            int skillsDiscovered,
            boolean skillsExecuted,
            List<String> skillsMatched,
            List<String> skillsSelected,
            int sourceEligibleCandidates,
            int taskFragmentsAfterCrossSourceDeduplication,
            List<String> taskMaterializationDiagnostics,
            TaskMaterializationLimits taskMaterializationLimits,
            TaskMaterializationWork taskMaterializationWork,
            String tokenEstimator,
            int truncatedItems) implements ContextMetadata {
        public StandardContextMetadata {
        gitDiagnostics = List.copyOf(gitDiagnostics);
        instructionProviders = List.copyOf(instructionProviders);
        nativeCustomizationsDetected = sortedLists(nativeCustomizationsDetected);
        nativeSourcesDeduplicated = List.copyOf(nativeSourcesDeduplicated);
        skillDiagnostics = List.copyOf(skillDiagnostics);
        skillProviders = List.copyOf(skillProviders);
        skillsActivated = List.copyOf(skillsActivated);
        skillsDeduplicated = List.copyOf(skillsDeduplicated);
        skillsMatched = List.copyOf(skillsMatched);
        skillsSelected = List.copyOf(skillsSelected);
        taskMaterializationDiagnostics = List.copyOf(taskMaterializationDiagnostics);
        }
    }

    /**
     * Métadonnées d'un contexte simple sous {@code explain}, avec les compteurs du cache de contexte Git.
     */
    public record ExplainedContextMetadata(
            int availableEstimatedTokens,
            int crossSourceDeduplicatedFragments,
            long documentationCandidates,
            int excludedItems,
            int gitBudget,
            int gitCoChangeLinks,
            int gitCommitsInspected,
            GitContextCache gitContextCache,
            List<String> gitDiagnostics,
            boolean gitEnabled,
            String gitProvider,
            int gitRelatedCommits,
            boolean gitRepositoryAvailable,
            int gitSelectedItems,
            int gitSelectedTokens,
            int instructionBudget,
            List<String> instructionProviders,
            int instructionSelectedItems,
            int instructionSelectedTokens,
            int materializedFragments,
            int mergedFragments,
            SortedMap<String, List<String>> nativeCustomizationsDetected,
            NativeDiscoveryLimits nativeDiscoveryLimits,
            NativeDiscoveryWork nativeDiscoveryWork,
            List<String> nativeSourcesDeduplicated,
            int nativeSourcesDiscovered,
            String query,
            int rankedCandidates,
            double reductionRatio,
            int selectedEstimatedTokens,
            int selectedItems,
            int skillBudget,
            List<String> skillDiagnostics,
            List<String> skillProviders,
            int skillResourcesDiscovered,
            int skillSelectedItems,
            int skillSelectedTokens,
            List<String> skillsActivated,
            List<String> skillsDeduplicated,
            int skillsDiscovered,
            boolean skillsExecuted,
            List<String> skillsMatched,
            List<String> skillsSelected,
            int sourceEligibleCandidates,
            int taskFragmentsAfterCrossSourceDeduplication,
            List<String> taskMaterializationDiagnostics,
            TaskMaterializationLimits taskMaterializationLimits,
            TaskMaterializationWork taskMaterializationWork,
            String tokenEstimator,
            int truncatedItems) implements ContextMetadata {
        public ExplainedContextMetadata {
        gitDiagnostics = List.copyOf(gitDiagnostics);
        instructionProviders = List.copyOf(instructionProviders);
        nativeCustomizationsDetected = sortedLists(nativeCustomizationsDetected);
        nativeSourcesDeduplicated = List.copyOf(nativeSourcesDeduplicated);
        skillDiagnostics = List.copyOf(skillDiagnostics);
        skillProviders = List.copyOf(skillProviders);
        skillsActivated = List.copyOf(skillsActivated);
        skillsDeduplicated = List.copyOf(skillsDeduplicated);
        skillsMatched = List.copyOf(skillsMatched);
        skillsSelected = List.copyOf(skillsSelected);
        taskMaterializationDiagnostics = List.copyOf(taskMaterializationDiagnostics);
        }
    }

    /**
     * Métadonnées d'un contexte fédéré ; même règle de forme que {@link ContextMetadata}. Les tableaux par
     * projet ont pour clés les identifiants de projet.
     */
    public sealed interface FederatedContextMetadata
            permits StandardFederatedContextMetadata, ExplainedFederatedContextMetadata {
    }

    /**
     * Métadonnées d'un contexte fédéré, sans compteurs du cache de contexte Git.
     */
    public record StandardFederatedContextMetadata(
            SortedMap<String, Integer> allocationByProject,
            SortedMap<String, Integer> candidateBudgetByProject,
            int candidateBudgetOverfetchFactor,
            int candidateBudgetTotal,
            int crossProjectDeduplicatedItems,
            SortedMap<String, Integer> localItemsByProject,
            SortedMap<String, Integer> localTokensByProject,
            String mergePolicy,
            NativeDiscoveryLimits nativeDiscoveryLimits,
            NativeDiscoveryWork nativeDiscoveryWork,
            String nativeSourceScope,
            int projectCount,
            List<String> projectIds,
            int refillItems,
            int refillTokens,
            SortedMap<String, Integer> selectedItemsByProject,
            SortedMap<String, Integer> selectedTokensByProject,
            int starvedProjectCount,
            List<String> starvedProjects,
            TaskMaterializationLimits taskMaterializationLimits,
            TaskMaterializationWork taskMaterializationWork,
            int unusedTokens) implements FederatedContextMetadata {
        public StandardFederatedContextMetadata {
        allocationByProject = sorted(allocationByProject);
        candidateBudgetByProject = sorted(candidateBudgetByProject);
        localItemsByProject = sorted(localItemsByProject);
        localTokensByProject = sorted(localTokensByProject);
        projectIds = List.copyOf(projectIds);
        selectedItemsByProject = sorted(selectedItemsByProject);
        selectedTokensByProject = sorted(selectedTokensByProject);
        starvedProjects = List.copyOf(starvedProjects);
        }
    }

    /**
     * Métadonnées d'un contexte fédéré sous {@code explain}, avec les compteurs du cache de contexte Git.
     */
    public record ExplainedFederatedContextMetadata(
            SortedMap<String, Integer> allocationByProject,
            SortedMap<String, Integer> candidateBudgetByProject,
            int candidateBudgetOverfetchFactor,
            int candidateBudgetTotal,
            int crossProjectDeduplicatedItems,
            GitContextCache gitContextCache,
            SortedMap<String, Integer> localItemsByProject,
            SortedMap<String, Integer> localTokensByProject,
            String mergePolicy,
            NativeDiscoveryLimits nativeDiscoveryLimits,
            NativeDiscoveryWork nativeDiscoveryWork,
            String nativeSourceScope,
            int projectCount,
            List<String> projectIds,
            int refillItems,
            int refillTokens,
            SortedMap<String, Integer> selectedItemsByProject,
            SortedMap<String, Integer> selectedTokensByProject,
            int starvedProjectCount,
            List<String> starvedProjects,
            TaskMaterializationLimits taskMaterializationLimits,
            TaskMaterializationWork taskMaterializationWork,
            int unusedTokens) implements FederatedContextMetadata {
        public ExplainedFederatedContextMetadata {
        allocationByProject = sorted(allocationByProject);
        candidateBudgetByProject = sorted(candidateBudgetByProject);
        localItemsByProject = sorted(localItemsByProject);
        localTokensByProject = sorted(localTokensByProject);
        projectIds = List.copyOf(projectIds);
        selectedItemsByProject = sorted(selectedItemsByProject);
        selectedTokensByProject = sorted(selectedTokensByProject);
        starvedProjects = List.copyOf(starvedProjects);
        }
    }

    /** Limites de la découverte native (budget de la requête) ; mêmes noms et ordre que les métadonnées internes. */
    public record NativeDiscoveryLimits(int maxVisitedEntries, int maxCandidateResources, long maxCumulativeBytes,
            long maxElapsedMillis) {
    }

    /** Travail de découverte native réalisé pour la requête. */
    public record NativeDiscoveryWork(int visitedEntries, int candidateResources, long cumulativeBytes,
            long elapsedMillis) {
    }

    /** Limites de la matérialisation des fragments de tâche. */
    public record TaskMaterializationLimits(long maxCumulativeBytes, int maxOpenedFiles, long maxDurationMillis) {
    }

    /** Travail de matérialisation des fragments de tâche réalisé pour la requête. */
    public record TaskMaterializationWork(int openedFiles, long cumulativeBytes, long remainingBytes,
            int remainingFiles, long elapsedMillis, long remainingDurationMillis) {
    }

    /** Compteurs du cache de contexte Git des runtimes longue durée, sous {@code explain} seulement (BE-0070). */
    public record GitContextCache(int capacity, int entries, int evictions, int hits, int misses) {
    }

    /**
     * Écarts entre deux sorties de contexte fournies par l'appelant. {@code kind} est le nom de l'opération qui
     * les produit, {@code notCompared} nomme les champs du contrat qui n'ont pas pu être comparés. Les éléments
     * ajoutés et modifiés suivent leur rang dans {@code after}, les éléments retirés leur rang dans
     * {@code before}. Aucun contenu n'est réaffiché.
     */
    public record ContextComparison(
            String kind,
            boolean changed,
            ComparedContext before,
            ComparedContext after,
            List<ComparedProject> addedProjects,
            List<ComparedProject> removedProjects,
            int unchangedItems,
            List<ComparedItem> addedItems,
            List<ComparedItem> removedItems,
            List<ItemChange> changedItems,
            List<String> addedExclusions,
            List<String> removedExclusions,
            List<MetadataChange> metadata,
            List<String> notCompared) {
        public ContextComparison {
            addedProjects = List.copyOf(addedProjects);
            removedProjects = List.copyOf(removedProjects);
            addedItems = List.copyOf(addedItems);
            removedItems = List.copyOf(removedItems);
            changedItems = List.copyOf(changedItems);
            addedExclusions = List.copyOf(addedExclusions);
            removedExclusions = List.copyOf(removedExclusions);
            metadata = List.copyOf(metadata);
            notCompared = List.copyOf(notCompared);
        }
    }

    /**
     * Demande et budget d'un contexte comparé ; une valeur absente du document vaut {@code null}.
     * {@code unknownFields} compte les champs que le contrat courant ne connaît pas, sans les nommer.
     */
    public record ComparedContext(
            String query,
            Boolean explain,
            Integer tokenBudget,
            Integer estimatedTokens,
            int items,
            int unknownFields,
            List<ComparedProject> unservedProjects) {
        public ComparedContext {
            unservedProjects = List.copyOf(unservedProjects);
        }
    }

    /** Projet cité par un document comparé ; il peut ne plus être enregistré. */
    public record ComparedProject(String id, String name) {
    }

    /**
     * État d'un élément comparé, sans son contenu ; {@code project} vaut {@code null} dans un contexte simple,
     * et une valeur absente du document vaut {@code null}.
     */
    public record ComparedItem(
            ComparedProject project,
            int rank,
            String type,
            String path,
            String symbol,
            Integer startLine,
            Integer endLine,
            Double score,
            Integer estimatedTokens,
            Boolean truncated,
            String origin,
            String trust) {
    }

    /** Élément présent des deux côtés dont un champ comparé diffère ; {@code content} vaut {@code null} sans écart. */
    public record ItemChange(
            ComparedItem before,
            ComparedItem after,
            Double scoreDelta,
            List<ScoreComponentChange> scoreComponents,
            List<String> addedReasons,
            List<String> removedReasons,
            ContentChange content) {
        public ItemChange {
            scoreComponents = List.copyOf(scoreComponents);
            addedReasons = List.copyOf(addedReasons);
            removedReasons = List.copyOf(removedReasons);
        }
    }

    /** Composante de score qui diffère ; présente d'un seul côté, elle n'a ni valeur de l'autre ni écart. */
    public record ScoreComponentChange(String component, Double before, Double after, Double delta) {
    }

    /** Empreintes de deux contenus différents : elles relient deux comparaisons sans réafficher le texte. */
    public record ContentChange(String beforeSha256, String afterSha256) {
    }

    /** Métadonnée qui diffère : {@code before} et {@code after} pour une valeur, les deux listes pour une liste. */
    public record MetadataChange(String key, String before, String after, List<String> added, List<String> removed) {
        public MetadataChange {
            added = List.copyOf(added);
            removed = List.copyOf(removed);
        }
    }

    /** Symbole indexé, retourné par {@code find_symbol}. */
    public record IndexedSymbol(String path, Symbol symbol) {
    }

    public record SymbolSearch(Project project, String query, List<IndexedSymbol> symbols) {
        public SymbolSearch {
            symbols = List.copyOf(symbols);
        }
    }

    /** Relation structurelle ; {@code source} et {@code target} sont redigés. */
    public record Relation(
            String kind,
            String source,
            String target,
            double confidence,
            String sourceProvider) {
    }

    public record Usages(Project project, String symbol, List<Relation> relations) {
        public Usages {
            relations = List.copyOf(relations);
        }
    }

    /** Compteurs d'un index ; {@code filesByLanguage} est trié par identifiant de langage. */
    public record IndexStatistics(
            long files, long symbols, long relations, Map<String, Long> filesByLanguage) {
        public IndexStatistics {
            filesByLanguage = sorted(filesByLanguage);
        }
    }

    /**
     * Fraîcheur d'un index par rapport aux fichiers courants : des nombres, aucun chemin. {@code stale} est
     * vrai si et seulement si au moins un nombre est non nul.
     */
    public record Freshness(
            Project project,
            boolean stale,
            int addedFiles,
            int changedFiles,
            int removedFiles,
            String lastIndexedAt,
            long durationMs) {
    }

    public record IndexReport(
            int scannedFiles,
            int changedFiles,
            int removedFiles,
            int skippedFiles,
            List<String> diagnostics,
            boolean fullSearchRebuild,
            long durationMs,
            IndexStatistics statistics) {
        public IndexReport {
            diagnostics = List.copyOf(diagnostics);
        }
    }

    public record Index(Project project, IndexReport report) {
    }

    private static <V> SortedMap<String, V> sorted(Map<String, V> values) {
        return Collections.unmodifiableSortedMap(new TreeMap<>(values));
    }

    /** Copie triée par clé dont les listes sont copiées de façon non modifiable. */
    private static SortedMap<String, List<String>> sortedLists(Map<String, List<String>> values) {
        SortedMap<String, List<String>> copy = new TreeMap<>();
        values.forEach((key, list) -> copy.put(key, List.copyOf(list)));
        return Collections.unmodifiableSortedMap(copy);
    }
}
