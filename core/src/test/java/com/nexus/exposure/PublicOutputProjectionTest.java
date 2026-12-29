package com.nexus.exposure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.context.ContextBundle;
import com.nexus.context.model.ContextItem;
import com.nexus.context.FederatedContextBundle;
import com.nexus.context.FederatedContextItem;
import com.nexus.index.CodeSymbol;
import com.nexus.index.IndexStatistics;
import com.nexus.index.IndexedSymbol;
import com.nexus.index.IndexingDiagnostic;
import com.nexus.index.IndexingReport;
import com.nexus.index.RelationKind;
import com.nexus.index.SymbolKind;
import com.nexus.index.SymbolRelation;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import com.nexus.ranking.RankedCandidate;
import com.nexus.search.candidate.CandidateType;
import com.nexus.search.FederatedSearchHit;
import com.nexus.search.candidate.SearchCandidate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublicOutputProjectionTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final com.fasterxml.jackson.core.type.TypeReference<LinkedHashMap<String, Object>> OBJECT =
            new com.fasterxml.jackson.core.type.TypeReference<>() { };
    private static final String GITHUB_TOKEN = "ghp_" + "a".repeat(36);

    @TempDir
    Path root;

    @Test
    void searchResultCarriesRelativePathRedactedExcerptIdAndSortedComponents() throws Exception {
        ProjectDescriptor project = project("demo");
        RankedCandidate ranked = ranked(project, components("path", "lexical", "symbol"));

        PublicOutput.Search search = PublicOutputProjection.search(project, "needle", 10, true, 3, List.of(ranked));

        PublicOutput.RankedResult result = search.results().getFirst();
        assertEquals(1, result.rank());
        assertEquals("src/main/java/App.java", result.path());
        assertEquals("symbol:src/main/java/App.java:demo.App", result.id());
        assertFalse(result.excerpt().contains("hunter2"), result.excerpt());
        assertEquals(List.of("lexical", "path", "symbol"), List.copyOf(result.scoreComponents().keySet()));
        assertFalse(JSON.writeValueAsString(search.project()).contains("rootPath"));
        assertEquals(List.of(), divergences(PublicOutput.Search.class, search));
    }

    @Test
    void scoreComponentsSerializeInKeyOrderWhateverTheInsertionOrder() throws Exception {
        ProjectDescriptor project = project("demo");
        String first = JSON.writeValueAsString(PublicOutputProjection.rankedResult(
                project, ranked(project, components("symbol", "path", "lexical")), 1));
        String second = JSON.writeValueAsString(PublicOutputProjection.rankedResult(
                project, ranked(project, components("lexical", "symbol", "path")), 1));

        assertEquals(first, second);
        assertTrue(first.contains("\"scoreComponents\":{\"lexical\":1.0,\"path\":1.0,\"symbol\":1.0}"), first);
    }

    @Test
    void symbolMetadataFromExternalProducersIsRedacted() throws Exception {
        ProjectDescriptor project = project("demo");
        for (String provider : List.of("scip", "minos", "jdt")) {
            CodeSymbol symbol = new CodeSymbol(SymbolKind.TYPE, "TOKEN",
                    "demo.App.TOKEN password = \"hunter2hunter2\"",
                    "String TOKEN = \"" + GITHUB_TOKEN + "\" password = \"hunter2hunter2\"", 3, 3, provider);
            String json = JSON.writeValueAsString(List.of(
                    PublicOutputProjection.symbol(symbol),
                    PublicOutputProjection.symbolSearch(project, "TOKEN",
                            List.of(new IndexedSymbol("src/App.java", symbol))),
                    PublicOutputProjection.usages(project, "TOKEN", List.of(new SymbolRelation(
                            RelationKind.REFERENCES, "demo.App password = \"hunter2hunter2\"",
                            "demo." + GITHUB_TOKEN, 1.0d, provider)))));

            assertFalse(json.contains(GITHUB_TOKEN), json);
            assertFalse(json.contains("hunter2hunter2"), json);
        }
    }

    @Test
    void anOversizedExternalSignatureIsMaskedWithoutFailingTheResponse() throws Exception {
        ProjectDescriptor project = project("demo");
        String oversized = "password = \"" + "o".repeat(5_000) + "\"";
        CodeSymbol symbol = new CodeSymbol(SymbolKind.TYPE, "TOKEN", "demo.TOKEN", oversized, 1, 1, "scip");
        RankedCandidate ranked = new RankedCandidate(new SearchCandidate("symbol:src/App.java:demo.TOKEN",
                CandidateType.SYMBOL, project.rootPath().resolve("src/App.java"), symbol, oversized, Map.of()),
                1.0d, Map.of(), List.of());
        ContextItem item = new ContextItem(CandidateType.SYMBOL, project.rootPath().resolve("src/App.java"),
                oversized, 1, 1, "class App {}", 1.0d, Map.of(), List.of(), 5, false);

        String json = JSON.writeValueAsString(List.of(
                PublicOutputProjection.search(project, "TOKEN", 5, false, 0, List.of(ranked)),
                PublicOutputProjection.usages(project, "TOKEN", List.of(new SymbolRelation(
                        RelationKind.REFERENCES, oversized, oversized, 1.0d, "scip"))),
                PublicOutputProjection.context(project, "TOKEN", false, 0,
                        new ContextBundle(List.of(item), 100, 5, List.of(), Map.of()))));

        assertFalse(json.contains("oooo"), json);
        assertTrue(json.contains("\"signature\":\"[REDACTED]\""), json);
    }

    @Test
    void projectListIsOrderedByNameIgnoringCaseThenId() {
        List<String> names = PublicOutputProjection.projectList(List.of(project("Beta"), project("alpha"), project("Gamma")))
                .stream().map(PublicOutput.Project::name).toList();
        assertEquals(List.of("alpha", "Beta", "Gamma"), names);
    }

    @Test
    void contextIsExposedWithRelativePathsAndSortedComponents() throws Exception {
        ProjectDescriptor project = project("demo");
        ContextBundle bundle = new ContextBundle(List.of(contextItem(project)), 100, 10, List.of(), Map.of());

        PublicOutput.Context context = PublicOutputProjection.context(project, "needle", true, 5, bundle);

        assertEquals("src/main/java/App.java", context.items().getFirst().path());
        assertEquals(List.of("lexical", "path", "symbol"),
                List.copyOf(context.items().getFirst().scoreComponents().keySet()));
        assertEquals(List.of(), divergences(PublicOutput.Context.class, context));
    }

    @Test
    void metadataRecordsDeclareTheirComponentsInLexicographicOrder() {
        for (Class<? extends Record> type : List.of(
                PublicOutput.StandardContextMetadata.class, PublicOutput.ExplainedContextMetadata.class,
                PublicOutput.StandardFederatedContextMetadata.class, PublicOutput.ExplainedFederatedContextMetadata.class)) {
            List<String> keys = PublicOutputSchema.keys(type);
            assertEquals(keys.stream().sorted().toList(), keys, type.getSimpleName());
        }
        assertEquals(49, PublicOutputSchema.keys(PublicOutput.StandardContextMetadata.class).size());
        assertEquals(22, PublicOutputSchema.keys(PublicOutput.StandardFederatedContextMetadata.class).size());
    }

    @Test
    void explainedMetadataAddsOnlyTheGitContextCacheToTheStandardKeys() {
        assertEquals(
                withGitContextCache(PublicOutputSchema.keys(PublicOutput.StandardContextMetadata.class)),
                PublicOutputSchema.keys(PublicOutput.ExplainedContextMetadata.class));
        assertEquals(
                withGitContextCache(PublicOutputSchema.keys(PublicOutput.StandardFederatedContextMetadata.class)),
                PublicOutputSchema.keys(PublicOutput.ExplainedFederatedContextMetadata.class));
    }

    @Test
    void metadataKeysAreTheOnesTheSelfSmokeReads() {
        assertTrue(PublicOutputSchema.keys(PublicOutput.StandardContextMetadata.class).containsAll(List.of(
                "nativeSourcesDiscovered", "gitEnabled", "skillsDiscovered", "skillSelectedItems",
                "skillResourcesDiscovered", "skillsExecuted", "gitRepositoryAvailable", "gitCommitsInspected",
                "gitRelatedCommits", "gitSelectedItems", "reductionRatio")));
    }

    @Test
    void metadataTextValuesAreFilteredAndTheClientQueryIsKept() throws Exception {
        ProjectDescriptor project = project("demo");
        String clientQuery = "client /home/client/request";
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("query", clientQuery);
        metadata.put("skillDiagnostics", List.of(root.resolve("missing") + " password=12345678"));
        metadata.put("gitProvider", root.resolve("git").toString());
        ContextBundle bundle = new ContextBundle(List.of(), 100, 0, List.of(), metadata);

        PublicOutput.Context context = PublicOutputProjection.context(project, clientQuery, false, 0, bundle);

        PublicOutput.StandardContextMetadata typed = (PublicOutput.StandardContextMetadata) context.metadata();
        assertEquals(clientQuery, typed.query());
        String json = JSON.writeValueAsString(context);
        assertFalse(json.contains("12345678"), json);
        assertFalse(json.contains(root.toString().replace("\\", "\\\\")), json);
        assertFalse(json.contains(root.toString().replace('\\', '/')), json);
    }

    @Test
    void metadataKeysUnknownToTheContractAreNotExposedAndMissingKeysTakeNeutralValues() throws Exception {
        ProjectDescriptor project = project("demo");
        ContextBundle bundle = new ContextBundle(List.of(), 100, 0, List.of(), Map.of("zeta", 1, "rankedCandidates", 4));

        PublicOutput.StandardContextMetadata typed = (PublicOutput.StandardContextMetadata)
                PublicOutputProjection.context(project, "needle", false, 0, bundle).metadata();

        assertEquals(4, typed.rankedCandidates());
        assertEquals(0, typed.selectedItems());
        assertEquals(List.of(), typed.skillsSelected());
        assertEquals("", typed.gitProvider());
        assertFalse(JSON.writeValueAsString(typed).contains("zeta"));
    }

    @Test
    void aMetadataValueOfAnotherTypeThanItsComponentIsRefused() {
        ProjectDescriptor project = project("demo");
        ContextBundle bundle = new ContextBundle(List.of(), 100, 0, List.of(), Map.of("rankedCandidates", "many"));

        IllegalStateException refused = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> PublicOutputProjection.context(project, "needle", false, 0, bundle));

        assertTrue(refused.getMessage().contains("rankedCandidates"), refused.getMessage());
    }

    @Test
    void budgetSnapshotsBecomePublicRecordsWithTheSameKeysAndOrder() throws Exception {
        ProjectDescriptor project = project("demo");
        var discoveryLimits = com.nexus.context.source.ContextDiscoveryLimits.defaults();
        var discoveryWork = discoveryLimits.newBudget().snapshot();
        var materializationLimits = com.nexus.context.ContextMaterializationLimits.defaults();
        var materializationWork = materializationLimits.newBudget().snapshot();
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("nativeDiscoveryLimits", discoveryLimits);
        metadata.put("nativeDiscoveryWork", discoveryWork);
        metadata.put("taskMaterializationLimits", materializationLimits);
        metadata.put("taskMaterializationWork", materializationWork);

        PublicOutput.StandardContextMetadata typed = (PublicOutput.StandardContextMetadata) PublicOutputProjection
                .context(project, "needle", false, 0, new ContextBundle(List.of(), 100, 0, List.of(), metadata))
                .metadata();

        assertEquals(discoveryLimits.maxVisitedEntries(), typed.nativeDiscoveryLimits().maxVisitedEntries());
        assertEquals(discoveryLimits.maxElapsedMillis(), typed.nativeDiscoveryLimits().maxElapsedMillis());
        assertEquals(materializationLimits.maxOpenedFiles(), typed.taskMaterializationLimits().maxOpenedFiles());
        assertEquals(materializationWork.remainingFiles(), typed.taskMaterializationWork().remainingFiles());
        for (Map.Entry<String, Object> snapshot : metadata.entrySet()) {
            Object internal = JSON.readValue(JSON.writeValueAsString(snapshot.getValue()), Object.class);
            Object exposed = JSON.readValue(JSON.writeValueAsString(
                    JSON.convertValue(typed, Map.class).get(snapshot.getKey())), Object.class);
            assertEquals(internal, exposed, snapshot.getKey());
        }
    }

    @Test
    void theGitContextCacheIsExposedUnderExplainOnly() throws Exception {
        ProjectDescriptor project = project("demo");
        Map<String, Object> explained = Map.of("gitContextCache",
                Map.of("capacity", 8, "entries", 2, "hits", 5, "misses", 1, "evictions", 0));

        PublicOutput.ContextMetadata withCache = PublicOutputProjection.context(
                project, "needle", true, 0, new ContextBundle(List.of(), 100, 0, List.of(), explained)).metadata();
        PublicOutput.ContextMetadata withoutCache = PublicOutputProjection.context(
                project, "needle", false, 0, new ContextBundle(List.of(), 100, 0, List.of(), Map.of())).metadata();

        PublicOutput.ExplainedContextMetadata typed = (PublicOutput.ExplainedContextMetadata) withCache;
        assertEquals(new PublicOutput.GitContextCache(8, 2, 0, 5, 1), typed.gitContextCache());
        assertTrue(withoutCache instanceof PublicOutput.StandardContextMetadata);
        assertTrue(JSON.writeValueAsString(withCache).contains("\"gitContextCache\":{\"capacity\":8,\"entries\":2,"
                + "\"evictions\":0,\"hits\":5,\"misses\":1}"));
        assertFalse(JSON.writeValueAsString(withoutCache).contains("gitContextCache"));
    }

    @Test
    void aRenamedOrAddedMetadataKeyIsReportedByTheContract() throws Exception {
        ProjectDescriptor project = project("demo");
        PublicOutput.Context context = PublicOutputProjection.context(project, "needle", false, 0,
                new ContextBundle(List.of(), 100, 0, List.of(), Map.of()));
        Map<String, Object> json = JSON.readValue(JSON.writeValueAsString(context), OBJECT);
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Context.class, json, List.of()));

        Map<String, Object> metadata = JSON.convertValue(json.get("metadata"), OBJECT);
        metadata.put("rankedCandidatesRenamed", metadata.remove("rankedCandidates"));
        json.put("metadata", metadata);
        List<String> renamed = PublicOutputSchema.divergences(PublicOutput.Context.class, json, List.of());
        assertEquals(1, renamed.size());
        assertTrue(renamed.getFirst().startsWith("$.metadata : clés "), renamed.getFirst());

        Map<String, Object> snapshot = JSON.convertValue(metadata.get("nativeDiscoveryLimits"), OBJECT);
        snapshot.put("extra", 1);
        metadata.put("nativeDiscoveryLimits", snapshot);
        assertEquals(2, PublicOutputSchema.divergences(PublicOutput.Context.class, json, List.of()).size());
    }

    /** CLI, REST et MCP rendent une recherche par ces deux projections : mêmes raisons, mêmes textes, même ordre. */
    @Test
    void explanationReasonsAreExposedUnchangedAndInOrderByBothSearchProjections() {
        ProjectDescriptor project = project("demo");
        List<String> reasons = List.of(
                "correspondance lexicale: 1.0000 -> +0.4000",
                "repli lexical : un seul terme de la requête trouvé",
                "signal sémantique absent : index sémantique absent ou incompatible, réindexez le projet",
                "signal sémantique absent : index sémantique illisible, reconstruisez l'index du projet",
                "signal sémantique absent : fournisseur d'embeddings indisponible",
                "récence Git indisponible");
        RankedCandidate base = ranked(project, components("lexical"));
        RankedCandidate ranked = new RankedCandidate(base.candidate(), base.score(), base.components(), reasons);

        PublicOutput.Search search = PublicOutputProjection.search(project, "needle", 5, true, 1, List.of(ranked));
        PublicOutput.FederatedSearch federated = PublicOutputProjection.federatedSearch(
                List.of(project), "needle", 5, true, 1, List.of(new FederatedSearchHit(project, ranked)));

        assertEquals(reasons, search.results().getFirst().reasons());
        assertEquals(search.results().getFirst(), federated.results().getFirst().result());
    }

    @Test
    void federatedResultsKeepProjectProvenanceAndContract() throws Exception {
        ProjectDescriptor first = project("first");
        PublicOutput.FederatedSearch search = PublicOutputProjection.federatedSearch(List.of(first), "needle", 5,
                false, 1, List.of(new FederatedSearchHit(first, ranked(first, components("path")))));
        PublicOutput.FederatedContext context = PublicOutputProjection.federatedContext(List.of(first), "needle",
                false, 1, new FederatedContextBundle(List.of(new FederatedContextItem(first, contextItem(first))),
                        100, 10, List.of(), Map.of()));

        assertEquals("first", search.results().getFirst().project().name());
        assertEquals("src/main/java/App.java", context.items().getFirst().item().path());
        assertEquals(List.of(), divergences(PublicOutput.FederatedSearch.class, search));
        assertEquals(List.of(), divergences(PublicOutput.FederatedContext.class, context));
    }

    @Test
    void indexReportFiltersDiagnosticPaths() {
        ProjectDescriptor project = project("demo");
        IndexingReport report = new IndexingReport(project.id(), 3, 2, 0, true, IndexStatistics.of(Map.of("java", 3L), 1, 0),
                Duration.ofMillis(7), 1, List.of(
                        new IndexingDiagnostic("INDEX_ENTRY_UNSAFE", "entrée ignorée, chemin refusé", "a.txt",
                                "Chemin refusé : " + root.resolve("secret")),
                        new IndexingDiagnostic("INDEX_ENTRY_UNSAFE", "entrée ignorée, chemin refusé", "b.txt",
                                "hors projet : " + root.resolveSibling("ailleurs"))), Map.of());

        PublicOutput.Index index = PublicOutputProjection.index(project, report);

        assertEquals(7, index.report().durationMs());
        assertEquals(List.of("INDEX_ENTRY_UNSAFE: entrée ignorée, chemin refusé : a.txt (Chemin refusé : ./secret)",
                "INDEX_ENTRY_UNSAFE: entrée ignorée, chemin refusé : b.txt ([INTERNAL_PATH])"), index.report().diagnostics());
    }

    @Test
    void indexDiagnosticsAreRenderedWithTheirCodePathAndDetail() {
        ProjectDescriptor project = project("demo");
        IndexingReport report = new IndexingReport(project.id(), 0, 0, 0, true, IndexStatistics.of(Map.of(), 0, 0),
                Duration.ZERO, 0, List.of(
                        new IndexingDiagnostic("INDEX_ENTRY_UNREADABLE", "entrée ignorée, accès refusé",
                                "app/[id]/pgdata", null),
                        new IndexingDiagnostic("INDEX_FILES_SENSITIVE", "fichiers sensibles non indexés : 2"),
                        new IndexingDiagnostic("INDEX_SUPERTYPE_LIMIT", "héritage incomplet", "src/A.java", "1 supertype"),
                        new IndexingDiagnostic("INDEX_REDACTION_LIMIT", "fichier exclu des index lexical et sémantique",
                                "leak.md", "valeur sensible dépassant la limite de redaction"),
                        new IndexingDiagnostic("INDEX_SEMANTIC_SEGMENT_LIMIT", "index sémantique incomplet", "docs/a.md",
                                "borne de 3 segment(s) par fichier, 1 ligne(s) non couverte(s)")));

        assertEquals(List.of(
                "INDEX_ENTRY_UNREADABLE: entrée ignorée, accès refusé : app/[id]/pgdata",
                "INDEX_FILES_SENSITIVE: fichiers sensibles non indexés : 2",
                "INDEX_SUPERTYPE_LIMIT: héritage incomplet : src/A.java (1 supertype)",
                "INDEX_REDACTION_LIMIT: fichier exclu des index lexical et sémantique : leak.md"
                        + " (valeur sensible dépassant la limite de redaction)",
                "INDEX_SEMANTIC_SEGMENT_LIMIT: index sémantique incomplet : docs/a.md"
                        + " (borne de 3 segment(s) par fichier, 1 ligne(s) non couverte(s))"),
                PublicOutputProjection.index(project, report).report().diagnostics());
    }

    @Test
    void schemaReportsAddedRemovedAndReorderedKeys() {
        Map<String, Object> symbol = new LinkedHashMap<>();
        for (String key : PublicOutputSchema.keys(PublicOutput.Symbol.class)) {
            symbol.put(key, 1);
        }
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Symbol.class, symbol, List.of()));

        Map<String, Object> extra = new LinkedHashMap<>(symbol);
        extra.put("rawSignature", "x");
        Map<String, Object> missing = new LinkedHashMap<>(symbol);
        missing.remove("signature");
        Map<String, Object> enveloped = new LinkedHashMap<>();
        enveloped.put(PublicOutputSchema.CLI_COMMAND_FIELD, "search");
        enveloped.putAll(symbol);

        assertEquals(1, PublicOutputSchema.divergences(PublicOutput.Symbol.class, extra, List.of()).size());
        assertEquals(1, PublicOutputSchema.divergences(PublicOutput.Symbol.class, missing, List.of()).size());
        assertEquals(1, PublicOutputSchema.divergences(PublicOutput.Symbol.class, enveloped, List.of()).size());
        assertEquals(List.of(), PublicOutputSchema.divergences(PublicOutput.Symbol.class, enveloped,
                List.of(PublicOutputSchema.CLI_COMMAND_FIELD)));
        assertEquals(1, PublicOutputSchema.divergences(PublicOutput.Symbol.class, List.of(), List.of()).size());
    }

    private static List<String> withGitContextCache(List<String> standard) {
        List<String> keys = new java.util.ArrayList<>(standard);
        keys.add("gitContextCache");
        return keys.stream().sorted().toList();
    }

    private static List<String> divergences(Class<? extends Record> type, Object value) throws Exception {
        return PublicOutputSchema.divergences(type, JSON.readValue(JSON.writeValueAsString(value), Object.class),
                List.of());
    }

    private ProjectDescriptor project(String name) {
        return new ProjectDescriptor(UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                name, root, ProjectSourceType.LOCAL, Set.of("java", "c"), Set.of(), null, IndexStatus.READY);
    }

    private RankedCandidate ranked(ProjectDescriptor project, Map<String, Double> components) {
        CodeSymbol symbol = new CodeSymbol(SymbolKind.CLASS, "App", "demo.App", "class App", 1, 3, "java");
        SearchCandidate candidate = new SearchCandidate("symbol:src/main/java/App.java:demo.App",
                CandidateType.SYMBOL, project.rootPath().resolve("src/main/java/App.java"), symbol,
                "class App { String password = \"hunter2\"; }", Map.of());
        return new RankedCandidate(candidate, 1.0d, components, List.of("lexical match"));
    }

    private ContextItem contextItem(ProjectDescriptor project) {
        return new ContextItem(CandidateType.FILE, project.rootPath().resolve("src/main/java/App.java"), null,
                1, 3, "class App {}", 0.5d, components("symbol", "path", "lexical"), List.of(), 10, false);
    }

    private static Map<String, Double> components(String... keys) {
        Map<String, Double> components = new LinkedHashMap<>();
        for (String key : keys) {
            components.put(key, 1.0d);
        }
        return components;
    }
}
