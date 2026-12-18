package com.nexus.architecture;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Frontières du cœur {@code com.nexus} (ARCH-0076, DATA-0073), vérifiées sur
 * les sources de production de {@code core/src/main/java}.
 *
 * <p>Chaque règle a un cas négatif sur une fixture de sources écrite dans un répertoire
 * temporaire, pour prouver qu'elle échoue sur l'import qu'elle interdit.</p>
 */
class CoreArchitectureTest {

    private static final Path CORE_SOURCES = Path.of("core", "src", "main", "java");
    private static final String CYCLE_BASELINE = "/architecture/package-cycles.txt";
    private static final Path ADR_MATRIX = Path.of("docs", "architecture", "adr",
            "ARCH-0092-completer-la-matrice-des-dependances-entre-packages-du-coeur.md");

    private static JavaSourceGraph core;

    @TempDir
    Path fixture;

    @BeforeAll
    static void scanCoreSources() {
        assertTrue(Files.isDirectory(CORE_SOURCES), "Sources du cœur introuvables : " + CORE_SOURCES);
        core = JavaSourceGraph.scan(CORE_SOURCES, CoreArchitectureRules.WATCHED_QUALIFIED_PREFIXES);
        assertFalse(core.files().isEmpty(), "Aucune source Java lue sous " + CORE_SOURCES);
    }

    @Test
    void coreImportsNoApplicationFramework() {
        assertNoViolation(CoreArchitectureRules.coreWithoutFramework(core));
    }

    @Test
    void luceneIsConfinedToItsAdapters() {
        assertNoViolation(CoreArchitectureRules.luceneConfined(core));
    }

    @Test
    void sqliteAndJdbcAreConfinedToPersistence() {
        assertNoViolation(CoreArchitectureRules.sqliteConfined(core));
    }

    @Test
    void projectPackageIsALeaf() {
        assertNoViolation(CoreArchitectureRules.projectLeaf(core));
    }

    @Test
    void indexModelAndPortsDoNotImportSearch() {
        assertNoViolation(CoreArchitectureRules.indexWithoutSearch(core));
    }

    @Test
    void contextSourcesDoNotImportTheContextBuilderPackage() {
        assertNoViolation(CoreArchitectureRules.contextSourceWithoutContext(core));
    }

    @Test
    void rankingDoesNotImportTheSearchPackage() {
        assertNoViolation(CoreArchitectureRules.rankingWithoutSearch(core));
    }

    @Test
    void semanticPortDoesNotImportItsOllamaAdapter() {
        assertNoViolation(CoreArchitectureRules.searchSemanticWithoutOllama(core));
    }

    @Test
    void processEnvironmentIsReadOnlyByTheCompositionRoot() {
        assertNoViolation(CoreArchitectureRules.getenvInCompositionRoot(core));
    }

    @Test
    void resetForTestsIsNeverCalledByProductionCode() throws IOException {
        List<Path> roots = new ArrayList<>(List.of(CORE_SOURCES));
        try (java.util.stream.Stream<Path> adapters = Files.list(Path.of("adapters"))) {
            adapters.sorted().forEach(adapter -> roots.add(adapter.resolve("src").resolve("main").resolve("java")));
        }
        assertTrue(roots.size() > 1, "Aucun adaptateur trouvé sous adapters/");
        assertNoViolation(CoreArchitectureRules.resetForTestsInProduction(roots));
    }

    @Test
    void productionCodeRespectsTheDependencyMatrix() {
        assertNoViolation(CoreArchitectureRules.dependencyMatrix(core, CoreDependencyMatrix.entries()));
    }

    @Test
    void matrixIsConsistentWithTheProductionSources() {
        assertNoViolation(CoreArchitectureRules.matrixConsistency(core, CoreDependencyMatrix.entries()));
    }

    @Test
    void technicalAdaptersAreReferencedOnlyByTheCompositionRootOrNamedEdges() {
        SortedMap<String, SortedSet<String>> matrix = CoreDependencyMatrix.entries();
        List<String> offenders = new ArrayList<>();
        matrix.forEach((pkg, allowed) -> {
            for (String adapter : CoreDependencyMatrix.TECHNICAL_ADAPTERS) {
                if (allowed.contains(adapter) && !pkg.equals(CoreDependencyMatrix.APPLICATION)
                        && !CoreDependencyMatrix.NAMED_EDGES.contains(pkg + " -> " + adapter)) {
                    offenders.add(pkg + " -> " + adapter);
                }
            }
        });
        assertEquals(List.of(), offenders);
        assertTrue(matrix.get(CoreDependencyMatrix.APPLICATION).containsAll(CoreDependencyMatrix.TECHNICAL_ADAPTERS));
    }

    @Test
    void onlyTheCliReferencesTheCompositionRootAndNobodyReferencesTheCli() {
        SortedMap<String, SortedSet<String>> matrix = CoreDependencyMatrix.entries();
        List<String> referencingApplication = new ArrayList<>();
        List<String> referencingCli = new ArrayList<>();
        matrix.forEach((pkg, allowed) -> {
            if (allowed.contains(CoreDependencyMatrix.APPLICATION)) {
                referencingApplication.add(pkg);
            }
            if (allowed.contains(CoreDependencyMatrix.CLI)) {
                referencingCli.add(pkg);
            }
        });
        assertEquals(List.of(CoreDependencyMatrix.CLI), referencingApplication);
        assertEquals(List.of(), referencingCli);
    }

    @Test
    void contextSourcesDoNotReferenceTheIndexScanPackage() {
        CoreDependencyMatrix.entries().forEach((pkg, allowed) -> {
            if (pkg.startsWith("com.nexus.context.source")) {
                assertFalse(allowed.contains("com.nexus.index.scan"), pkg);
            }
        });
    }

    @Test
    void adrTableMatchesTheDependencyMatrix() throws IOException {
        assertEquals(CoreDependencyMatrix.entries(), readAdrMatrix());
    }

    @Test
    void everyMatrixEntryFailsOnItsOwnNegativeFixtureAndOnNoOtherRule() throws IOException {
        SortedMap<String, SortedSet<String>> matrix = CoreDependencyMatrix.entries();
        SortedSet<String> fixtured = new TreeSet<>();
        for (String pkg : matrix.keySet()) {
            String target = DependencyMatrixFixtures.forbiddenTarget(matrix, pkg);
            Path entryRoot = Files.createTempDirectory(fixture, "entry");
            DependencyMatrixFixtures.write(entryRoot, pkg, target);

            List<String> violations = CoreArchitectureRules.dependencyMatrix(
                    JavaSourceGraph.scan(entryRoot, CoreArchitectureRules.WATCHED_QUALIFIED_PREFIXES), matrix);

            assertEquals(List.of("[" + CoreArchitectureRules.DEPENDENCY_MATRIX_PREFIX + pkg + "] "
                    + pkg + ".Fixture -> " + target + ".Marker"), violations, pkg);
            fixtured.add(pkg);
        }
        SortedSet<String> sources = CoreArchitectureRules.sourcePackages(core);
        assertEquals(sources, matrix.keySet(), "la matrice classe exactement les packages des sources");
        assertEquals(List.of(), CoreArchitectureRules.entriesWithoutFixture(sources, fixtured));
    }

    @Test
    void matrixEntryWithoutNegativeFixtureFailsTheCompletenessCheck() {
        SortedSet<String> fixtured = new TreeSet<>(CoreArchitectureRules.sourcePackages(core));
        SortedSet<String> expected = new TreeSet<>(fixtured);
        expected.add("com.nexus.added");

        assertEquals(List.of("[matrice-fixture-manquante] com.nexus.added"),
                CoreArchitectureRules.entriesWithoutFixture(expected, fixtured));
    }

    @Test
    void contextImportOfTheSqliteAdapterFailsTheContextRule() throws IOException {
        writeSource("com/nexus/context/Loader.java", """
                package com.nexus.context;

                import com.nexus.persistence.sqlite.SqliteIndexRepository;

                class Loader {
                }
                """);

        assertEquals(List.of("[matrice-dependances:com.nexus.context] com.nexus.context.Loader"
                        + " -> com.nexus.persistence.sqlite.SqliteIndexRepository"),
                CoreArchitectureRules.dependencyMatrix(scanFixture(), CoreDependencyMatrix.entries()));
    }

    @Test
    void qualifiedLuceneAdapterNameWithoutImportInExposureFailsTheExposureRule() throws IOException {
        writeSource("com/nexus/exposure/Facade.java", """
                package com.nexus.exposure;

                class Facade {
                    Object index() {
                        return new com.nexus.search.lucene.LuceneSearchIndex(null);
                    }
                }
                """);

        assertEquals(List.of("[matrice-dependances:com.nexus.exposure] com.nexus.exposure.Facade"
                        + " -> com.nexus.search.lucene.LuceneSearchIndex"),
                CoreArchitectureRules.dependencyMatrix(scanFixture(), CoreDependencyMatrix.entries()));
    }

    @Test
    void unclassifiedPackageFailsNamingItAsAbsentFromTheMatrix() throws IOException {
        writeSource("com/nexus/newpackage/Thing.java", """
                package com.nexus.newpackage;

                import com.nexus.project.ProjectDescriptor;

                class Thing {
                }
                """);

        assertEquals(List.of("[matrice-package-non-classe] com.nexus.newpackage.Thing"
                        + " : le package com.nexus.newpackage ne figure pas dans la matrice"),
                CoreArchitectureRules.dependencyMatrix(scanFixture(), CoreDependencyMatrix.entries()));
    }

    @Test
    void searchImportOfTheCliAndServiceImportOfTheCompositionRootFailTheirRules() throws IOException {
        writeSource("com/nexus/search/Strategy.java", """
                package com.nexus.search;

                import com.nexus.cli.NexusCli;

                class Strategy {
                }
                """);
        writeSource("com/nexus/index/service/Publisher.java", """
                package com.nexus.index.service;

                import com.nexus.application.NexusApplication;

                class Publisher {
                }
                """);
        writeSource("com/nexus/cli/Main.java", """
                package com.nexus.cli;

                import com.nexus.application.NexusApplication;

                class Main {
                }
                """);

        assertEquals(List.of(
                        "[matrice-dependances:com.nexus.index.service] com.nexus.index.service.Publisher"
                                + " -> com.nexus.application.NexusApplication",
                        "[matrice-dependances:com.nexus.search] com.nexus.search.Strategy"
                                + " -> com.nexus.cli.NexusCli"),
                CoreArchitectureRules.dependencyMatrix(scanFixture(), CoreDependencyMatrix.entries()));
    }

    @Test
    void resetForTestsCalledByProductionCodeFailsTheResetRule() throws IOException {
        writeSource("com/nexus/config/Holder.java", """
                package com.nexus.config;

                public final class Holder {
                    // SecurityPolicy.resetForTests() dans un commentaire ne compte pas.
                    String text = "resetForTests()";

                    /** Déclaration : pas un appel. */
                    public static void resetForTests() {
                    }
                }
                """);
        writeSource("com/nexus/application/Composer.java", """
                package com.nexus.application;

                class Composer {
                    void reconfigure() {
                        com.nexus.config.SecurityPolicy.resetForTests();
                    }
                }
                """);
        writeSource("com/nexus/api/Adapter.java", """
                package com.nexus.api;

                class Adapter {
                    void reset() {
                        ProjectFileLimits . resetForTests ( );
                    }
                }
                """);
        writeSource("com/nexus/api/MethodReference.java", """
                package com.nexus.api;

                class MethodReference {
                    Runnable reset = com.nexus.config.SecurityPolicy::resetForTests;
                }
                """);

        assertEquals(List.of(
                        "[reset-for-tests-production] com/nexus/api/Adapter.java : référence à resetForTests",
                        "[reset-for-tests-production] com/nexus/api/MethodReference.java : référence à resetForTests",
                        "[reset-for-tests-production] com/nexus/application/Composer.java : référence à resetForTests"),
                CoreArchitectureRules.resetForTestsInProduction(List.of(fixture)));
    }

    @Test
    void getenvOutsideTheCompositionRootFailsGetenvRule() throws IOException {
        writeSource("com/nexus/application/NexusApplicationFactory.java", """
                package com.nexus.application;

                class NexusApplicationFactory {
                    static java.util.Map<String, String> processEnvironment() {
                        return System.getenv();
                    }

                    static java.util.function.Function<String, String> lookup() {
                        return System::getenv;
                    }
                }
                """);
        writeSource("com/nexus/index/Limits.java", """
                package com.nexus.index;

                class Limits {
                    // System.getenv("IGNORED") dans un commentaire ne compte pas.
                    String text = "System.getenv";
                    String value = System.getenv("NEXUS_LIMIT");
                }
                """);
        writeSource("com/nexus/context/Budget.java", """
                package com.nexus.context;

                class Budget {
                    String value = java.lang.System.getenv("NEXUS_BUDGET");
                }
                """);
        writeSource("com/nexus/search/Strategy.java", """
                package com.nexus.search;

                import static java.lang.System.getenv;

                class Strategy {
                }
                """);
        writeSource("com/nexus/project/Deadline.java", """
                package com.nexus.project;

                import java.util.function.Function;

                class Deadline {
                    // System::getenv dans un commentaire ne compte pas.
                    String text = "System::getenv";
                    Function<String, String> environment = System::getenv;
                }
                """);
        writeSource("com/nexus/index/scan/Scanner.java", """
                package com.nexus.index.scan;

                class Scanner {
                    java.util.function.Function<String, String> environment = java.lang.System :: getenv;
                }
                """);

        assertEquals(List.of(
                        "[getenv-composition-root] com.nexus.context.Budget -> java.lang.System.getenv",
                        "[getenv-composition-root] com.nexus.index.Limits -> System.getenv",
                        "[getenv-composition-root] com.nexus.index.scan.Scanner -> java.lang.System::getenv",
                        "[getenv-composition-root] com.nexus.project.Deadline -> System::getenv",
                        "[getenv-composition-root] com.nexus.search.Strategy -> java.lang.System.getenv"),
                CoreArchitectureRules.getenvInCompositionRoot(scanFixture()));
    }

    @Test
    void cycleBaselineIsEmpty() throws IOException {
        assertEquals(List.of(), baselineLines(),
                "Le graphe des packages du cœur est acyclique : la baseline " + CYCLE_BASELINE + " reste vide");
    }
    @Test
    void packageCyclesMatchTheBaseline() throws IOException {
        assertNoViolation(CoreArchitectureRules.cycleBaseline(core.cycleEdges(), readCycleBaseline()));
    }

    @Test
    void cycleBaselineIsSorted() throws IOException {
        List<String> lines = baselineLines();
        assertEquals(List.copyOf(new TreeSet<>(lines)), lines,
                "La baseline " + CYCLE_BASELINE + " doit être triée, sans doublon");
    }

    @Test
    void frameworkImportFailsCoreWithoutFramework() throws IOException {
        writeSource("com/nexus/search/Indexer.java", """
                package com.nexus.search;

                import io.quarkus.runtime.Startup;

                class Indexer {
                }
                """);

        assertEquals(List.of("[core-sans-framework] com.nexus.search.Indexer -> io.quarkus.runtime.Startup"),
                CoreArchitectureRules.coreWithoutFramework(scanFixture()));
    }

    @Test
    void luceneImportOutsideItsPackagesFailsLuceneConfined() throws IOException {
        writeSource("com/nexus/ranking/Scorer.java", """
                package com.nexus.ranking;

                import org.apache.lucene.search.Query;

                class Scorer {
                }
                """);
        writeSource("com/nexus/search/lucene/LuceneIndex.java", """
                package com.nexus.search.lucene;

                import org.apache.lucene.search.Query;

                class LuceneIndex {
                }
                """);

        assertEquals(List.of("[lucene-confine] com.nexus.ranking.Scorer -> org.apache.lucene.search.Query"),
                CoreArchitectureRules.luceneConfined(scanFixture()));
    }

    @Test
    void qualifiedLuceneNameWithoutImportFailsLuceneConfined() throws IOException {
        writeSource("com/nexus/ranking/Scorer.java", """
                package com.nexus.ranking;

                class Scorer {
                    Object document() {
                        return new org.apache.lucene.document.Document();
                    }
                }
                """);

        assertEquals(List.of("[lucene-confine] com.nexus.ranking.Scorer -> org.apache.lucene.document.Document"),
                CoreArchitectureRules.luceneConfined(scanFixture()));
    }

    @Test
    void jdbcImportInContextFailsSqliteConfined() throws IOException {
        writeSource("com/nexus/context/Loader.java", """
                package com.nexus.context;

                import java.sql.Connection;

                class Loader {
                }
                """);

        assertEquals(List.of("[sqlite-confine] com.nexus.context.Loader -> java.sql.Connection"),
                CoreArchitectureRules.sqliteConfined(scanFixture()));
    }

    @Test
    void closedSqlExceptionListPassesSqliteConfinedButNothingElse() throws IOException {
        writeSource("com/nexus/application/NexusApplicationFactory.java", """
                package com.nexus.application;

                import java.sql.SQLException;

                class NexusApplicationFactory {
                }
                """);
        writeSource("com/nexus/application/OtherFactory.java", """
                package com.nexus.application;

                import java.sql.SQLException;

                class OtherFactory {
                }
                """);
        writeSource("com/nexus/application/NexusApplication.java", """
                package com.nexus.application;

                import java.sql.SQLException;

                class NexusApplication {
                }
                """);
        writeSource("com/nexus/cli/NexusCli.java", """
                package com.nexus.cli;

                import java.sql.SQLException;

                class NexusCli {
                }
                """);

        assertEquals(List.of(
                        "[sqlite-confine] com.nexus.application.NexusApplication -> java.sql.SQLException",
                        "[sqlite-confine] com.nexus.application.OtherFactory -> java.sql.SQLException",
                        "[sqlite-confine] com.nexus.cli.NexusCli -> java.sql.SQLException"),
                CoreArchitectureRules.sqliteConfined(scanFixture()));
    }

    @Test
    void upwardImportFromProjectFailsProjectLeaf() throws IOException {
        writeSource("com/nexus/project/ProjectId.java", """
                package com.nexus.project;

                import com.nexus.index.IndexRepository;
                import com.nexus.project.model.Name;

                class ProjectId {
                }
                """);

        assertEquals(List.of("[project-feuille] com.nexus.project.ProjectId -> com.nexus.index.IndexRepository"),
                CoreArchitectureRules.projectLeaf(scanFixture()));
    }

    @Test
    void searchImportFromIndexFailsIndexWithoutSearchButNotFromTheServicePackage() throws IOException {
        writeSource("com/nexus/index/Publisher.java", """
                package com.nexus.index;

                import com.nexus.search.SearchIndex;
                import com.nexus.project.ProjectDescriptor;

                class Publisher {
                }
                """);
        writeSource("com/nexus/index/scan/Scanner.java", """
                package com.nexus.index.scan;

                import com.nexus.search.semantic.SemanticIndexingService;

                class Scanner {
                }
                """);
        writeSource("com/nexus/index/service/Service.java", """
                package com.nexus.index.service;

                import com.nexus.search.SearchIndex;

                class Service {
                }
                """);

        assertEquals(List.of(
                        "[index-sans-search] com.nexus.index.Publisher -> com.nexus.search.SearchIndex",
                        "[index-sans-search] com.nexus.index.scan.Scanner -> com.nexus.search.semantic.SemanticIndexingService"),
                CoreArchitectureRules.indexWithoutSearch(scanFixture()));
    }

    @Test
    void contextImportFromASourceFailsContextSourceWithoutContext() throws IOException {
        writeSource("com/nexus/context/source/git/Provider.java", """
                package com.nexus.context.source.git;

                import com.nexus.context.ContextFragment;
                import com.nexus.context.model.ContextItem;
                import com.nexus.context.source.ContextSourceProvider;

                class Provider {
                }
                """);
        writeSource("com/nexus/context/Builder.java", """
                package com.nexus.context;

                import com.nexus.context.source.ContextSourceProvider;

                class Builder {
                }
                """);

        assertEquals(List.of("[context-source-sans-context] com.nexus.context.source.git.Provider"
                        + " -> com.nexus.context.ContextFragment"),
                CoreArchitectureRules.contextSourceWithoutContext(scanFixture()));
    }

    @Test
    void searchImportFromRankingFailsRankingWithoutSearchButNotTheCandidateModel() throws IOException {
        writeSource("com/nexus/ranking/Ranker.java", """
                package com.nexus.ranking;

                import com.nexus.search.SearchService;
                import com.nexus.search.candidate.SearchCandidate;

                class Ranker {
                }
                """);
        writeSource("com/nexus/ranking/graph/Enricher.java", """
                package com.nexus.ranking.graph;

                import com.nexus.search.*;

                class Enricher {
                }
                """);

        assertEquals(List.of(
                        "[ranking-sans-search] com.nexus.ranking.Ranker -> com.nexus.search.SearchService",
                        "[ranking-sans-search] com.nexus.ranking.graph.Enricher -> com.nexus.search.*"),
                CoreArchitectureRules.rankingWithoutSearch(scanFixture()));
    }

    @Test
    void ollamaImportFromThePortFailsSearchSemanticWithoutOllama() throws IOException {
        writeSource("com/nexus/search/semantic/Configuration.java", """
                package com.nexus.search.semantic;

                import com.nexus.search.semantic.ollama.OllamaEmbeddingProvider;

                class Configuration {
                }
                """);
        writeSource("com/nexus/search/semantic/ollama/OllamaEmbeddingProvider.java", """
                package com.nexus.search.semantic.ollama;

                import com.nexus.search.semantic.EmbeddingProvider;

                class OllamaEmbeddingProvider {
                }
                """);

        assertEquals(List.of("[search-semantic-sans-ollama] com.nexus.search.semantic.Configuration"
                        + " -> com.nexus.search.semantic.ollama.OllamaEmbeddingProvider"),
                CoreArchitectureRules.searchSemanticWithoutOllama(scanFixture()));
    }

    @Test
    void rankingImportingSearchFailsTheEmptyBaselineAndNamesBothPackages() throws IOException {
        writeSource("com/nexus/ranking/Ranker.java", """
                package com.nexus.ranking;

                import com.nexus.search.SearchService;

                class Ranker {
                }
                """);
        writeSource("com/nexus/search/SearchService.java", """
                package com.nexus.search;

                import com.nexus.ranking.Ranker;

                class SearchService {
                }
                """);

        assertEquals(List.of(
                        "[cycles-baseline] nouvelle arête de cycle entre packages : com.nexus.ranking -> com.nexus.search",
                        "[cycles-baseline] nouvelle arête de cycle entre packages : com.nexus.search -> com.nexus.ranking"),
                CoreArchitectureRules.cycleBaseline(scanFixture().cycleEdges(), new TreeSet<>()));
    }

    @Test
    void qualifiedSearchNameWithoutImportInRankingFailsTheEmptyBaseline() throws IOException {
        writeSource("com/nexus/ranking/Ranker.java", """
                package com.nexus.ranking;

                class Ranker {
                    Class<?> service() {
                        return com.nexus.search.SearchService.class;
                    }
                }
                """);
        writeSource("com/nexus/search/SearchService.java", """
                package com.nexus.search;

                import com.nexus.ranking.Ranker;

                class SearchService {
                }
                """);

        assertEquals(List.of(
                        "[cycles-baseline] nouvelle arête de cycle entre packages : com.nexus.ranking -> com.nexus.search",
                        "[cycles-baseline] nouvelle arête de cycle entre packages : com.nexus.search -> com.nexus.ranking"),
                CoreArchitectureRules.cycleBaseline(scanFixture().cycleEdges(), new TreeSet<>()));
    }

    @Test
    void qualifiedSearchNameWithoutImportInProjectFailsProjectLeaf() throws IOException {
        writeSource("com/nexus/project/ProjectId.java", """
                package com.nexus.project;

                class ProjectId {
                    void search(Object service) {
                        com.nexus.search.SearchService typed = (com.nexus.search.SearchService) service;
                    }
                }
                """);
        writeSource("com/nexus/search/SearchService.java", """
                package com.nexus.search;

                interface SearchService {
                }
                """);

        assertEquals(List.of("[project-feuille] com.nexus.project.ProjectId -> com.nexus.search.SearchService"),
                CoreArchitectureRules.projectLeaf(scanFixture()));
    }

    @Test
    void qualifiedCoreNameInCommentsOrStringsIsNotADependency() throws IOException {
        writeSource("com/nexus/project/ProjectId.java", """
                package com.nexus.project;

                /**
                 * Cité par {@link com.nexus.search.SearchService}, sans en dépendre.
                 */
                class ProjectId {
                    // com.nexus.search.SearchService dans un commentaire ne compte pas.
                    String text = "com.nexus.search.SearchService";
                }
                """);
        writeSource("com/nexus/search/SearchService.java", """
                package com.nexus.search;

                import com.nexus.project.ProjectId;

                interface SearchService {
                }
                """);

        JavaSourceGraph graph = scanFixture();
        assertEquals(List.of(), CoreArchitectureRules.projectLeaf(graph));
        assertEquals(new TreeSet<>(), graph.cycleEdges());
    }

    @Test
    void newCycleEdgeFailsTheBaselineAndNamesThePackages() throws IOException {
        writeCycleFixture();

        List<String> violations = CoreArchitectureRules.cycleBaseline(scanFixture().cycleEdges(),
                new TreeSet<>(List.of("com.nexus.a -> com.nexus.b")));

        assertEquals(List.of("[cycles-baseline] nouvelle arête de cycle entre packages : com.nexus.b -> com.nexus.a"),
                violations);
    }

    @Test
    void staleBaselineEntryFailsAndAsksForItsRemoval() throws IOException {
        writeSource("com/nexus/a/A.java", """
                package com.nexus.a;

                import com.nexus.b.B;

                class A {
                }
                """);
        writeSource("com/nexus/b/B.java", """
                package com.nexus.b;

                class B {
                }
                """);

        List<String> violations = CoreArchitectureRules.cycleBaseline(scanFixture().cycleEdges(),
                new TreeSet<>(List.of("com.nexus.a -> com.nexus.b")));

        assertEquals(List.of("[cycles-baseline] l'arête com.nexus.a -> com.nexus.b n'appartient plus à un cycle :"
                + " retirer l'entrée de la baseline"), violations);
    }

    @Test
    void cycleEdgesKeepOnlyEdgesInsideAStronglyConnectedComponent() throws IOException {
        writeCycleFixture();
        writeSource("com/nexus/c/C.java", """
                package com.nexus.c;

                import com.nexus.a.A;

                class C {
                }
                """);

        assertEquals(new TreeSet<>(List.of("com.nexus.a -> com.nexus.b", "com.nexus.b -> com.nexus.a")),
                scanFixture().cycleEdges());
    }

    @Test
    void parserReadsStaticWildcardAndQualifiedNamesAndIgnoresCommentsAndStrings() {
        String source = """
                /* import org.apache.lucene.search.Ignored; */
                package com.nexus.ranking;

                // import java.sql.Connection;
                import static org.apache.lucene.util.Constants.JRE_IS_64BIT;
                import com.nexus.index . *;
                import java.util.List;

                /**
                 * Javadoc qui cite {@link org.apache.lucene.search.Query}.
                 */
                class Scorer {
                    String text = "import java.sql.Statement; org.sqlite.SQLiteConfig";
                    String block = \"""
                            org.apache.lucene.index.Term
                            \""";
                    char quote = '"';
                    Object value = java.sql.Types.VARCHAR;
                }
                """;

        JavaSourceGraph.SourceFile file = JavaSourceGraph.parse(Path.of("com", "nexus", "ranking", "Scorer.java"),
                source, CoreArchitectureRules.WATCHED_QUALIFIED_PREFIXES);

        assertEquals("com.nexus.ranking", file.packageName());
        assertEquals("com.nexus.ranking.Scorer", file.className());
        assertEquals(List.of("org.apache.lucene.util.Constants.JRE_IS_64BIT", "com.nexus.index.*", "java.util.List"),
                file.imports());
        assertEquals(List.of("java.sql.Types.VARCHAR"), file.qualifiedReferences());
    }

    private void writeCycleFixture() throws IOException {
        writeSource("com/nexus/a/A.java", """
                package com.nexus.a;

                import com.nexus.b.B;

                class A {
                }
                """);
        writeSource("com/nexus/b/B.java", """
                package com.nexus.b;

                import com.nexus.a.A;

                class B {
                }
                """);
    }

    private void writeSource(String relativePath, String content) throws IOException {
        Path target = fixture.resolve(relativePath);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }

    private JavaSourceGraph scanFixture() {
        return JavaSourceGraph.scan(fixture, CoreArchitectureRules.WATCHED_QUALIFIED_PREFIXES);
    }

    private static SortedSet<String> readCycleBaseline() throws IOException {
        return new TreeSet<>(baselineLines());
    }

    /** Lignes utiles de la baseline : ni vides, ni commentaires {@code #}. */
    private static List<String> baselineLines() throws IOException {
        try (InputStream input = CoreArchitectureTest.class.getResourceAsStream(CYCLE_BASELINE)) {
            assertNotNull(input, "Baseline de cycles introuvable : " + CYCLE_BASELINE);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .toList();
        }
    }

    /** Lit le tableau de la matrice dans l'ADR ARCH-0092 : {@code | `package` | `cible`, `cible` |}. */
    private static SortedMap<String, SortedSet<String>> readAdrMatrix() throws IOException {
        List<String> lines = Files.readAllLines(ADR_MATRIX, StandardCharsets.UTF_8);
        SortedMap<String, SortedSet<String>> table = new TreeMap<>();
        for (String line : lines) {
            if (!line.startsWith("| `")) {
                continue;
            }
            String[] cells = line.split("\\|");
            String pkg = CoreDependencyMatrix.ROOT + cells[1].strip().replace("`", "");
            String targets = cells[2].strip();
            SortedSet<String> allowed = new TreeSet<>();
            if (targets.startsWith("tous")) {
                allowed.addAll(CoreDependencyMatrix.entries().keySet());
                allowed.remove(pkg);
                allowed.remove(CoreDependencyMatrix.CLI);
            } else if (!targets.equals("aucun")) {
                for (String target : targets.split(",")) {
                    allowed.add(CoreDependencyMatrix.ROOT + target.strip().replace("`", ""));
                }
            }
            assertNull(table.put(pkg, allowed), "Entrée en double dans l'ADR : " + pkg);
        }
        return table;
    }

    private static void assertNoViolation(List<String> violations) {
        assertTrue(violations.isEmpty(), () -> violations.size() + " violation(s) :\n" + String.join("\n", violations));
    }
}
