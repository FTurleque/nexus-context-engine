package com.nexus.context;

import com.nexus.config.NexusPaths;
import com.nexus.context.model.ContextFragment;
import com.nexus.context.model.ContextItem;
import com.nexus.context.source.ContextDiscoveryLimits;
import com.nexus.context.source.DiscoveryBudgets;
import com.nexus.context.source.git.GitContextQuery;
import com.nexus.context.source.git.GitContextResult;
import com.nexus.context.source.git.GitContextSourceProvider;
import com.nexus.index.IndexRepository;
import com.nexus.index.service.ProjectIndexingService;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.index.scan.ProjectScanner;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRegistry;
import com.nexus.project.ProjectRepository;
import com.nexus.ranking.DeterministicContextRanker;
import com.nexus.ranking.graph.GraphCandidateEnricher;
import com.nexus.search.candidate.CandidateType;
import com.nexus.search.SearchIndex;
import com.nexus.search.SearchService;
import com.nexus.search.SearchStrategy;
import com.nexus.search.SymbolSearchStrategy;
import com.nexus.search.lucene.LuceneFileSearchStrategy;
import com.nexus.search.lucene.LuceneSearchIndex;
import com.nexus.token.HeuristicTokenEstimator;
import com.nexus.token.TokenEstimator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultContextBuilderIntegrationTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void buildsDeterministicSymbolFirstContextWithinBudget() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("project"));
        writeJava(projectRoot, "demo/OrderRepository.java", """
                package demo;
                interface OrderRepository {
                    void save(String orderId);
                }
                """);
        writeJava(projectRoot, "demo/OrderService.java", """
                package demo;
                import demo.OrderRepository;
                class OrderService {
                    private final OrderRepository repository;
                    OrderService(OrderRepository repository) { this.repository = repository; }
                    void create(String orderId) { repository.save(orderId); }
                }
                """);

        Fixture fixture = fixture(projectRoot, "orders");
        fixture.indexingService().index(fixture.project().id());

        ContextRequest request = new ContextRequest(
                fixture.project().id(),
                "OrderService create order",
                120,
                Set.of(CandidateType.FILE, CandidateType.SYMBOL),
                Map.of(),
                true);
        ContextBundle first = fixture.contextBuilder().build(request);
        ContextBundle second = fixture.contextBuilder().build(request);

        assertFalse(first.items().isEmpty());
        assertTrue(first.estimatedTokens() <= first.tokenBudget());
        assertTrue(first.items().stream().allMatch(item -> !item.path().isAbsolute()));
        assertTrue(first.items().stream().anyMatch(item ->
                item.path().toString().replace('\\', '/').endsWith("demo/OrderService.java")));
        assertEquals(first.items(), second.items());
        assertEquals(first.estimatedTokens(), second.estimatedTokens());
        assertTrue(((Number) first.metadata().get("reductionRatio")).doubleValue() >= 0.0d);
        assertTrue(((Number) first.metadata().get("selectedEstimatedTokens")).intValue() <= 120);
    }

    @Test
    void truncatesLargeRelevantFragmentWithoutExceedingBudget() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("large-project"));
        StringBuilder source = new StringBuilder("package demo;\nclass LargeService {\n");
        for (int index = 0; index < 80; index++) {
            source.append("    void step").append(index).append("() { System.out.println(\"")
                    .append(index).append("\"); }\n");
        }
        source.append("}\n");
        writeJava(projectRoot, "demo/LargeService.java", source.toString());

        Fixture fixture = fixture(projectRoot, "large");
        fixture.indexingService().index(fixture.project().id());

        ContextBundle bundle = fixture.contextBuilder().build(new ContextRequest(
                fixture.project().id(),
                "LargeService",
                60,
                Set.of(),
                Map.of(),
                true));

        assertFalse(bundle.items().isEmpty());
        assertTrue(bundle.estimatedTokens() <= 60);
        assertTrue(bundle.items().stream().anyMatch(ContextItem::truncated));
        assertTrue(((Number) bundle.metadata().get("truncatedItems")).intValue() >= 1);
    }

    @Test
    void disablesGitBelowThresholdAndSelectsItWhenBudgetAllows() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("git-budget-project"));
        writeJava(projectRoot, "demo/OrderService.java", """
                package demo;
                class OrderService {
                    void create() {}
                }
                """);

        AtomicInteger providerCalls = new AtomicInteger();
        GitContextSourceProvider provider = new GitContextSourceProvider() {
            @Override
            public String id() {
                return "test-git";
            }

            @Override
            public GitContextResult discover(GitContextQuery query) {
                providerCalls.incrementAndGet();
                ContextFragment fragment = new ContextFragment(
                        CandidateType.GIT,
                        Path.of(".nexus/git/recent-commits.md"),
                        null,
                        1,
                        2,
                        "# Git recent context\n- recent order change\n",
                        0.8d,
                        Map.of("gitContextScore", 0.8d),
                        List.of("test Git context"));
                return new GitContextResult(List.of(fragment), true, true, 3, 1, 0, List.of());
            }
        };

        Fixture fixture = fixture(projectRoot, "git-budget", provider);
        fixture.indexingService().index(fixture.project().id());

        ContextBundle strict = fixture.contextBuilder().build(new ContextRequest(
                fixture.project().id(),
                "OrderService",
                180,
                Set.of(),
                Map.of(),
                true));
        assertEquals(0, providerCalls.get());
        assertFalse((Boolean) strict.metadata().get("gitEnabled"));
        assertTrue(strict.items().stream().noneMatch(item -> item.type() == CandidateType.GIT));

        ContextBundle comfortable = fixture.contextBuilder().build(new ContextRequest(
                fixture.project().id(),
                "OrderService",
                600,
                Set.of(),
                Map.of(),
                true));
        assertEquals(1, providerCalls.get());
        assertTrue((Boolean) comfortable.metadata().get("gitEnabled"));
        assertTrue(comfortable.estimatedTokens() <= 600);
        assertTrue(comfortable.items().stream().anyMatch(item -> item.type() == CandidateType.GIT));
        assertTrue(((Number) comfortable.metadata().get("gitSelectedItems")).intValue() >= 1);
    }

    @Test
    void exposesGitCacheCountersInExplainMetadataOnly() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("git-cache-project"));
        writeJava(projectRoot, "demo/OrderService.java", """
                package demo;
                class OrderService {
                    void create() {}
                }
                """);
        GitContextSourceProvider provider = new GitContextSourceProvider() {
            @Override
            public String id() {
                return "cached-git";
            }

            @Override
            public GitContextResult discover(GitContextQuery query) {
                return new GitContextResult(List.of(), true, true, 0, 0, 0, List.of());
            }

            @Override
            public Map<String, Object> cacheStatistics() {
                return Map.of("capacity", 100, "entries", 1, "hits", 3, "misses", 1, "evictions", 0);
            }
        };
        Fixture fixture = fixture(projectRoot, "git-cache", provider);
        fixture.indexingService().index(fixture.project().id());

        ContextBundle explained = fixture.contextBuilder().build(new ContextRequest(
                fixture.project().id(), "OrderService", 600, Set.of(), Map.of(), true));
        ContextBundle plain = fixture.contextBuilder().build(new ContextRequest(
                fixture.project().id(), "OrderService", 600, Set.of(), Map.of(), false));

        assertEquals(
                Map.of("capacity", 100, "entries", 1, "hits", 3, "misses", 1, "evictions", 0),
                explained.metadata().get("gitContextCache"));
        assertFalse(plain.metadata().containsKey("gitContextCache"));
    }

    @Test
    void aLongMaterializationDoesNotConsumeTheDiscoveryDeadline() throws Exception {
        Fixture fixture = largeJsonFixture("long-materialization");

        // Chaque lecture d'horloge de matérialisation avance de 1 s : 20 s au moins, au-delà des 15 s de découverte.
        ContextBundle bundle = buildWithClock(fixture, Long.MAX_VALUE / 4);

        assertTrue(bundle.items().stream().anyMatch(item -> item.path().toString().endsWith(".json")));
        assertEquals(List.of(), bundle.metadata().get("taskMaterializationDiagnostics"));
    }

    @Test
    void anExhaustedMaterializationBudgetGivesAPartialContextWithADiagnostic() throws Exception {
        Fixture fixture = largeJsonFixture("exhausted-materialization");

        ContextBundle bundle = buildWithClock(
                fixture, ContextMaterializationLimits.defaults().maxDurationMillis());

        assertTrue(bundle.items().stream().anyMatch(item -> item.path().toString().endsWith(".json")));
        List<?> diagnostics = (List<?>) bundle.metadata().get("taskMaterializationDiagnostics");
        assertEquals(2, diagnostics.size(), diagnostics.toString());
        assertTrue(diagnostics.getFirst().toString().contains("CONTEXT_READ_REFUSED"), diagnostics.toString());
        assertTrue(diagnostics.getFirst().toString().contains("candidat(s) non lu(s)"), diagnostics.toString());
        assertTrue(diagnostics.getLast().toString().matches(
                "CONTEXT_SELECTION_TIME_LIMIT: [1-9][0-9]* fragment\\(s\\) non sélectionné.*"), diagnostics.toString());
        assertFalse(diagnostics.toString().contains(temporaryDirectory.toString()), diagnostics.toString());
    }

    @Test
    void aSearchAndADiscoveryLongerThanTheMaterializationDeadlineDoNotConsumeIt() throws Exception {
        AtomicLong nanos = new AtomicLong();
        long longerThanTheDeadline = 31_000_000_000L;
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("long-search"));
        writeJava(projectRoot, "demo/OrderService.java", "package demo;\nclass OrderService {}\n");
        GitContextSourceProvider slowDiscovery = new GitContextSourceProvider() {
            @Override
            public String id() {
                return "slow-git";
            }

            @Override
            public GitContextResult discover(GitContextQuery query) {
                nanos.addAndGet(longerThanTheDeadline);
                return new GitContextResult(List.of(), true, true, 0, 0, 0, List.of());
            }
        };
        Fixture fixture = fixture(projectRoot, "long-search", slowDiscovery,
                () -> nanos.addAndGet(longerThanTheDeadline));
        fixture.indexingService().index(fixture.project().id());
        ContextMaterializationBudget budget = new ContextMaterializationBudget(
                ContextMaterializationLimits.defaults(), nanos::get);

        ContextBundle bundle = fixture.contextBuilder().build(
                new ContextRequest(fixture.project().id(), "OrderService", 600, Set.of(), Map.of(), true),
                budget,
                DiscoveryBudgets.withClock(ContextDiscoveryLimits.defaults(), () -> 0L));

        assertEquals(2 * longerThanTheDeadline, nanos.get(), "recherche et découverte ont eu lieu");
        assertTrue(bundle.items().stream().anyMatch(item -> item.path().endsWith("OrderService.java")));
        assertEquals(List.of(), bundle.metadata().get("taskMaterializationDiagnostics"));
        assertEquals(1, budget.snapshot().openedFiles());
        assertEquals(0L, budget.snapshot().elapsedMillis());
    }

    private Fixture largeJsonFixture(String name) throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve(name));
        Files.writeString(projectRoot.resolve("README.md"), "# Lisez-moi\n");
        for (int index = 0; index < 12; index++) {
            Files.writeString(projectRoot.resolve("data-" + index + ".json"),
                    "{\"sharedterm\": " + index + "}\n");
        }
        Fixture fixture = fixture(projectRoot, name);
        fixture.indexingService().index(fixture.project().id());
        return fixture;
    }

    private static ContextBundle buildWithClock(Fixture fixture, long maxMaterializationMillis) {
        AtomicLong nanos = new AtomicLong();
        ContextMaterializationLimits defaults = ContextMaterializationLimits.defaults();
        ContextMaterializationLimits limits = new ContextMaterializationLimits(
                defaults.maxCumulativeBytes(), defaults.maxOpenedFiles(),
                Math.min(maxMaterializationMillis, 300_000L));
        return fixture.contextBuilder().build(
                new ContextRequest(fixture.project().id(), "sharedterm", 2_000, Set.of(), Map.of(), true),
                new ContextMaterializationBudget(limits, () -> nanos.addAndGet(1_000_000_000L)),
                DiscoveryBudgets.withClock(ContextDiscoveryLimits.defaults(), nanos::get));
    }

    private Fixture fixture(Path projectRoot, String name) throws Exception {
        return fixture(projectRoot, name, null);
    }

    private Fixture fixture(
            Path projectRoot,
            String name,
            GitContextSourceProvider gitContextProvider) throws Exception {
        return fixture(projectRoot, name, gitContextProvider, () -> { });
    }

    /** {@code duringSearch} s'exécute au milieu de chaque recherche. */
    private Fixture fixture(
            Path projectRoot,
            String name,
            GitContextSourceProvider gitContextProvider,
            Runnable duringSearch) throws Exception {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home-" + name));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectDescriptor project = new ProjectRegistry(projectRepository).register(projectRoot, name);
        SearchIndex searchIndex = new LuceneSearchIndex(paths);
        ProjectIndexingService indexingService = ProjectIndexingServices.of(
                projectRepository,
                indexRepository,
                new ProjectScanner(),
                List.of(new JavaParserLanguageAnalyzer()),
                searchIndex);
        SearchStrategy hook = (searched, query, limit) -> {
            duringSearch.run();
            return List.of();
        };
        SearchService searchService = new SearchService(
                List.of(
                        hook,
                        new LuceneFileSearchStrategy(searchIndex),
                        new SymbolSearchStrategy(indexRepository)),
                new GraphCandidateEnricher(indexRepository),
                new DeterministicContextRanker());
        TokenEstimator tokenEstimator = new HeuristicTokenEstimator();
        ContextBuilder contextBuilder = gitContextProvider == null
                ? new DefaultContextBuilder(
                        projectRepository,
                        searchService,
                        new ContextFragmentFactory(tokenEstimator),
                        new FragmentMerger(),
                        new BudgetedContextSelector(tokenEstimator),
                        tokenEstimator)
                : new DefaultContextBuilder(
                        projectRepository,
                        searchService,
                        new ContextFragmentFactory(tokenEstimator),
                        new FragmentMerger(),
                        new BudgetedContextSelector(tokenEstimator),
                        tokenEstimator,
                        List.of(),
                        List.of(),
                        gitContextProvider);
        return new Fixture(project, indexingService, contextBuilder);
    }

    private static void writeJava(Path projectRoot, String relativePath, String content) throws Exception {
        Path source = projectRoot.resolve("src/main/java").resolve(relativePath);
        Files.createDirectories(source.getParent());
        Files.writeString(source, content);
    }

    private record Fixture(
            ProjectDescriptor project,
            ProjectIndexingService indexingService,
            ContextBuilder contextBuilder) {
    }
}
