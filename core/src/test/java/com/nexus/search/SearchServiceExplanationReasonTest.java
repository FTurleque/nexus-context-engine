package com.nexus.search;

import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import com.nexus.ranking.DeterministicContextRanker;
import com.nexus.ranking.RankedCandidate;
import com.nexus.search.candidate.CandidateEnricher;
import com.nexus.search.candidate.CandidateType;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.search.candidate.SearchExplanations;
import com.nexus.search.candidate.SearchSignals;
import com.nexus.testsupport.RecordedExplanations;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SearchServiceExplanationReasonTest {

    private static final String REASON = "signal indisponible";
    private static final String STRATEGY_REASON = "stratégie indisponible";
    private static final String CANDIDATE_REASON = "repli";

    @TempDir
    Path temporaryDirectory;

    @Test
    void appendsEnricherResultReasonsOnceToEveryExplainedCandidate() throws Exception {
        List<RankedCandidate> ranked = service().search(project(), "needle", 10, true);

        assertEquals(2, ranked.size());
        for (RankedCandidate candidate : ranked) {
            assertEquals(REASON, candidate.reasons().getLast());
            assertEquals(1, candidate.reasons().stream().filter(REASON::equals).count());
        }
    }

    @Test
    void appendsACandidateReasonToThatCandidateOnlyBeforeTheResultReasons() throws Exception {
        List<RankedCandidate> ranked = service().search(project(), "needle", 10, true);

        List<String> first = ranked.getFirst().reasons();
        List<String> second = ranked.getLast().reasons();
        assertEquals("a", ranked.getFirst().candidate().id());
        assertEquals(List.of(CANDIDATE_REASON, STRATEGY_REASON, REASON), first.subList(1, first.size()));
        assertEquals(List.of(STRATEGY_REASON, REASON), second.subList(1, second.size()));
    }

    @Test
    void leavesReasonsEmptyWithoutExplanation() throws Exception {
        List<RankedCandidate> ranked = service().search(project(), "needle", 10, false);

        assertEquals(2, ranked.size());
        ranked.forEach(candidate -> assertEquals(List.of(), candidate.reasons()));
    }

    @Test
    void aStrategyOrAnEnricherWithoutExplanationIsCalledThroughTheDefaultMethod() throws Exception {
        SearchStrategy strategy = (project, query, limit) -> List.of(candidate("a"));
        CandidateEnricher plain = (project, candidates) -> List.of();
        RecordedExplanations explanations = new RecordedExplanations();

        assertEquals(List.of(candidate("a")),
                strategy.search(project(), "needle", 10, SearchQueryContext.create(), explanations));
        assertEquals(List.of(), plain.enrich(project(), List.of(candidate("a")), explanations));
        assertEquals(List.of(), explanations.results());
        assertEquals(Map.of(), explanations.candidates());
    }

    private SearchService service() {
        SearchStrategy strategy = new SearchStrategy() {
            @Override
            public List<SearchCandidate> search(ProjectDescriptor project, String query, int limit) {
                return List.of(candidate("a"), candidate("b"));
            }

            @Override
            public List<SearchCandidate> search(ProjectDescriptor project, String query, int limit,
                                                SearchQueryContext queryContext, SearchExplanations explanations) {
                explanations.result(STRATEGY_REASON);
                explanations.candidate("a", CANDIDATE_REASON);
                explanations.candidate("a", CANDIDATE_REASON);
                explanations.candidate("absent", CANDIDATE_REASON);
                return search(project, query, limit);
            }
        };
        CandidateEnricher failing = new CandidateEnricher() {
            @Override
            public List<SearchCandidate> enrich(ProjectDescriptor project, List<SearchCandidate> candidates) {
                return candidates;
            }

            @Override
            public List<SearchCandidate> enrich(ProjectDescriptor project, List<SearchCandidate> candidates,
                                                SearchExplanations explanations) {
                explanations.result(REASON);
                explanations.result(REASON);
                return candidates;
            }
        };
        return new SearchService(List.of(strategy), List.of(failing), new DeterministicContextRanker());
    }

    private SearchCandidate candidate(String id) {
        return new SearchCandidate(id, CandidateType.FILE, temporaryDirectory.resolve(id + ".java"), null, id,
                Map.of(SearchSignals.LEXICAL, 0.5d));
    }

    private ProjectDescriptor project() {
        return new ProjectDescriptor(UUID.randomUUID(), "explain", temporaryDirectory.toAbsolutePath().normalize(),
                ProjectSourceType.LOCAL, Set.of(), Set.of(), null, IndexStatus.READY);
    }
}
