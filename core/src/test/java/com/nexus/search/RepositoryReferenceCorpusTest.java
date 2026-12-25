package com.nexus.search;

import com.nexus.config.NexusPaths;
import com.nexus.index.IndexRepository;
import com.nexus.index.SourceLanguage;
import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.index.markdown.MarkdownLanguageAnalyzer;
import com.nexus.index.scan.ProjectScanner;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRegistry;
import com.nexus.project.ProjectRepository;
import com.nexus.ranking.DeterministicContextRanker;
import com.nexus.ranking.graph.GraphCandidateEnricher;
import com.nexus.search.RepositoryReferenceCorpus.Entry;
import com.nexus.search.lucene.LuceneFileSearchStrategy;
import com.nexus.search.lucene.LuceneSearchIndex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Mesure la recherche mono-projet sur le dépôt NEXUS lui-même, famille par famille, et la compare à la
 * référence versionnée. Elle ne s'exécute qu'avec {@code -Dnexus.search.quality=true} : chaque commit
 * déplace le classement du dépôt vivant. {@link RepositoryReferenceCorpusLoaderTest} garde le corpus
 * dans le build par défaut.
 */
@EnabledIfSystemProperty(named = "nexus.search.quality", matches = "true")
class RepositoryReferenceCorpusTest {

    private static final String BASELINE_RESOURCE = "/corpus/repository-reference-baseline.tsv";
    private static final int SEARCH_LIMIT = 20;

    @TempDir
    Path temporaryDirectory;

    @Test
    void searchQualityStaysAtOrAboveTheVersionedBaseline() throws Exception {
        Path root = RepositoryReferenceCorpus.repositoryRoot();
        Path reports = root.resolve("core/target/search-quality");
        Path report = reports.resolve("report.tsv");
        Path baseline = reports.resolve("baseline.tsv");
        Path queries = reports.resolve("queries.tsv");
        for (Path stale : List.of(report, baseline, queries)) {
            Files.deleteIfExists(stale);
        }
        List<Entry> corpus = RepositoryReferenceCorpus.loadRepositoryCorpus(root);

        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectDescriptor registered = new ProjectRegistry(projectRepository).register(root, "nexus");
        LuceneSearchIndex searchIndex = new LuceneSearchIndex(paths);
        ProjectIndexingServices.of(
                projectRepository,
                indexRepository,
                new ProjectScanner(),
                List.of(new JavaParserLanguageAnalyzer(), new MarkdownLanguageAnalyzer()),
                searchIndex).index(registered.id());
        ProjectDescriptor project = projectRepository.findById(registered.id()).orElseThrow();
        Set<String> indexedPaths = indexRepository.findFiles(project.id()).keySet();
        requireIndexed(corpus, indexedPaths);

        SearchService service = new SearchService(
                List.of(
                        new LuceneFileSearchStrategy(searchIndex),
                        new SymbolSearchStrategy(indexRepository)),
                new GraphCandidateEnricher(indexRepository),
                new DeterministicContextRanker());
        List<RepositoryReferenceReport.Result> results = new ArrayList<>();
        for (Entry entry : corpus) {
            List<String> rankedPaths = service.search(project, entry.query(), SEARCH_LIMIT, false).stream()
                    .map(result -> project.rootPath().relativize(result.candidate().path())
                            .toString().replace('\\', '/'))
                    .distinct()
                    .toList();
            results.add(new RepositoryReferenceReport.Result(entry, rankedPaths));
        }

        RepositoryReferenceReport measured = RepositoryReferenceReport.of(results);
        Files.createDirectories(reports);
        Files.writeString(report, measured.toTsv());
        Files.writeString(baseline, measured.toBaselineTsv());
        Files.writeString(queries, queryDetails(results, indexedPaths));

        measured.requireAtLeast(RepositoryReferenceCorpus.readResource(BASELINE_RESOURCE));
    }

    /**
     * Un chemin d'un type que le scanner prend en charge doit être indexé. Un fichier d'un autre type
     * reste dans la mesure : absent des résultats, il compte zéro, et {@code queries.tsv} le signale.
     */
    private static void requireIndexed(List<Entry> corpus, Set<String> indexedPaths) {
        for (Entry entry : corpus) {
            for (String path : entry.relevantPaths()) {
                if (SourceLanguage.detect(Path.of(path)).isPresent() && !indexedPaths.contains(path)) {
                    throw new IllegalStateException(
                            "Chemin pertinent non indexé pour la requête « " + entry.query() + " » : " + path);
                }
            }
        }
    }

    /** Détail par requête, pour lire un écart : rang de chaque chemin pertinent parmi les résultats. */
    private static String queryDetails(List<RepositoryReferenceReport.Result> results, Set<String> indexedPaths) {
        StringBuilder output = new StringBuilder("famille\trequete\tchemin\trang\n");
        for (RepositoryReferenceReport.Result result : results) {
            for (String path : result.entry().relevantPaths()) {
                int index = result.rankedPaths().indexOf(path);
                String rank = index >= 0 ? Integer.toString(index + 1)
                        : indexedPaths.contains(path) ? "absent" : "non indexé";
                output.append(result.entry().family().id()).append('\t')
                        .append(result.entry().query()).append('\t')
                        .append(path).append('\t')
                        .append(rank).append('\n');
            }
        }
        return output.toString();
    }
}
