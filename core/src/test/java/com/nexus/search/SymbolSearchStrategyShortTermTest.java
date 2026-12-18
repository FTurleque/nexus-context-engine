package com.nexus.search;

import com.nexus.index.CodeSymbol;
import com.nexus.index.FileCategory;
import com.nexus.index.IndexRepository;
import com.nexus.index.IndexedFile;
import com.nexus.index.IndexedSymbol;
import com.nexus.index.SymbolKind;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.search.candidate.SearchSignals;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AUD-PRF-01 : un terme de moins de trois points de code issu du découpage d'une requête n'est pas envoyé
 * à la base de symboles (recherche par sous-chaîne sur tout le projet) ; la requête entière l'est toujours,
 * et les termes courts restent dans le score.
 */
class SymbolSearchStrategyShortTermTest {

    private static final UUID PROJECT_ID = UUID.fromString("00000000-0000-0000-0000-0000000000a4");
    private static final int LIMIT = 10;

    @Test
    void naturalLanguageQuerySendsTheWholeQueryAndOnlyTheTermsOfAtLeastThreeCodePoints() {
        RecordingRepository repository = new RecordingRepository(List.of());

        search(repository, "how is the db id mapped");

        assertEquals(1, repository.batches.size(), "une seule requête en lot, quel que soit le nombre de termes");
        assertEquals(List.of("how is the db id mapped", "how", "the", "mapped"), repository.batches.getFirst());
    }

    @Test
    void queryMadeOfShortTermsSendsOnlyTheWholeQuery() {
        RecordingRepository repository = new RecordingRepository(List.of());

        search(repository, "db id");

        assertEquals(1, repository.batches.size());
        assertEquals(List.of("db id"), repository.batches.getFirst());
    }

    @Test
    void aShortWholeQueryIsStillSent() {
        RecordingRepository repository = new RecordingRepository(List.of());

        search(repository, "id");

        assertEquals(List.of(List.of("id")), repository.batches);
    }

    @Test
    void theBoundIsThreeCodePointsAndNotThreeChars() {
        RecordingRepository repository = new RecordingRepository(List.of());

        // Deux points de code hors BMP : quatre chars, mais moins de trois points de code.
        search(repository, "alpha 𝐀𝐁 abc");

        assertEquals(List.of("alpha 𝐀𝐁 abc", "alpha", "abc"), repository.batches.getFirst());
    }

    @Test
    void shortTermsStillCountInTheScoreOfTheCandidatesReturned() {
        IndexedSymbol identifier = new IndexedSymbol("src/Entity.java", new CodeSymbol(
                SymbolKind.METHOD, "id", "demo.Entity.id", "long id", 3, 3));
        RecordingRepository repository = new RecordingRepository(List.of(identifier));

        List<SearchCandidate> candidates = search(repository, "how is the db id mapped");

        assertEquals(1, candidates.size());
        assertEquals(1.0d, candidates.getFirst().signals().get(SearchSignals.SYMBOL_EXACT),
                "le terme court « id » égale le nom du symbole");
        assertFalse(repository.batches.getFirst().contains("id"), "« id » n'a pas été envoyé");
        assertTrue(candidates.getFirst().signals().get(SearchSignals.SYMBOL_FUZZY) > 0.0d);
    }

    private static List<SearchCandidate> search(RecordingRepository repository, String query) {
        ProjectDescriptor project = new ProjectDescriptor(
                PROJECT_ID, "short-terms", Path.of("short-terms-root"), ProjectSourceType.LOCAL,
                Set.of("java"), Set.of(), Instant.EPOCH, IndexStatus.READY);
        return new SymbolSearchStrategy(repository.proxy()).search(project, query, LIMIT);
    }

    /** Faux {@link IndexRepository} qui enregistre les lots de requêtes de symboles reçus. */
    private static final class RecordingRepository {
        private final List<List<String>> batches = new ArrayList<>();
        private final List<IndexedSymbol> symbols;

        private RecordingRepository(List<IndexedSymbol> symbols) {
            this.symbols = symbols;
        }

        private IndexRepository proxy() {
            return (IndexRepository) Proxy.newProxyInstance(
                    SymbolSearchStrategyShortTermTest.class.getClassLoader(),
                    new Class<?>[] {IndexRepository.class},
                    (proxy, method, arguments) -> handle(method.getName(), arguments));
        }

        private Object handle(String name, Object[] arguments) {
            return switch (name) {
                case "searchSymbols" -> {
                    if (arguments[1] instanceof List<?> queries) {
                        batches.add(queries.stream().map(String.class::cast).toList());
                    } else {
                        batches.add(List.of((String) arguments[1]));
                    }
                    yield symbols;
                }
                case "findFiles" -> {
                    Map<String, IndexedFile> files = new java.util.LinkedHashMap<>();
                    for (IndexedSymbol symbol : symbols) {
                        files.put(symbol.relativePath(), new IndexedFile(
                                1L, PROJECT_ID, symbol.relativePath(), "java", 64L, "hash",
                                Instant.EPOCH, 16, FileCategory.SOURCE));
                    }
                    yield files;
                }
                default -> throw new UnsupportedOperationException("Appel inattendu : " + name);
            };
        }
    }
}
