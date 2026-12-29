package com.nexus.search.lucene;

import com.nexus.paths.RepositoryPath;

import com.nexus.index.FileCategory;
import com.nexus.project.ProjectDescriptor;
import com.nexus.search.candidate.CandidateType;
import com.nexus.search.LexicalSearchHit;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.search.candidate.SearchExplanations;
import com.nexus.search.SearchIndex;
import com.nexus.search.SearchQueryContext;
import com.nexus.search.candidate.SearchSignals;
import com.nexus.search.SearchStrategy;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

public final class LuceneFileSearchStrategy implements SearchStrategy {

    private static final Pattern TERM_SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}_$#.]+");

    /** Raison d'un résultat obtenu par le repli à un terme, sans citer la requête. */
    static final String SINGLE_TERM_FALLBACK_REASON = "repli lexical : un seul terme de la requête trouvé";

    private final SearchIndex searchIndex;

    public LuceneFileSearchStrategy(SearchIndex searchIndex) {
        this.searchIndex = Objects.requireNonNull(searchIndex, "searchIndex");
    }

    @Override
    public List<SearchCandidate> search(ProjectDescriptor project, String query, int limit) throws IOException {
        return search(project, query, limit, SearchQueryContext.create(), SearchExplanations.none());
    }

    @Override
    public List<SearchCandidate> search(
            ProjectDescriptor project,
            String query,
            int limit,
            SearchQueryContext queryContext,
            SearchExplanations explanations) throws IOException {
        List<LexicalSearchHit> hits = searchIndex.search(project.id(), query, Math.max(limit, limit * 2));
        List<LexicalSearchHit> eligibleHits = hits.stream()
                .filter(hit -> isGenericSearchEligible(hit.category()))
                .limit(limit)
                .toList();
        if (eligibleHits.isEmpty()) {
            return List.of();
        }

        double maxScore = eligibleHits.stream().mapToDouble(LexicalSearchHit::score).max().orElse(1.0d);
        List<SearchCandidate> candidates = new ArrayList<>(eligibleHits.size());
        for (LexicalSearchHit hit : eligibleHits) {
            String candidateId = "file:" + hit.relativePath();
            Map<String, Double> signals = new LinkedHashMap<>();
            signals.put(SearchSignals.LEXICAL, maxScore == 0.0d ? 0.0d : hit.score() / maxScore);
            signals.put(SearchSignals.PATH, pathScore(hit.relativePath(), query));
            if (hit.singleTermFallback()) {
                explanations.candidate(candidateId, SINGLE_TERM_FALLBACK_REASON);
            }
            candidates.add(new SearchCandidate(
                    candidateId,
                    candidateType(hit.category()),
                    new RepositoryPath(hit.relativePath()).resolve(project.rootPath()),
                    null,
                    hit.relativePath(),
                    signals));
        }
        return List.copyOf(candidates);
    }

    private static boolean isGenericSearchEligible(FileCategory category) {
        return category != FileCategory.INSTRUCTION
                && category != FileCategory.AGENT_PROFILE
                && category != FileCategory.SKILL;
    }

    private static CandidateType candidateType(FileCategory category) {
        return switch (category) {
            case TEST -> CandidateType.TEST;
            case DOCUMENTATION -> CandidateType.DOCUMENTATION;
            default -> CandidateType.FILE;
        };
    }

    private static double pathScore(String relativePath, String query) {
        String normalizedPath = relativePath.toLowerCase(Locale.ROOT);
        String[] terms = TERM_SEPARATOR.split(query.toLowerCase(Locale.ROOT));
        int total = 0;
        int matches = 0;
        for (String term : terms) {
            if (term.isBlank()) {
                continue;
            }
            total++;
            if (normalizedPath.contains(term)) {
                matches++;
            }
        }
        return total == 0 ? 0.0d : (double) matches / total;
    }
}
