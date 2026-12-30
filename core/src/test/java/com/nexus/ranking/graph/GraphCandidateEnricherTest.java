package com.nexus.ranking.graph;

import com.nexus.index.FileCategory;
import com.nexus.index.IndexRepository;
import com.nexus.index.IndexedFile;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import com.nexus.search.candidate.CandidateType;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.search.candidate.SearchSignals;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Nature d'un fichier atteint par le graphe : celle que la recherche lexicale donne à sa catégorie. */
class GraphCandidateEnricherTest {

    private static final String SEED = "src/App.java";
    private static final String GUIDE = "docs/guide.md";

    @TempDir
    Path root;

    @Test
    void aDocumentationReachedByTheGraphIsADocumentation() {
        Map<String, SearchCandidate> candidates = enrich(Map.of(GUIDE, FileCategory.DOCUMENTATION), seed());

        assertEquals(CandidateType.DOCUMENTATION, candidates.get("file:" + GUIDE).type());
        assertEquals(Set.of(SearchSignals.GRAPH), candidates.get("file:" + GUIDE).signals().keySet());
    }

    @Test
    void aDocumentationFoundByTextAndGraphKeepsItsTypeAndBothSignals() {
        SearchCandidate lexical = candidate(GUIDE, CandidateType.DOCUMENTATION, 0.5d);

        SearchCandidate merged = enrich(Map.of(GUIDE, FileCategory.DOCUMENTATION), seed(), lexical)
                .get("file:" + GUIDE);

        assertEquals(CandidateType.DOCUMENTATION, merged.type());
        assertEquals(Set.of(SearchSignals.LEXICAL, SearchSignals.GRAPH), merged.signals().keySet());
    }

    @Test
    void aTestAndASourceKeepTheirTypes() {
        Map<String, SearchCandidate> candidates = enrich(Map.of(
                "src/AppTest.java", FileCategory.TEST, "src/Dependency.java", FileCategory.SOURCE), seed());

        assertEquals(CandidateType.TEST, candidates.get("file:src/AppTest.java").type());
        assertEquals(CandidateType.FILE, candidates.get("file:src/Dependency.java").type());
    }

    @Test
    void instructionsAgentProfilesAndSkillsAreNeverReachedByTheGraph() {
        Map<String, SearchCandidate> candidates = enrich(Map.of(
                "AGENTS.md", FileCategory.INSTRUCTION,
                ".claude/agents/reviewer.md", FileCategory.AGENT_PROFILE,
                ".claude/skills/demo/SKILL.md", FileCategory.SKILL), seed());

        assertEquals(Set.of("file:" + SEED), candidates.keySet());
    }

    private Map<String, SearchCandidate> enrich(Map<String, FileCategory> neighbors, SearchCandidate... direct) {
        ProjectDescriptor project = new ProjectDescriptor(UUID.randomUUID(), "graph", root,
                ProjectSourceType.LOCAL, Set.of("java"), Set.of(), null, IndexStatus.READY);
        Map<String, SearchCandidate> byId = new LinkedHashMap<>();
        new GraphCandidateEnricher(repository(neighbors)).enrich(project, List.of(direct))
                .forEach(candidate -> byId.put(candidate.id(), candidate));
        return byId;
    }

    /** Port qui ne connaît que les voisins du candidat direct et leurs fichiers. */
    private static IndexRepository repository(Map<String, FileCategory> neighbors) {
        return (IndexRepository) Proxy.newProxyInstance(IndexRepository.class.getClassLoader(),
                new Class<?>[] {IndexRepository.class}, (proxy, method, arguments) -> switch (method.getName()) {
                    case "findGraphNeighbors" -> ((Collection<?>) arguments[1]).contains(SEED)
                            ? Map.of(SEED, neighbors.keySet()) : Map.of();
                    case "findFiles" -> files((UUID) arguments[0], neighbors);
                    default -> throw new AssertionError("Appel inattendu : " + method.getName());
                });
    }

    private static Map<String, IndexedFile> files(UUID projectId, Map<String, FileCategory> categories) {
        Map<String, IndexedFile> files = new LinkedHashMap<>();
        categories.forEach((path, category) -> files.put(path,
                new IndexedFile(1L, projectId, path, "text", 1L, "hash", Instant.EPOCH, 1, category)));
        return files;
    }

    private SearchCandidate seed() {
        return candidate(SEED, CandidateType.FILE, 1.0d);
    }

    private SearchCandidate candidate(String path, CandidateType type, double lexical) {
        return new SearchCandidate("file:" + path, type, root.resolve(path), null, path,
                Map.of(SearchSignals.LEXICAL, lexical));
    }
}
