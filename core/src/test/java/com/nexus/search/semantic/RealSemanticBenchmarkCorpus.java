package com.nexus.search.semantic;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Corpus et requêtes du benchmark sémantique réel (BE-0090).
 *
 * <p>Le corpus {@code full} est le snapshot NEXUS sans les documents datés ou archivés
 * (changements OpenSpec, audits, relevés d'historique, ADR remplacés), ni les
 * spécifications OpenSpec de référence (BE-0102), ni les sources de test, ni les sources
 * de contrôle (BE-0099), que les requêtes ne visent pas. Il contient le code de production, la
 * documentation courante et les ADR en vigueur.
 * Le corpus {@code pr} est un sous-ensemble déclaré plus petit : il contient tous les
 * chemins jugés pertinents par les requêtes, avec la documentation développeur, les
 * ADR backend et data et les classes de premier niveau des paquets de contexte et de
 * recherche comme distracteurs, pour qu'une pull request reçoive un verdict sous
 * 45 minutes. Les deux corpus sont copiés dans un répertoire dédié avant indexation et ne gardent que
 * les extensions de {@link #CORPUS_EXTENSIONS} (BE-0097).</p>
 *
 * <p>Le travail du corpus {@code full} est celui des embeddings Ollama séquentiels : il
 * croît avec le volume de texte indexé (au plus {@code SemanticIndexingService.DEFAULT_MAX_EMBEDDING_CHARS}
 * caractères par fichier). {@link #FULL_EMBEDDING_CHARS_BUDGET} le borne à chaque build.</p>
 */
final class RealSemanticBenchmarkCorpus {

    static final String CORPUS_PROPERTY = "nexus.semantic.realBenchmark.corpus";

    /**
     * Segments embarqués par fichier : un seul en CI (BE-0097), davantage pour une mesure sur le poste. Sans
     * cette propriété, le volume de la qualification ne dépend pas du découpage.
     */
    static final String SEGMENTS_PROPERTY = "nexus.semantic.realBenchmark.segments";

    /**
     * Jeu de requêtes : {@code default}, celui de la qualification et de ses seuils, ou {@code late}, une mesure
     * sur le poste des sujets que la première fenêtre de texte ne contient pas.
     */
    static final String QUERIES_PROPERTY = "nexus.semantic.realBenchmark.queries";

    /** Tranches du corpus {@code pr} : répertoire relatif à la racine, motif glob relatif à ce répertoire. */
    static final List<Slice> PR_SLICES = List.of(
            new Slice("docs/developer", "**"),
            new Slice("docs/architecture/adr", "BE-*.md"),
            new Slice("docs/architecture/adr", "DATA-*.md"),
            new Slice("core/src/main/java/com/nexus/context", "*.java"),
            new Slice("core/src/main/java/com/nexus/context/source/git", "**"),
            new Slice("core/src/main/java/com/nexus/search", "*.java"),
            new Slice("adapters/mcp-java/src/main", "**"));

    /**
     * Préfixes du corpus {@code full} laissés hors de l'indexation : documents datés, archivés ou
     * produits par le processus de livraison, qu'aucune requête du benchmark ne vise et dont le
     * volume croît à chaque sprint sans rien ajouter à la mesure. {@code rapport-supervisor/} est un
     * dossier local ignoré par Git : l'exclure donne le même corpus sur un poste et sur un checkout propre.
     * {@code scripts/tests/} et {@code scripts/release/fixtures/} sont des sources de test hors {@code src/test/}.
     * {@code .claude/agent-memory/} est produit par la clôture des sprints, et la matrice
     * {@code openspec-traceability.md} par l'archivage des changements ; {@code scripts/archive/} est archivé, et
     * le runbook de baseline date de l'itération 16.
     * {@code openspec/specs/} grossit à chaque changement archivé et aucune requête ne le vise (BE-0102).
     */
    static final List<String> FULL_EXCLUDED_PREFIXES = List.of(
            ".claude/agent-memory/",
            "docs/developer/large-scale-baseline-runbook.md",
            "docs/developer/openspec-traceability.md",
            "openspec/changes/",
            "openspec/specs/",
            "docs/project/audits/",
            "docs/project/history/",
            "docs/project/rapport-supervisor/",
            "docs/project/sprints/",
            "scripts/archive/",
            "scripts/release/fixtures/",
            "scripts/tests/");

    /**
     * Suffixes des sources de contrôle laissées hors du corpus {@code full} : règles exécutables des ADR et
     * contrats de CI. Comme un test, elles cherchent une violation et échouent (BE-0099). {@code rules.d.ts}
     * est le fichier de types qu'{@code archgate check} écrit à côté d'elles, ignoré par Git (BE-0102).
     * La liste est fermée.
     */
    static final List<String> FULL_EXCLUDED_SUFFIXES = List.of(".rules.ts", "_contracts.py", "/rules.d.ts");

    /**
     * Extensions des sept langages du corpus (Java, Markdown, Kotlin, TypeScript, JavaScript, Python, SQL).
     * La liste est fermée et indépendante du registre du scanner : un langage que NEXUS apprend à indexer
     * n'allonge pas la qualification réelle (BE-0097).
     */
    private static final Set<String> CORPUS_EXTENSIONS = Set.of(
            "java", "md", "kt", "kts", "ts", "tsx", "js", "jsx", "mjs", "cjs", "py", "sql");

    /** Segment de chemin des sources de test, laissées hors du corpus {@code full}. */
    static final String FULL_EXCLUDED_TEST_SEGMENT = "/src/test/";

    /**
     * Plafond du texte embarqué du corpus {@code full}, en caractères (somme, par fichier supporté, de
     * {@code min(taille, DEFAULT_MAX_EMBEDDING_CHARS)}). Les runs réels donnent environ 4,13 caractères
     * par token ; 2 900 000 caractères font environ 702 000 tokens, soit environ 149 minutes d'embeddings
     * au débit le plus lent observé (78,6 tokens/s, EPYC 9V74, run 50017325261), donc environ 157 minutes
     * de job avec environ 8 minutes de préparation : 23 minutes, soit 13 % de la borne de 180 minutes, de
     * marge. {@link #fullEmbeddingBudgetReport} donne à chaque build la croissance qu'il reste sous ce
     * plafond. Voir {@code docs/developer/semantic-search.md}.
     */
    static final long FULL_EMBEDDING_CHARS_BUDGET = 2_900_000L;

    /** Répertoires jamais copiés ni comptés : le scanner NEXUS les ignore de toute façon. */
    private static final Set<String> SKIPPED_DIRECTORIES = Set.of(
            ".git", ".gradle", ".idea", ".nexus", "build", "coverage", "dist", "node_modules", "out", "target");

    private static final Set<String> IGNORE_FILE_NAMES = Set.of(".gitignore", ".nexusignore");

    private RealSemanticBenchmarkCorpus() {
    }

    enum Kind {
        FULL,
        PR;

        static Kind fromSystemProperties() {
            String configured = System.getProperty(CORPUS_PROPERTY, "full").trim().toLowerCase(Locale.ROOT);
            return switch (configured) {
                case "full" -> FULL;
                case "pr" -> PR;
                default -> throw new IllegalArgumentException(
                        CORPUS_PROPERTY + " doit valoir full ou pr : " + configured);
            };
        }

        String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    enum QuerySet {
        DEFAULT,
        LATE;

        static QuerySet fromSystemProperties() {
            String configured = System.getProperty(QUERIES_PROPERTY, "default").trim().toLowerCase(Locale.ROOT);
            return switch (configured) {
                case "default" -> DEFAULT;
                case "late" -> LATE;
                default -> throw new IllegalArgumentException(
                        QUERIES_PROPERTY + " doit valoir default ou late : " + configured);
            };
        }

        String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        List<QueryCase> cases() {
            return this == DEFAULT ? queries() : lateQueries().stream().map(LateQuery::queryCase).toList();
        }
    }

    /** Configuration sémantique de la qualification : poids RRF demandé, segments de {@link #SEGMENTS_PROPERTY}. */
    static SemanticSearchConfiguration semanticConfiguration(EmbeddingProvider provider, double semanticWeight) {
        return SemanticSearchConfiguration.enabled(provider, semanticWeight, segmentsPerFile());
    }

    static int segmentsPerFile() {
        return SemanticSearchConfiguration.boundedPositiveInt(
                SEGMENTS_PROPERTY,
                System.getProperty(SEGMENTS_PROPERTY, "1"),
                SemanticSearchConfiguration.MAX_SEGMENTS_PER_FILE_LIMIT);
    }

    record Slice(String directory, String glob) {
    }

    record QueryCase(String query, Set<String> relevantPaths) {
        QueryCase {
            relevantPaths = Set.copyOf(relevantPaths);
        }
    }

    /** Requête dont la réponse commence, dans {@code file}, au passage témoin {@code passage}. */
    record LateQuery(String query, String file, String passage) {
        QueryCase queryCase() {
            return new QueryCase(query, Set.of(file));
        }
    }

    /** Sujets traités après la première fenêtre de texte de leur fichier, tous du corpus {@code pr}. */
    static List<LateQuery> lateQueries() {
        return List.of(
                new LateQuery(
                        "find the full stack trace behind an opaque identifier returned to a caller after a crash",
                        "docs/developer/reproduce-and-debug.md",
                        "### Retrouver une erreur dans le journal"),
                new LateQuery(
                        "how long a build keeps retrying when the public artifact repository throttles its downloads",
                        "docs/developer/ci-and-supply-chain.md",
                        "### Reprises sur un refus HTTP 429"),
                new LateQuery(
                        "why unchanged files are still digested twice instead of trusting their size and timestamp",
                        "docs/developer/indexing-pipeline.md",
                        "### Double hachage"),
                new LateQuery(
                        "steps to refresh the expected relevance figures after a change that moves the results",
                        "docs/developer/search-ranking.md",
                        "### Mettre à jour la référence"),
                new LateQuery(
                        "upgrade that lets the publishing transaction page through pending files without a temporary sort",
                        "docs/developer/release-and-recovery.md",
                        "## Mise à niveau V016"),
                new LateQuery(
                        "guarantee every codebase a minimum portion of the answer before the remaining allowance is shared",
                        "core/src/main/java/com/nexus/context/FederatedContextService.java",
                        "private static List<FederatedContextItem> selectFairFloor("));
    }

    /**
     * Requêtes tardives dont le passage témoin n'est pas après la première fenêtre de son fichier, avec sa
     * position. Un saut de ligne CRLF compte pour un caractère, comme dans un checkout Linux.
     */
    static List<String> misplacedPassages(Path root, List<LateQuery> queries) throws IOException {
        List<String> misplaced = new ArrayList<>();
        for (LateQuery query : queries) {
            String content = Files.readString(root.resolve(query.file())).replace("\r\n", "\n");
            int position = content.indexOf(query.passage()) + 1;
            if (position == 0) {
                misplaced.add(query.file() + " : passage absent « " + query.passage() + " »");
            } else if (position <= SemanticIndexingService.DEFAULT_MAX_EMBEDDING_CHARS) {
                misplaced.add(query.file() + " : passage « " + query.passage() + " » au caractère " + position
                        + ", attendu après le " + SemanticIndexingService.DEFAULT_MAX_EMBEDDING_CHARS + "e");
            }
        }
        return misplaced;
    }

    static List<QueryCase> queries() {
        // Chaque requête décrit un besoin d'information. Les jugements de pertinence
        // acceptent la documentation d'architecture et l'implémentation canonique qui
        // satisfont indépendamment ce besoin ; le moteur NEXUS recherche les deux.
        return List.of(
                new QueryCase(
                        "generated lookup state should be disposable and recoverable from the authoritative metadata store",
                        Set.of(
                                "docs/architecture/adr/DATA-0073-tenir-sqlite-pour-source-de-verite-et-lucene-pour-index-derive.md",
                                "docs/developer/index-provenance.md")),
                new QueryCase(
                        "screen lightweight capability summaries before loading the full operating procedure",
                        Set.of(
                                "docs/developer/agent-skills.md",
                                "docs/architecture/adr/BE-0079-charger-les-agent-skills-par-divulgation-progressive.md")),
                new QueryCase(
                        "version-control activity should influence relevance while remaining completely offline and read-only",
                        Set.of(
                                "docs/developer/git-context.md",
                                "core/src/main/java/com/nexus/context/source/git/LocalGitContextSourceProvider.java")),
                new QueryCase(
                        "let agent clients invoke project search through a standard stdio tool bridge without coupling the engine core",
                        Set.of(
                                "docs/developer/mcp.md",
                                "adapters/mcp-java/src/main/java/com/nexus/mcp/NexusMcpTools.java")),
                new QueryCase(
                        "combine results from several codebases while keeping every hit tied to its repository of origin",
                        Set.of(
                                "docs/developer/large-scale-search.md",
                                "docs/architecture/adr/BE-0081-federer-la-recherche-locale-par-projet-sous-echeance-globale.md",
                                "core/src/main/java/com/nexus/search/FederatedSearchService.java")),
                new QueryCase(
                        "retain only the most useful fragments that fit inside a bounded language-model input allowance",
                        Set.of(
                                "docs/architecture/adr/BE-0072-construire-le-contextbundle-sous-budget-de-tokens.md",
                                "docs/developer/context-building.md",
                                "core/src/main/java/com/nexus/context/BudgetedContextSelector.java")));
    }

    /** Chemins relatifs, au format {@code a/b/c}, des fichiers du corpus {@code pr} sous {@code root}. */
    static Set<String> prCorpusFiles(Path root) throws IOException {
        Set<String> files = new LinkedHashSet<>();
        for (Slice slice : PR_SLICES) {
            Path directory = root.resolve(slice.directory());
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Tranche du corpus pr absente : " + slice.directory());
            }
            PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:" + slice.glob());
            List<String> sliceFiles = new ArrayList<>();
            try (Stream<Path> paths = Files.walk(directory)) {
                paths.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                        .filter(path -> matcher.matches(directory.relativize(path)))
                        .map(path -> normalize(root.relativize(path)))
                        .filter(RealSemanticBenchmarkCorpus::hasCorpusLanguage)
                        .sorted()
                        .forEach(sliceFiles::add);
            }
            if (sliceFiles.isEmpty()) {
                throw new IOException("Tranche du corpus pr vide : " + slice.directory() + "/" + slice.glob());
            }
            files.addAll(sliceFiles);
        }
        return Collections.unmodifiableSet(files);
    }

    /**
     * Chemins relatifs des fichiers du corpus {@code full} sous {@code root} : les sources des sept
     * langages du corpus hors {@link #FULL_EXCLUDED_PREFIXES}, {@link #FULL_EXCLUDED_SUFFIXES} et sources de test, plus les fichiers d'ignore, pour que
     * le scanner applique à la copie les mêmes exclusions qu'au dépôt.
     */
    static Set<String> fullCorpusFiles(Path root) throws IOException {
        List<String> files = new ArrayList<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                String relative = normalize(root.relativize(directory));
                boolean skipped = !relative.isEmpty()
                        && (SKIPPED_DIRECTORIES.contains(directory.getFileName().toString())
                                || isClaudeWorktrees(relative));
                return skipped ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                String relative = normalize(root.relativize(file));
                if (attributes.isRegularFile() && !attributes.isSymbolicLink() && isFullCorpusFile(relative)) {
                    files.add(relative);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        if (files.isEmpty()) {
            throw new IOException("Corpus full vide sous " + root);
        }
        Collections.sort(files);
        return Collections.unmodifiableSet(new LinkedHashSet<>(files));
    }

    /**
     * Texte potentiellement embarqué des fichiers {@code files} : somme, pour chaque source supportée, de
     * {@code min(taille, DEFAULT_MAX_EMBEDDING_CHARS)}. Les tailles sont en octets, donc un majorant du
     * nombre de caractères. Un saut de ligne CRLF compte pour un octet : la qualification lit un checkout
     * Linux, et le même commit doit donner le même volume sur un poste Windows.
     */
    static long embeddingChars(Path root, Set<String> files) throws IOException {
        long total = 0L;
        for (String relative : files) {
            if (hasCorpusLanguage(relative)) {
                total += Math.min(
                        sizeWithUnixLineEndings(root.resolve(relative)),
                        SemanticIndexingService.DEFAULT_MAX_EMBEDDING_CHARS);
            }
        }
        return total;
    }

    private static long sizeWithUnixLineEndings(Path file) throws IOException {
        byte[] content = Files.readAllBytes(file);
        long size = content.length;
        for (int index = 1; index < content.length; index++) {
            if (content[index] == '\n' && content[index - 1] == '\r') {
                size--;
            }
        }
        return size;
    }

    /** Répertoire {@code .claude/worktrees} à toute profondeur, comme le scanner (BUILT_IN_DIRECTORY_SEQUENCES). */
    static boolean isClaudeWorktrees(String relativeDirectory) {
        return relativeDirectory.equals(".claude/worktrees") || relativeDirectory.endsWith("/.claude/worktrees");
    }

    /** Vrai si {@code chars} caractères embarqués tiennent dans {@link #FULL_EMBEDDING_CHARS_BUDGET}. */
    static boolean withinFullEmbeddingBudget(long chars) {
        return chars <= FULL_EMBEDDING_CHARS_BUDGET;
    }

    /** Volume, plafond et marge (ou dépassement) du corpus {@code full}, affichés à chaque build. */
    static String fullEmbeddingBudgetReport(long chars) {
        long margin = FULL_EMBEDDING_CHARS_BUDGET - chars;
        long gap = Math.abs(margin);
        return String.format(Locale.FRANCE, "Corpus full : %d caractères, plafond %d, %s %d %s (%.2f %%)",
                chars, FULL_EMBEDDING_CHARS_BUDGET, margin < 0 ? "dépassement" : "marge", gap,
                gap > 1 ? "caractères" : "caractère", 100.0 * gap / FULL_EMBEDDING_CHARS_BUDGET);
    }

    /** Message d'échec du plafond du corpus {@code full}. */
    static String fullEmbeddingBudgetMessage(long chars) {
        return fullEmbeddingBudgetReport(chars)
                + ". Borner le corpus (FULL_EXCLUDED_PREFIXES) avant d'augmenter la borne du workflow."
                + " Voir docs/developer/semantic-search.md, budget de temps de la qualification réelle.";
    }

    private static boolean isFullCorpusFile(String relative) {
        String fileName = relative.substring(relative.lastIndexOf('/') + 1);
        if (IGNORE_FILE_NAMES.contains(fileName)) {
            return true;
        }
        if (!hasCorpusLanguage(relative)) {
            return false;
        }
        if (FULL_EXCLUDED_PREFIXES.stream().anyMatch(relative::startsWith)
                || FULL_EXCLUDED_SUFFIXES.stream().anyMatch(relative::endsWith)) {
            return false;
        }
        return !("/" + relative).contains(FULL_EXCLUDED_TEST_SEGMENT);
    }

    /** Vrai si l'extension de {@code relative} est celle d'un langage du corpus. */
    static boolean hasCorpusLanguage(String relative) {
        String extension = relative.substring(relative.lastIndexOf('.') + 1);
        return CORPUS_EXTENSIONS.contains(extension.toLowerCase(Locale.ROOT));
    }

    /** Chemins pertinents des requêtes absents du corpus. */
    static List<String> missingRelevantPaths(Set<String> corpusFiles) {
        return missingRelevantPaths(corpusFiles, queries());
    }

    static List<String> missingRelevantPaths(Set<String> corpusFiles, List<QueryCase> queries) {
        return queries.stream()
                .flatMap(queryCase -> queryCase.relevantPaths().stream())
                .filter(path -> !corpusFiles.contains(path))
                .distinct()
                .sorted()
                .toList();
    }

    /** Copie le corpus {@code kind} de {@code root} dans {@code target} et retourne {@code target}. */
    static Path materialize(Kind kind, Path root, Path target) throws IOException {
        return materialize(kind, queries(), root, target);
    }

    static Path materialize(Kind kind, List<QueryCase> queries, Path root, Path target) throws IOException {
        Set<String> files = kind == Kind.PR ? prCorpusFiles(root) : fullCorpusFiles(root);
        List<String> missing = missingRelevantPaths(files, queries);
        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                    "Le corpus " + kind.id() + " doit contenir chaque chemin pertinent : " + missing);
        }
        for (String relative : files) {
            Path destination = target.resolve(relative);
            Files.createDirectories(destination.getParent());
            Files.copy(root.resolve(relative), destination, StandardCopyOption.COPY_ATTRIBUTES);
        }
        return target;
    }

    static String normalize(Path path) {
        return path.toString().replace('\\', '/');
    }
}
