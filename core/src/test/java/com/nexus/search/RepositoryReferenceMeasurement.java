package com.nexus.search;

import com.nexus.config.NexusPaths;
import com.nexus.index.IndexRepository;
import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.index.markdown.MarkdownLanguageAnalyzer;
import com.nexus.index.scan.ProjectScanners;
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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/** Mesure de {@link RepositoryReferenceCorpusTest} : indexe un arbre, exécute les requêtes, écrit et compare. */
final class RepositoryReferenceMeasurement {

    private static final int SEARCH_LIMIT = 20;

    private RepositoryReferenceMeasurement() {
    }

    /** Chemins indexés et résultats des requêtes sur un arbre. */
    record Search(Set<String> indexedPaths, List<RepositoryReferenceReport.Result> results) {
    }

    /**
     * Mesure le code courant et écrit ses rapports sous {@code root}. Sans départ, les fichiers et les requêtes
     * sont ceux de {@code root} et la référence est un minimum. Avec un départ, ils viennent de son arbre, ses
     * valeurs sont le minimum, et les écarts à la référence vont au journal.
     */
    static Search run(Path root, Optional<Path> start, String reference, Path home, Consumer<String> log)
            throws Exception {
        Path reports = root.resolve(RepositoryReferenceCorpus.REPORTS);
        Path report = reports.resolve("report.tsv");
        Path baseline = reports.resolve("baseline.tsv");
        Path queries = reports.resolve("queries.tsv");
        Path comparison = reports.resolve("comparison.tsv");
        for (Path stale : List.of(report, baseline, queries, comparison)) {
            Files.deleteIfExists(stale);
        }
        String startValues = start.isPresent() ? RepositoryReferenceCorpus.startValues(start.get()) : null;
        Path measuredRoot = start.orElse(root);
        List<Entry> corpus = start.isPresent()
                ? RepositoryReferenceCorpus.loadStartCorpus(measuredRoot)
                : RepositoryReferenceCorpus.loadRepositoryCorpus(measuredRoot);

        Search search = search(measuredRoot, corpus, home);

        RepositoryReferenceReport measured = RepositoryReferenceReport.of(search.results());
        Files.createDirectories(reports);
        Files.writeString(report, measured.toTsv());
        Files.writeString(baseline, measured.toBaselineTsv());
        Files.writeString(queries, queryDetails(search));

        if (startValues == null) {
            measured.requireAtLeast(reference);
            return search;
        }
        String compared = measured.toComparisonTsv(startValues, reference);
        Files.writeString(comparison, compared);
        log.accept(compared);
        measured.gapsToBaseline(reference).forEach(gap -> log.accept("Écart accepté à la référence : " + gap));
        measured.requireAtLeastStart(startValues);
        return search;
    }

    static Search search(Path root, List<Entry> corpus, Path home) throws Exception {
        NexusPaths paths = new NexusPaths(home);
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectDescriptor registered = new ProjectRegistry(projectRepository).register(root, "nexus");
        LuceneSearchIndex searchIndex = new LuceneSearchIndex(paths);
        ProjectIndexingServices.of(
                projectRepository,
                indexRepository,
                ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer(), new MarkdownLanguageAnalyzer()),
                searchIndex).index(registered.id());
        ProjectDescriptor project = projectRepository.findById(registered.id()).orElseThrow();
        Set<String> indexedPaths = indexRepository.findFiles(project.id()).keySet();
        RepositoryReferenceCorpus.requireIndexed(corpus, indexedPaths);

        SearchService service = new SearchService(
                List.of(
                        new LuceneFileSearchStrategy(searchIndex),
                        new SymbolSearchStrategy(indexRepository)),
                List.of(new GraphCandidateEnricher(indexRepository)),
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
        return new Search(indexedPaths, results);
    }

    /** Détail par requête, pour lire un écart : rang de chaque chemin pertinent parmi les résultats. */
    private static String queryDetails(Search search) {
        StringBuilder output = new StringBuilder("famille\trequete\tchemin\trang\n");
        for (RepositoryReferenceReport.Result result : search.results()) {
            for (String path : result.entry().relevantPaths()) {
                int index = result.rankedPaths().indexOf(path);
                String rank = index >= 0 ? Integer.toString(index + 1)
                        : search.indexedPaths().contains(path) ? "absent" : "non indexé";
                output.append(result.entry().family().id()).append('\t')
                        .append(result.entry().query()).append('\t')
                        .append(path).append('\t')
                        .append(rank).append('\n');
            }
        }
        return output.toString();
    }
}
