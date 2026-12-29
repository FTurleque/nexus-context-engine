package com.nexus.context;

import com.nexus.context.model.ContextItem;
import com.nexus.context.source.ContextDiscoveryLimits;
import com.nexus.project.FederatedScopePolicy;
import com.nexus.project.FederationDeadlinePolicy;
import com.nexus.index.IndexingDiagnostic;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRepository;
import com.nexus.project.ProjectSourceType;
import com.nexus.ranking.DeterministicContextRanker;
import com.nexus.search.SearchService;
import com.nexus.search.SearchStrategy;
import com.nexus.search.candidate.CandidateType;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.search.candidate.SearchSignals;
import com.nexus.token.HeuristicTokenEstimator;
import com.nexus.token.TokenEstimator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FederatedContextServiceTest {

    @TempDir
    Path root;

    @Test
    void enforcesGlobalBudgetProjectProvenanceAndCrossProjectDeduplication() {
        ProjectDescriptor first = project("first", root.resolve("first"));
        ProjectDescriptor second = project("second", root.resolve("second"));

        ContextBuilder builder = request -> {
            ProjectDescriptor project = request.projectId().equals(first.id()) ? first : second;
            ContextItem shared = item(project.rootPath().resolve("AGENTS.md"), "shared instructions", 60);
            ContextItem unique = item(project.rootPath().resolve("src/Main.java"), project.name(), 40);
            return new ContextBundle(
                    List.of(shared, unique),
                    request.tokenBudget(),
                    100,
                    List.of(),
                    Map.of("project", project.name()));
        };

        FederatedContextBundle bundle = new FederatedContextService(builder).build(
                List.of(first, second),
                "task",
                200,
                Set.of(),
                Map.of(),
                true);

        assertEquals(3, bundle.items().size());
        assertEquals(140, bundle.estimatedTokens());
        assertTrue(bundle.estimatedTokens() <= bundle.tokenBudget());
        assertEquals(1, bundle.metadata().get("crossProjectDeduplicatedItems"));
        assertEquals(0, bundle.metadata().get("starvedProjectCount"));
        assertEquals(
                Set.of(first.id(), second.id()),
                bundle.items().stream().map(item -> item.project().id()).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void refillsBudgetReleasedByASparseProject() {
        ProjectDescriptor sparse = project("sparse", root.resolve("sparse"));
        ProjectDescriptor rich = project("rich", root.resolve("rich"));

        ContextBuilder builder = request -> {
            if (request.projectId().equals(sparse.id())) {
                return withinBudget(
                        request.tokenBudget(),
                        List.of(item(sparse.rootPath().resolve("README.md"), "small", 20)));
            }
            return withinBudget(
                    request.tokenBudget(),
                    List.of(
                            item(rich.rootPath().resolve("A.java"), "A", 60),
                            item(rich.rootPath().resolve("B.java"), "B", 40),
                            item(rich.rootPath().resolve("C.java"), "C", 50)));
        };

        FederatedContextBundle bundle = new FederatedContextService(builder).build(
                List.of(sparse, rich),
                "task",
                200,
                Set.of(),
                Map.of(),
                true);

        assertEquals(170, bundle.estimatedTokens());
        assertEquals(4, bundle.items().size());
        assertEquals(50, bundle.metadata().get("refillTokens"));
        assertEquals(1, bundle.metadata().get("refillItems"));
        assertEquals(30, bundle.metadata().get("unusedTokens"));
        assertEquals("fair-floor-bounded-overfetch-global-refill", bundle.metadata().get("mergePolicy"));
    }

    @Test
    void doesNotLetASmallerLowerRankedItemLeapfrogADeferredCandidate() {
        ProjectDescriptor sparse = project("sparse-order", root.resolve("sparse-order"));
        ProjectDescriptor rich = project("rich-order", root.resolve("rich-order"));

        ContextBuilder builder = request -> {
            if (request.projectId().equals(sparse.id())) {
                return withinBudget(
                        request.tokenBudget(),
                        List.of(item(sparse.rootPath().resolve("README.md"), "sparse", 20)));
            }
            return withinBudget(
                    request.tokenBudget(),
                    List.of(
                            item(rich.rootPath().resolve("High.java"), "high-ranked", 120),
                            item(rich.rootPath().resolve("Low.java"), "lower-ranked", 30)));
        };

        FederatedContextBundle bundle = new FederatedContextService(builder).build(
                List.of(sparse, rich),
                "task",
                200,
                Set.of(),
                Map.of(),
                true);

        assertEquals(3, bundle.items().size());
        assertEquals("sparse", bundle.items().get(0).item().content());
        assertEquals("high-ranked", bundle.items().get(1).item().content());
        assertEquals("lower-ranked", bundle.items().get(2).item().content());
        assertEquals(150, bundle.metadata().get("refillTokens"));
        assertEquals(2, bundle.metadata().get("refillItems"));
    }

    @Test
    void boundsLocalCandidateBudgetsAndRejectsOversizedProjectScopes() {
        List<ProjectDescriptor> projects = new ArrayList<>();
        for (int index = 0; index < 10; index++) {
            projects.add(project("p" + index, root.resolve("p" + index)));
        }
        AtomicInteger candidateBudgetTotal = new AtomicInteger();
        ContextBuilder builder = request -> {
            candidateBudgetTotal.addAndGet(request.tokenBudget());
            return new ContextBundle(List.of(), request.tokenBudget(), 0, List.of(), Map.of());
        };

        FederatedContextBundle bundle = new FederatedContextService(builder).build(
                projects, "task", 1_000, Set.of(), Map.of(), false);

        assertEquals(3_000, candidateBudgetTotal.get());
        assertEquals(3_000, bundle.metadata().get("candidateBudgetTotal"));

        List<ProjectDescriptor> tooMany = new ArrayList<>();
        for (int index = 0; index <= FederatedScopePolicy.MAX_PROJECTS; index++) {
            tooMany.add(project("too-many-" + index, root.resolve("too-many-" + index)));
        }
        assertThrows(IllegalArgumentException.class, () ->
                new FederatedContextService(builder).build(
                        tooMany, "task", 1_000, Set.of(), Map.of(), false));
    }

    @Test
    void sharesOnePhysicalMaterializationBudgetAcrossEveryFederatedProject() {
        ProjectDescriptor first = project("budget-first", root.resolve("budget-first"));
        ProjectDescriptor second = project("budget-second", root.resolve("budget-second"));
        List<ContextMaterializationBudget> observedBudgets = new ArrayList<>();

        ContextBuilder builder = new ContextBuilder() {
            @Override
            public ContextBundle build(ContextRequest request) {
                throw new AssertionError("FederatedContextService must use the shared-budget overload");
            }

            @Override
            public ContextBundle build(
                    ContextRequest request,
                    ContextMaterializationBudget materializationBudget) {
                observedBudgets.add(materializationBudget);
                return new ContextBundle(List.of(), request.tokenBudget(), 0, List.of(), Map.of());
            }
        };

        FederatedContextBundle bundle = new FederatedContextService(builder).build(
                List.of(first, second), "task", 200, Set.of(), Map.of(), false);

        assertEquals(2, observedBudgets.size());
        assertSame(observedBudgets.get(0), observedBudgets.get(1));
        assertEquals(observedBudgets.get(0).limits(), bundle.metadata().get("taskMaterializationLimits"));
        // The reported work is captured before this later snapshot: counters must
        // match exactly, while wall-clock fields may only have advanced since.
        ContextMaterializationBudget.Snapshot reported = assertInstanceOf(
                ContextMaterializationBudget.Snapshot.class, bundle.metadata().get("taskMaterializationWork"));
        ContextMaterializationBudget.Snapshot later = observedBudgets.get(0).snapshot();
        assertEquals(later.openedFiles(), reported.openedFiles());
        assertEquals(later.cumulativeBytes(), reported.cumulativeBytes());
        assertEquals(later.remainingBytes(), reported.remainingBytes());
        assertEquals(later.remainingFiles(), reported.remainingFiles());
        assertTrue(reported.elapsedMillis() <= later.elapsedMillis());
        assertTrue(reported.remainingDurationMillis() >= later.remainingDurationMillis());
    }

    @Test
    void stopsStartingProjectsAtTheGlobalDeadlineAndNamesUnservedProjectsInScopeOrder() {
        List<ProjectDescriptor> scope = fiveProjects();
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
        List<UUID> built = new ArrayList<>();
        ContextBuilder builder = request -> {
            built.add(request.projectId());
            now.updateAndGet(instant -> instant.plusSeconds(10));
            ProjectDescriptor project = scope.stream()
                    .filter(candidate -> candidate.id().equals(request.projectId())).findFirst().orElseThrow();
            return withinBudget(request.tokenBudget(),
                    List.of(item(project.rootPath().resolve("A.java"), project.name(), 10)));
        };
        FederationDeadlinePolicy policy = new FederationDeadlinePolicy(Duration.ofSeconds(15), now::get);

        FederatedContextBundle bundle = new FederatedContextService(builder, policy).build(
                scope, "task", 500, Set.of(), Map.of(), true);

        assertEquals(List.of(scope.get(0).id(), scope.get(1).id()), built);
        assertEquals(
                List.of("c", "d", "e"),
                bundle.unservedProjects().stream().map(ProjectDescriptor::name).toList());
        assertEquals(
                List.of("a", "b"),
                bundle.items().stream().map(item -> item.project().name()).toList());
        assertTrue(bundle.excluded().stream().anyMatch(reason -> reason.startsWith("c: projet non servi")));
    }

    @Test
    void servesEveryProjectWithoutDiagnosticWhenTheDeadlineIsNotReached() {
        List<ProjectDescriptor> scope = fiveProjects();
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
        ContextBuilder builder = request -> {
            ProjectDescriptor project = scope.stream()
                    .filter(candidate -> candidate.id().equals(request.projectId())).findFirst().orElseThrow();
            return withinBudget(request.tokenBudget(),
                    List.of(item(project.rootPath().resolve("A.java"), project.name(), 10)));
        };

        FederatedContextBundle withDeadline = new FederatedContextService(
                builder, new FederationDeadlinePolicy(Duration.ofSeconds(15), now::get))
                .build(scope, "task", 500, Set.of(), Map.of(), false);
        FederatedContextBundle withoutClockProgress = new FederatedContextService(builder).build(
                scope, "task", 500, Set.of(), Map.of(), false);

        assertTrue(withDeadline.unservedProjects().isEmpty());
        assertEquals(withoutClockProgress.items(), withDeadline.items());
        assertEquals(5, withDeadline.items().size());
    }

    @Test
    void federatedExplainCarriesTheLatestGitCacheCountersOnly() {
        List<ProjectDescriptor> scope = fiveProjects().subList(0, 2);
        AtomicInteger calls = new AtomicInteger();
        ContextBuilder builder = request -> new ContextBundle(
                List.of(), request.tokenBudget(), 0, List.of(),
                Map.of("gitContextCache", Map.of("hits", calls.incrementAndGet())));

        FederatedContextBundle explained = new FederatedContextService(builder).build(
                scope, "task", 200, Set.of(), Map.of(), true);
        FederatedContextBundle plain = new FederatedContextService(builder).build(
                scope, "task", 200, Set.of(), Map.of(), false);

        assertEquals(Map.of("hits", 2), explained.metadata().get("gitContextCache"));
        assertTrue(!plain.metadata().containsKey("gitContextCache"));
    }

    @Test
    void theSearchesOfEveryProjectDoNotConsumeTheSharedMaterializationDeadline() throws Exception {
        TimedFederation federation = new TimedFederation(20_000L, 0L);

        FederatedContextBundle bundle = federation.build(true);

        assertEquals(40_000L, federation.elapsedMillis());
        assertEquals(List.of("first", "second"), bundle.items().stream().map(item -> item.project().name()).toList());
        ContextMaterializationBudget.Snapshot work = work(bundle);
        assertEquals(2, work.openedFiles());
        assertEquals(0L, work.elapsedMillis());
        assertEquals(List.of(), bundle.excluded());
    }

    @Test
    void theMaterializationOfOneProjectClosesTheReadingOfTheNext() throws Exception {
        TimedFederation federation = new TimedFederation(20_000L, 30_000L);

        FederatedContextBundle bundle = federation.build(true);

        assertEquals(List.of("first"), bundle.items().stream().map(item -> item.project().name()).toList());
        ContextMaterializationBudget.Snapshot work = work(bundle);
        assertEquals(1, work.openedFiles(), "aucun fichier du second projet n'est ouvert");
        assertEquals(30_000L, work.elapsedMillis());
        assertEquals(1, bundle.excluded().size(), bundle.excluded().toString());
        String diagnostic = bundle.excluded().getFirst();
        assertTrue(diagnostic.startsWith("second: CONTEXT_READ_REFUSED: "), diagnostic);
        assertTrue(diagnostic.contains("1 candidat(s) non lu(s)"), diagnostic);
        assertTrue(diagnostic.contains("maximum 30000 millisecondes"), diagnostic);
        assertTrue(diagnostic.contains(" : A.txt "), diagnostic);
    }

    @Test
    void withoutExplainAProjectLeftUnreadIsOnlySeenAsStarved() throws Exception {
        FederatedContextBundle bundle = new TimedFederation(0L, 30_000L).build(false);

        assertEquals(List.of(), bundle.excluded());
        assertEquals(List.of("second"), bundle.metadata().get("starvedProjects"));
        assertEquals(30_000L, work(bundle).elapsedMillis());
        assertTrue(!bundle.metadata().containsKey("taskMaterializationDiagnostics"));
    }

    @Test
    void theReadDiagnosticsOfAProjectAreBoundedAndKeepTheLastOnes() {
        List<ProjectDescriptor> scope = fiveProjects().subList(0, 2);
        int limit = IndexingDiagnostic.MAX_DETAILED_PER_CODE / scope.size();
        ContextBuilder builder = request -> {
            int count = request.projectId().equals(scope.getFirst().id()) ? limit : limit + 1;
            List<String> diagnostics = IntStream.rangeClosed(1, count).mapToObj(number -> "D" + number).toList();
            return new ContextBundle(List.of(), request.tokenBudget(), 0, List.of(),
                    Map.of("taskMaterializationDiagnostics", diagnostics));
        };

        List<String> excluded = new FederatedContextService(builder)
                .build(scope, "task", 200, Set.of(), Map.of(), true).excluded();

        assertEquals(2 * limit + 1, excluded.size());
        assertEquals("a: D1", excluded.getFirst());
        assertEquals("a: D" + limit, excluded.get(limit - 1));
        assertEquals("b: 1 diagnostic(s) de lecture précédent(s), non détaillé(s)", excluded.get(limit));
        assertEquals("b: D2", excluded.get(limit + 1));
        assertEquals("b: D" + (limit + 1), excluded.getLast());
    }

    private static ContextMaterializationBudget.Snapshot work(FederatedContextBundle bundle) {
        return assertInstanceOf(
                ContextMaterializationBudget.Snapshot.class, bundle.metadata().get("taskMaterializationWork"));
    }

    /**
     * Deux projets d'un fichier et le constructeur de contexte réel, sur une horloge que seules avancent
     * chaque recherche et la première matérialisation.
     */
    private final class TimedFederation {
        private final AtomicLong nanos = new AtomicLong();
        private final List<ProjectDescriptor> scope =
                List.of(project("first", root.resolve("first")), project("second", root.resolve("second")));
        private final FederatedContextService service;

        private TimedFederation(long searchMillis, long firstMaterializationMillis) throws IOException {
            for (ProjectDescriptor project : scope) {
                Files.createDirectories(project.rootPath());
                Files.writeString(project.rootPath().resolve("A.txt"), "contenu de " + project.name() + "\n");
            }
            SearchStrategy search = (project, query, limit) -> {
                advance(searchMillis);
                return List.of(new SearchCandidate("file:A.txt", CandidateType.FILE,
                        project.rootPath().resolve("A.txt"), null, "", Map.of(SearchSignals.LEXICAL, 1.0d)));
            };
            AtomicBoolean materialized = new AtomicBoolean();
            TokenEstimator estimator = text -> {
                if (materialized.compareAndSet(false, true)) {
                    advance(firstMaterializationMillis);
                }
                return new HeuristicTokenEstimator().estimate(text);
            };
            ContextBuilder local = new DefaultContextBuilder(
                    projects(),
                    new SearchService(List.of(search), List.of(), new DeterministicContextRanker()),
                    new ContextFragmentFactory(estimator),
                    new FragmentMerger(),
                    new BudgetedContextSelector(estimator),
                    estimator);
            service = new FederatedContextService(
                    local, FederationDeadlinePolicy.defaults(), ContextMaterializationLimits.defaults(),
                    ContextDiscoveryLimits.defaults(), nanos::get);
        }

        private FederatedContextBundle build(boolean explain) {
            return service.build(scope, "contenu", 400, Set.of(), Map.of(), explain);
        }

        private void advance(long millis) {
            nanos.addAndGet(millis * 1_000_000L);
        }

        private long elapsedMillis() {
            return nanos.get() / 1_000_000L;
        }

        private ProjectRepository projects() {
            return (ProjectRepository) Proxy.newProxyInstance(
                    FederatedContextServiceTest.class.getClassLoader(),
                    new Class<?>[] {ProjectRepository.class},
                    (proxy, method, arguments) -> {
                        if (!method.getName().equals("findById")) {
                            throw new UnsupportedOperationException(method.getName());
                        }
                        return scope.stream().filter(project -> project.id().equals(arguments[0])).findFirst();
                    });
        }
    }

    private List<ProjectDescriptor> fiveProjects() {
        return List.of("a", "b", "c", "d", "e").stream()
                .map(name -> project(name, root.resolve(name)))
                .toList();
    }

    private static ContextBundle withinBudget(int tokenBudget, List<ContextItem> candidates) {
        List<ContextItem> selected = new ArrayList<>();
        int tokens = 0;
        for (ContextItem candidate : candidates) {
            if (tokens + candidate.estimatedTokens() <= tokenBudget) {
                selected.add(candidate);
                tokens += candidate.estimatedTokens();
            }
        }
        return new ContextBundle(selected, tokenBudget, tokens, List.of(), Map.of());
    }

    private static ProjectDescriptor project(String name, Path path) {
        return new ProjectDescriptor(
                UUID.randomUUID(), name, path, ProjectSourceType.LOCAL,
                Set.of("java"), Set.of(), null, IndexStatus.READY);
    }

    private static ContextItem item(Path path, String content, int tokens) {
        return new ContextItem(
                CandidateType.FILE,
                path,
                null,
                1,
                1,
                content,
                1.0d,
                Map.of("test", 1.0d),
                List.of("test"),
                tokens,
                false);
    }
}
