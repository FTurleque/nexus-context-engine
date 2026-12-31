package com.nexus.search.semantic;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RealSemanticBenchmarkCorpusTest {

    @TempDir
    Path temporaryDirectory;

    @AfterEach
    void clearCorpusProperty() {
        System.clearProperty(RealSemanticBenchmarkCorpus.CORPUS_PROPERTY);
        System.clearProperty(RealSemanticBenchmarkCorpus.SEGMENTS_PROPERTY);
        System.clearProperty(RealSemanticBenchmarkCorpus.QUERIES_PROPERTY);
    }

    @Test
    void theQualificationEmbedsOneSegmentPerFileUnlessTheLocalMeasureAsksForMore() {
        assertEquals(1, RealSemanticBenchmarkCorpus.segmentsPerFile());

        System.setProperty(RealSemanticBenchmarkCorpus.SEGMENTS_PROPERTY, "256");
        assertEquals(256, RealSemanticBenchmarkCorpus.segmentsPerFile());

        System.setProperty(RealSemanticBenchmarkCorpus.SEGMENTS_PROPERTY, "257");
        assertThrows(IllegalArgumentException.class, RealSemanticBenchmarkCorpus::segmentsPerFile);
    }

    @Test
    void corpusDefaultsToFullAndAcceptsOnlyFullOrPr() {
        System.clearProperty(RealSemanticBenchmarkCorpus.CORPUS_PROPERTY);
        assertEquals(RealSemanticBenchmarkCorpus.Kind.FULL, RealSemanticBenchmarkCorpus.Kind.fromSystemProperties());

        System.setProperty(RealSemanticBenchmarkCorpus.CORPUS_PROPERTY, "pr");
        assertEquals(RealSemanticBenchmarkCorpus.Kind.PR, RealSemanticBenchmarkCorpus.Kind.fromSystemProperties());

        System.setProperty(RealSemanticBenchmarkCorpus.CORPUS_PROPERTY, "partial");
        IllegalArgumentException rejected = assertThrows(
                IllegalArgumentException.class,
                RealSemanticBenchmarkCorpus.Kind::fromSystemProperties);
        assertTrue(rejected.getMessage().contains("partial"));
    }

    @Test
    void querySetDefaultsToTheQualificationQueriesAndAcceptsOnlyDefaultOrLate() {
        RealSemanticBenchmarkCorpus.QuerySet byDefault = RealSemanticBenchmarkCorpus.QuerySet.fromSystemProperties();
        assertEquals("default", byDefault.id());
        assertEquals(RealSemanticBenchmarkCorpus.queries(), byDefault.cases());
        assertEquals(6, byDefault.cases().size());

        System.setProperty(RealSemanticBenchmarkCorpus.QUERIES_PROPERTY, "late");
        RealSemanticBenchmarkCorpus.QuerySet late = RealSemanticBenchmarkCorpus.QuerySet.fromSystemProperties();
        assertEquals("late", late.id());
        assertEquals(RealSemanticBenchmarkCorpus.lateQueries().size(), late.cases().size());
        assertTrue(late.cases().stream().noneMatch(byDefault.cases()::contains));

        System.setProperty(RealSemanticBenchmarkCorpus.QUERIES_PROPERTY, "tardif");
        IllegalArgumentException rejected = assertThrows(
                IllegalArgumentException.class,
                RealSemanticBenchmarkCorpus.QuerySet::fromSystemProperties);
        assertTrue(rejected.getMessage().contains("default ou late : tardif"), rejected.getMessage());
    }

    // Lit le dépôt NEXUS lui-même : une page raccourcie ferait entrer un passage tardif dans la première fenêtre.
    @Test
    void repositoryLateQueriesTargetPassagesBeyondTheFirstWindowOfAPrCorpusFile() throws IOException {
        Path repositoryRoot = repositoryRoot();

        assertEquals(List.of(), RealSemanticBenchmarkCorpus.missingRelevantPaths(
                RealSemanticBenchmarkCorpus.prCorpusFiles(repositoryRoot),
                RealSemanticBenchmarkCorpus.QuerySet.LATE.cases()));
        assertEquals(List.of(), RealSemanticBenchmarkCorpus.misplacedPassages(
                repositoryRoot, RealSemanticBenchmarkCorpus.lateQueries()));
    }

    @Test
    void latePassageIsRefusedAtTheEndOfTheWindowAndAcceptedOneCharacterLater() throws IOException {
        Path root = Files.createDirectories(temporaryDirectory.resolve("tardif"));
        List<RealSemanticBenchmarkCorpus.LateQuery> queries =
                List.of(new RealSemanticBenchmarkCorpus.LateQuery("sujet", "page.md", "TEMOIN"));

        Files.writeString(root.resolve("page.md"), "é\r\n".repeat(5_999) + "xTEMOIN");
        List<String> misplaced = RealSemanticBenchmarkCorpus.misplacedPassages(root, queries);
        assertEquals(1, misplaced.size());
        assertTrue(misplaced.getFirst().startsWith("page.md : "), misplaced.getFirst());
        assertTrue(misplaced.getFirst().contains("au caractère 12000,"), misplaced.getFirst());

        Files.writeString(root.resolve("page.md"), "é\r\n".repeat(6_000) + "TEMOIN");
        assertEquals(List.of(), RealSemanticBenchmarkCorpus.misplacedPassages(root, queries));

        Files.writeString(root.resolve("page.md"), "é".repeat(20_000));
        assertTrue(RealSemanticBenchmarkCorpus.misplacedPassages(root, queries).getFirst().contains("passage absent"));
    }

    @Test
    void prCorpusKeepsDeclaredSlicesOnly() throws IOException {
        Path root = fixtureWithEveryRelevantPath();
        write(root, "docs/architecture/adr/BE-0099-distracteur.md");
        write(root, "docs/architecture/adr/BE-0099-distracteur.rules.ts");
        write(root, "docs/project/history/adr/BE-0001-ancien.md");
        write(root, "docs/architecture/adr/GEN-0099-hors-corpus.md");
        write(root, "docs/project/history/hors-corpus.md");
        write(root, "core/src/test/java/com/nexus/search/HorsCorpusTest.java");
        write(root, "core/src/main/java/com/nexus/context/source/skills/HorsCorpus.java");
        write(root, "core/src/main/java/com/nexus/search/lucene/HorsCorpus.java");
        write(root, "adapters/mcp-java/src/main/resources/application.yml");
        write(root, "docs/developer/schema.xyz");

        Set<String> files = RealSemanticBenchmarkCorpus.prCorpusFiles(root);

        assertTrue(files.contains("docs/architecture/adr/BE-0099-distracteur.md"));
        assertFalse(files.contains("docs/architecture/adr/BE-0099-distracteur.rules.ts"));
        assertFalse(files.contains("docs/project/history/adr/BE-0001-ancien.md"));
        assertFalse(files.contains("docs/architecture/adr/GEN-0099-hors-corpus.md"));
        assertFalse(files.contains("docs/project/history/hors-corpus.md"));
        assertFalse(files.contains("core/src/test/java/com/nexus/search/HorsCorpusTest.java"));
        assertFalse(files.contains("core/src/main/java/com/nexus/context/source/skills/HorsCorpus.java"));
        assertFalse(files.contains("core/src/main/java/com/nexus/search/lucene/HorsCorpus.java"));
        assertFalse(files.contains("adapters/mcp-java/src/main/resources/application.yml"));
        assertFalse(files.contains("docs/developer/schema.xyz"));
        assertTrue(files.contains("core/src/main/java/com/nexus/search/SearchService.java"));
        assertEquals(List.of(), RealSemanticBenchmarkCorpus.missingRelevantPaths(files));
    }

    @Test
    void materializedPrCorpusCopiesSelectedFiles() throws IOException {
        Path root = fixtureWithEveryRelevantPath();
        write(root, "docs/project/history/hors-corpus.md");

        Path corpus = RealSemanticBenchmarkCorpus.materialize(
                RealSemanticBenchmarkCorpus.Kind.PR, root, temporaryDirectory.resolve("corpus"));

        assertTrue(Files.isRegularFile(corpus.resolve("docs/developer/mcp.md")));
        assertEquals("contenu docs/developer/mcp.md", Files.readString(corpus.resolve("docs/developer/mcp.md")));
        assertFalse(Files.exists(corpus.resolve("docs/project")));
    }

    @Test
    void materializationFailsWhenARelevantPathLeavesThePrCorpus() throws IOException {
        Path root = fixtureWithEveryRelevantPath();
        Files.delete(root.resolve("docs/developer/mcp.md"));
        Path target = temporaryDirectory.resolve("corpus");

        IllegalStateException rejected = assertThrows(
                IllegalStateException.class,
                () -> RealSemanticBenchmarkCorpus.materialize(RealSemanticBenchmarkCorpus.Kind.PR, root, target));
        assertTrue(rejected.getMessage().contains("docs/developer/mcp.md"));
    }

    @Test
    void emptySliceIsRejected() throws IOException {
        Path root = fixtureWithEveryRelevantPath();
        List<Path> sliceFiles;
        try (var paths = Files.walk(root.resolve("adapters/mcp-java/src/main"))) {
            sliceFiles = paths.filter(Files::isRegularFile).toList();
        }
        for (Path file : sliceFiles) {
            Files.delete(file);
        }

        IOException rejected = assertThrows(IOException.class, () -> RealSemanticBenchmarkCorpus.prCorpusFiles(root));
        assertTrue(rejected.getMessage().contains("adapters/mcp-java/src/main"));
    }

    // Lit le dépôt NEXUS lui-même : garde contre la dérive entre les jugements de
    // pertinence des requêtes et les tranches du corpus pr, que seul le benchmark réel exerce sinon.
    @Test
    void repositoryPrCorpusContainsEveryRelevantPath() throws IOException {
        Path repositoryRoot = repositoryRoot();

        Set<String> files = RealSemanticBenchmarkCorpus.prCorpusFiles(repositoryRoot);

        assertEquals(List.of(), RealSemanticBenchmarkCorpus.missingRelevantPaths(files));
    }

    @Test
    void fullCorpusDropsDatedDocumentsTestsBuildOutputsAndUnsupportedFilesOnly() throws IOException {
        Path root = fixtureWithEveryRelevantPath();
        write(root, "docs/architecture/adr/GEN-0099-en-vigueur.md");
        write(root, "docs/project/history/adr/GEN-0001-remplace.md");
        write(root, "docs/project/governance/STATUS.md");
        write(root, "docs/project/audits/2026-11-16/findings.md");
        write(root, "docs/project/history/releve.md");
        write(root, "docs/project/rapport-supervisor/rapport-20261223.md");
        write(root, "docs/project/sprints/SPR-01/SUIVI.md");
        write(root, "docs/developer/large-scale-baseline-runbook.md");
        write(root, ".claude/agent-memory/agent/MEMORY.md");
        write(root, "docs/developer/openspec-traceability.md");
        write(root, "scripts/archive/README.md");
        write(root, "scripts/tests/test_contracts.py");
        write(root, "scripts/release/fixtures/cas/coverage.md");
        write(root, "scripts/release/contracts.py");
        write(root, "openspec/changes/archive/2026-11-16-sprint/design.md");
        write(root, "openspec/changes/en-cours/proposal.md");
        write(root, "openspec/specs/semantic-search-qualification/spec.md");
        write(root, "openspec/schemas/detailed-uml/templates/spec.md");
        write(root, "core/src/test/java/com/nexus/search/SearchServiceTest.java");
        write(root, "adapters/rest-quarkus/src/test/java/com/nexus/rest/RestTest.java");
        write(root, "core/src/main/java/com/nexus/search/lucene/LuceneIndex.java");
        write(root, "core/target/generated-sources/Genere.java");
        write(root, "node_modules/paquet/index.js");
        write(root, ".git/objets.md");
        write(root, ".claude/worktrees/autre/docs/developer/intrus.md");
        write(root, "paquet/.claude/worktrees/autre/docs/developer/intrus-profond.md");
        write(root, "docs/developer/schema.png");
        write(root, "config/application.yml");
        write(root, "scripts/outil.ps1");
        write(root, ".gitignore");
        write(root, "docs/.nexusignore");

        Set<String> files = RealSemanticBenchmarkCorpus.fullCorpusFiles(root);

        assertTrue(files.contains("docs/architecture/adr/GEN-0099-en-vigueur.md"));
        assertTrue(files.contains("docs/project/governance/STATUS.md"));
        assertTrue(files.contains("openspec/schemas/detailed-uml/templates/spec.md"));
        assertFalse(files.contains("openspec/specs/semantic-search-qualification/spec.md"));
        assertTrue(files.contains("core/src/main/java/com/nexus/search/lucene/LuceneIndex.java"));
        assertTrue(files.contains(".gitignore"));
        assertTrue(files.contains("docs/.nexusignore"));
        assertFalse(files.contains("docs/project/history/adr/GEN-0001-remplace.md"));
        assertFalse(files.contains("docs/project/audits/2026-11-16/findings.md"));
        assertFalse(files.contains("docs/project/history/releve.md"));
        assertFalse(files.contains("docs/project/rapport-supervisor/rapport-20261223.md"));
        assertFalse(files.contains("docs/project/sprints/SPR-01/SUIVI.md"));
        assertFalse(files.contains("docs/developer/large-scale-baseline-runbook.md"));
        assertFalse(files.contains(".claude/agent-memory/agent/MEMORY.md"));
        assertFalse(files.contains("docs/developer/openspec-traceability.md"));
        assertFalse(files.contains("scripts/archive/README.md"));
        assertFalse(files.contains("scripts/tests/test_contracts.py"));
        assertFalse(files.contains("scripts/release/fixtures/cas/coverage.md"));
        assertTrue(files.contains("scripts/release/contracts.py"));
        assertFalse(files.contains("openspec/changes/archive/2026-11-16-sprint/design.md"));
        assertFalse(files.contains("openspec/changes/en-cours/proposal.md"));
        assertFalse(files.contains("core/src/test/java/com/nexus/search/SearchServiceTest.java"));
        assertFalse(files.contains("adapters/rest-quarkus/src/test/java/com/nexus/rest/RestTest.java"));
        assertFalse(files.contains("core/target/generated-sources/Genere.java"));
        assertFalse(files.contains("node_modules/paquet/index.js"));
        assertFalse(files.contains(".git/objets.md"));
        assertFalse(files.contains(".claude/worktrees/autre/docs/developer/intrus.md"));
        assertFalse(files.contains("paquet/.claude/worktrees/autre/docs/developer/intrus-profond.md"));
        assertFalse(files.contains("docs/developer/schema.png"));
        assertFalse(files.contains("config/application.yml"));
        assertFalse(files.contains("scripts/outil.ps1"));
        assertEquals(List.of(), RealSemanticBenchmarkCorpus.missingRelevantPaths(files));
    }

    @Test
    void fullCorpusDropsControlSourcesAndKeepsTheirNeighbours() throws IOException {
        Path root = fixtureWithEveryRelevantPath();
        write(root, "docs/architecture/adr/BE-0072-budget.md");
        write(root, "docs/architecture/adr/BE-0072-budget.rules.ts");
        write(root, "scripts/release/docker_contracts.py");
        write(root, "scripts/release/workflow_hygiene.py");
        write(root, "client/src/rules.ts");
        write(root, "client/src/nexus.rules.tsx");
        write(root, ".archgate/rules.d.ts");
        write(root, "docs/architecture/rules.d.ts");
        write(root, "client/src/eslint-rules.d.ts");

        Set<String> files = RealSemanticBenchmarkCorpus.fullCorpusFiles(root);

        assertTrue(files.contains("docs/architecture/adr/BE-0072-budget.md"));
        assertTrue(files.contains("scripts/release/workflow_hygiene.py"));
        assertTrue(files.contains("client/src/rules.ts"));
        assertTrue(files.contains("client/src/nexus.rules.tsx"));
        assertTrue(files.contains("client/src/eslint-rules.d.ts"));
        assertFalse(files.contains(".archgate/rules.d.ts"));
        assertFalse(files.contains("docs/architecture/rules.d.ts"));
        assertEquals(List.of(), files.stream()
                .filter(file -> file.endsWith(".rules.ts") || file.endsWith("_contracts.py"))
                .toList());
    }

    @Test
    void materializedFullCorpusCopiesSelectedFilesAndRefusesAMissingRelevantPath() throws IOException {
        Path root = fixtureWithEveryRelevantPath();
        write(root, "docs/project/history/hors-corpus.md");
        write(root, "core/src/test/java/com/nexus/search/HorsCorpusTest.java");

        Path corpus = RealSemanticBenchmarkCorpus.materialize(
                RealSemanticBenchmarkCorpus.Kind.FULL, root, temporaryDirectory.resolve("corpus-full"));

        assertEquals("contenu docs/developer/mcp.md", Files.readString(corpus.resolve("docs/developer/mcp.md")));
        assertFalse(Files.exists(corpus.resolve("docs/project")));
        assertFalse(Files.exists(corpus.resolve("core/src/test")));

        Files.delete(root.resolve("docs/developer/mcp.md"));
        Path secondTarget = temporaryDirectory.resolve("corpus-full-2");
        IllegalStateException rejected = assertThrows(
                IllegalStateException.class,
                () -> RealSemanticBenchmarkCorpus.materialize(
                        RealSemanticBenchmarkCorpus.Kind.FULL, root, secondTarget));
        assertTrue(rejected.getMessage().contains("docs/developer/mcp.md"));
    }

    @Test
    void embeddingCharsCapsEachSourceAtTheEmbeddingLimitAndIgnoresOtherFiles() throws IOException {
        Path root = temporaryDirectory.resolve("budget");
        int limit = SemanticIndexingService.DEFAULT_MAX_EMBEDDING_CHARS;
        writeBytes(root, "docs/court.md", 100);
        writeBytes(root, "docs/limite.md", limit);
        writeBytes(root, "docs/depasse.md", limit + 1);
        writeBytes(root, ".gitignore", 5_000);

        long chars = RealSemanticBenchmarkCorpus.embeddingChars(
                root, Set.of("docs/court.md", "docs/limite.md", "docs/depasse.md", ".gitignore"));

        assertEquals(100L + limit + limit, chars);
    }

    @Test
    void corpusLanguagesAreTheClosedListOfSevenLanguages() {
        for (String file : List.of("A.java", "a.MD", "a.kt", "a.kts", "a.ts", "a.tsx", "a.js", "a.jsx", "a.mjs",
                "a.cjs", "a.py", "a.sql")) {
            assertTrue(RealSemanticBenchmarkCorpus.hasCorpusLanguage(file), file);
        }
        for (String file : List.of("ci.yml", "a.sh", "a.ps1", "a.json", "Dockerfile", "notes.txt", "a.rst", "java",
                "a.go", "a.java.bak")) {
            assertFalse(RealSemanticBenchmarkCorpus.hasCorpusLanguage("dir/" + file), file);
        }
    }

    // Lit le dépôt NEXUS lui-même : le travail du corpus full est le temps des embeddings Ollama
    // séquentiels, qui ne se voit sinon qu'à l'annulation du run réel sur main après 180 minutes.
    // Il compte l'arbre de travail (hors répertoires ignorés par le scanner) : un document non suivi
    // par Git compte aussi en local, ce que la CI, sur un checkout propre, ne voit pas.
    @Test
    void repositoryFullCorpusContainsEveryRelevantPathAndStaysWithinEmbeddingBudget() throws IOException {
        Path repositoryRoot = repositoryRoot();

        Set<String> files = RealSemanticBenchmarkCorpus.fullCorpusFiles(repositoryRoot);
        long chars = RealSemanticBenchmarkCorpus.embeddingChars(repositoryRoot, files);

        // La marge s'affiche aussi sur un build vert : elle s'use sans bruit sinon.
        System.out.println(RealSemanticBenchmarkCorpus.fullEmbeddingBudgetReport(chars));
        assertEquals(List.of(), RealSemanticBenchmarkCorpus.missingRelevantPaths(files));
        assertTrue(RealSemanticBenchmarkCorpus.withinFullEmbeddingBudget(chars),
                () -> RealSemanticBenchmarkCorpus.fullEmbeddingBudgetMessage(chars));
    }

    @Test
    void embeddingVolumeDoesNotDependOnTheLineEndingsOfTheCheckout() throws IOException {
        Path root = temporaryDirectory.resolve("fins-de-ligne");
        Files.createDirectories(root);
        Files.writeString(root.resolve("lf.md"), "un\ndeux\n");
        Files.writeString(root.resolve("crlf.md"), "un\r\ndeux\r\n");
        Files.writeString(root.resolve("cr.md"), "un\rdeux\r");

        assertEquals(8L, RealSemanticBenchmarkCorpus.embeddingChars(root, Set.of("lf.md")));
        assertEquals(8L, RealSemanticBenchmarkCorpus.embeddingChars(root, Set.of("crlf.md")));
        assertEquals(8L, RealSemanticBenchmarkCorpus.embeddingChars(root, Set.of("cr.md")));
    }

    @Test
    void fullEmbeddingBudgetAcceptsTheLimitAndRefusesOneCharacterMore() {
        long limit = RealSemanticBenchmarkCorpus.FULL_EMBEDDING_CHARS_BUDGET;

        assertTrue(RealSemanticBenchmarkCorpus.withinFullEmbeddingBudget(limit - 1));
        assertTrue(RealSemanticBenchmarkCorpus.withinFullEmbeddingBudget(limit));
        assertFalse(RealSemanticBenchmarkCorpus.withinFullEmbeddingBudget(limit + 1));

        String message = RealSemanticBenchmarkCorpus.fullEmbeddingBudgetMessage(limit + 1);
        assertTrue(message.contains(Long.toString(limit + 1)));
        assertTrue(message.contains(Long.toString(limit)));
        assertTrue(message.contains("dépassement 1 caractère"), message);
        assertTrue(message.contains("FULL_EXCLUDED_PREFIXES"));
    }

    @Test
    void budgetReportGivesVolumeLimitAndMarginInCharactersAndPercent() {
        assertEquals("Corpus full : 2755000 caractères, plafond 2900000, marge 145000 caractères (5,00 %)",
                RealSemanticBenchmarkCorpus.fullEmbeddingBudgetReport(2_755_000L));
        assertEquals("Corpus full : 2900000 caractères, plafond 2900000, marge 0 caractère (0,00 %)",
                RealSemanticBenchmarkCorpus.fullEmbeddingBudgetReport(2_900_000L));
        assertEquals("Corpus full : 2900001 caractères, plafond 2900000, dépassement 1 caractère (0,00 %)",
                RealSemanticBenchmarkCorpus.fullEmbeddingBudgetReport(2_900_001L));
    }

    @Test
    void claudeWorktreesAreRecognizedAtAnyDepthOnly() {
        assertTrue(RealSemanticBenchmarkCorpus.isClaudeWorktrees(".claude/worktrees"));
        assertTrue(RealSemanticBenchmarkCorpus.isClaudeWorktrees("paquet/.claude/worktrees"));
        assertFalse(RealSemanticBenchmarkCorpus.isClaudeWorktrees(".claude/worktrees-archive"));
        assertFalse(RealSemanticBenchmarkCorpus.isClaudeWorktrees("docs/worktrees"));
        assertFalse(RealSemanticBenchmarkCorpus.isClaudeWorktrees(".claude"));
    }

    private Path fixtureWithEveryRelevantPath() throws IOException {
        Path root = temporaryDirectory.resolve("snapshot");
        for (RealSemanticBenchmarkCorpus.QueryCase queryCase : RealSemanticBenchmarkCorpus.queries()) {
            for (String relevantPath : queryCase.relevantPaths()) {
                write(root, relevantPath);
            }
        }
        write(root, "core/src/main/java/com/nexus/search/SearchService.java");
        return root;
    }

    private static void writeBytes(Path root, String relativePath, int size) throws IOException {
        Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.write(file, new byte[size]);
    }

    private static void write(Path root, String relativePath) throws IOException {
        Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "contenu " + relativePath);
    }

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("mvnw")) && Files.isDirectory(current.resolve("docs/developer"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Racine du dépôt NEXUS introuvable depuis " + Path.of("").toAbsolutePath());
    }
}
