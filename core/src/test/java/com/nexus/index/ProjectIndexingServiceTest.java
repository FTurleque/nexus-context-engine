package com.nexus.index;

import com.nexus.index.scan.ProjectScanners;
import com.nexus.search.SearchIndexWrites;
import com.nexus.config.NexusPaths;
import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.index.markdown.MarkdownLanguageAnalyzer;
import com.nexus.index.service.ProjectIndexingService;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexReader;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRegistry;
import com.nexus.project.ProjectRepository;
import com.nexus.search.lucene.LuceneSearchIndex;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProjectIndexingServiceTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void indexesIncrementallyAndPropagatesChangesAndDeletions() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("project"));
        Path sourceFile = projectRoot.resolve("src/main/java/demo/App.java");
        Files.createDirectories(sourceFile.getParent());
        Files.writeString(sourceFile, """
                package demo;
                import java.util.List;
                class App {
                    void run() {}
                }
                """);

        Path generatedFile = projectRoot.resolve("target/generated/Generated.java");
        Files.createDirectories(generatedFile.getParent());
        Files.writeString(generatedFile, "class Generated {}\n");

        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectRegistry registry = new ProjectRegistry(projectRepository);
        ProjectDescriptor project = registry.register(projectRoot, "demo");

        ProjectIndexingService service = ProjectIndexingServices.of(
                projectRepository,
                indexRepository,
                ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer()),
                new LuceneSearchIndex(paths));

        IndexingReport first = service.index(project.id());
        assertEquals(1, first.scannedFiles());
        assertEquals(1, first.changedFiles());
        assertEquals(0, first.removedFiles());
        assertTrue(first.fullSearchRebuild());
        assertEquals(IndexStatistics.of(Map.of("java", 1L), 2, 1), first.statistics());
        assertEquals(1, luceneDocumentCount(paths, project));
        assertEquals(IndexStatus.READY, registry.get(project.id()).indexStatus());

        IndexingReport second = service.index(project.id());
        assertEquals(0, second.changedFiles());
        assertEquals(0, second.removedFiles());
        assertFalse(second.fullSearchRebuild());
        assertEquals(IndexStatistics.of(Map.of("java", 1L), 2, 1), second.statistics());

        Files.writeString(sourceFile, """
                package demo;
                import java.util.List;
                class App {
                    void run() {}
                    void stop() {}
                }
                """);

        IndexingReport third = service.index(project.id());
        assertEquals(1, third.changedFiles());
        assertEquals(IndexStatistics.of(Map.of("java", 1L), 3, 1), third.statistics());
        assertEquals(1, luceneDocumentCount(paths, project));

        Files.delete(sourceFile);
        IndexingReport fourth = service.index(project.id());
        assertEquals(0, fourth.scannedFiles());
        assertEquals(0, fourth.changedFiles());
        assertEquals(1, fourth.removedFiles());
        assertEquals(IndexStatistics.of(Map.of(), 0, 0), fourth.statistics());
        assertEquals(0, luceneDocumentCount(paths, project));
    }

    @Test
    void keepsSkillsCanonicalInSqliteButPurgesThemFromGenericLuceneIndex() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("skills-project"));
        Path sourceFile = projectRoot.resolve("src/main/java/demo/App.java");
        Files.createDirectories(sourceFile.getParent());
        Files.writeString(sourceFile, "package demo; class App {}\n");
        Path skillFile = projectRoot.resolve(".agents/skills/testing/SKILL.md");
        Files.createDirectories(skillFile.getParent());
        Files.writeString(skillFile, """
                ---
                name: testing
                description: Run focused tests for Java changes.
                ---
                # Testing skill
                """);

        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("skills-nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectDescriptor project = new ProjectRegistry(projectRepository).register(projectRoot, "skills-demo");
        LuceneSearchIndex searchIndex = new LuceneSearchIndex(paths);
        ProjectIndexingService service = ProjectIndexingServices.of(
                projectRepository,
                indexRepository,
                ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer(), new MarkdownLanguageAnalyzer()),
                searchIndex);

        IndexingReport first = service.index(project.id());
        assertEquals(2, first.statistics().files());
        assertEquals(1, luceneDocumentCount(paths, project));

        // Simule un document SKILL laissé dans Lucene par une ancienne version.
        SearchIndexWrites.applyChanges(searchIndex, 
                project.id(),
                List.of(new SearchDocument(
                        ".agents/skills/testing/SKILL.md",
                        "markdown",
                        FileCategory.SKILL,
                        "legacy skill document",
                        List.of())),
                Set.of());
        assertEquals(2, luceneDocumentCount(paths, project));

        IndexingReport second = service.index(project.id());
        assertEquals(0, second.changedFiles());
        assertEquals(0, second.removedFiles());
        assertEquals(2, second.statistics().files());
        assertEquals(1, luceneDocumentCount(paths, project));
    }

    @Test
    void mergesExternalCodeIntelligenceAndPurgesItWhenTheIndexDisappears() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("external-index-project"));
        Path sourceFile = projectRoot.resolve("src/main/java/demo/App.java");
        Files.createDirectories(sourceFile.getParent());
        Files.writeString(sourceFile, """
                package demo;
                class App {
                    void run() {}
                }
                """);

        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("external-index-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectDescriptor project = new ProjectRegistry(projectRepository).register(projectRoot, "external-demo");
        boolean[] available = {true};
        String provider = "test-external";
        CodeIndexImporter importer = new CodeIndexImporter() {
            @Override
            public String sourceProvider() {
                return provider;
            }

            @Override
            public Optional<CodeIntelligenceSnapshot> importIndex(Path root) {
                if (!available[0]) {
                    return Optional.empty();
                }
                return Optional.of(new CodeIntelligenceSnapshot(
                        provider,
                        List.of(
                                new IndexedSymbol(
                                        "src/main/java/demo/App.java",
                                        new CodeSymbol(
                                                SymbolKind.METHOD,
                                                "run",
                                                "external:demo.App#run()",
                                                "run()",
                                                3,
                                                3,
                                                provider)),
                                new IndexedSymbol(
                                        "src/main/java/demo/App.java",
                                        new CodeSymbol(
                                                SymbolKind.TYPE,
                                                "ExternalOnly",
                                                "external:demo.ExternalOnly",
                                                "ExternalOnly",
                                                4,
                                                4,
                                                provider))),
                        List.of(new IndexedRelation(
                                "src/main/java/demo/App.java",
                                new SymbolRelation(
                                        RelationKind.REFERENCES,
                                        "src/main/java/demo/App.java",
                                        "external:demo.Dependency",
                                        0.95d,
                                        provider)))));
            }
        };

        ProjectIndexingService service = ProjectIndexingServices.withImporters(
                projectRepository,
                indexRepository,
                ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer()),
                new LuceneSearchIndex(paths),
                List.of(importer));

        IndexingReport enriched = service.index(project.id());
        // Persistence provenance-aware (P1) : le symbole `run` du provider externe n'est plus
        // avalé par le `run` embarqué équivalent — chaque provenance conserve sa ligne. On a donc
        // 2 symboles embarqués (App, run) + 2 symboles externes (run, ExternalOnly) = 4 au total.
        assertEquals(IndexStatistics.of(Map.of("java", 1L), 4, 1), enriched.statistics());
        assertEquals(2, SqliteIndexReader.symbols(database, project.id()).stream()
                .filter(indexed -> indexed.symbol().sourceProvider().equals(provider))
                .count());
        assertEquals(provider, SqliteIndexReader.relations(database, project.id()).getFirst().sourceProvider());

        available[0] = false;
        IndexingReport withoutExternalIndex = service.index(project.id());
        assertEquals(0, withoutExternalIndex.changedFiles());
        assertEquals(IndexStatistics.of(Map.of("java", 1L), 2, 0), withoutExternalIndex.statistics());
        assertTrue(SqliteIndexReader.symbols(database, project.id()).stream()
                .noneMatch(indexed -> indexed.symbol().sourceProvider().equals(provider)));
    }

    @Test
    void runsActiveProviderOnlyOnDeepIndexAndPurgesItAfterJavaChanges() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("active-provider-project"));
        Path sourceFile = projectRoot.resolve("src/main/java/demo/App.java");
        Files.createDirectories(sourceFile.getParent());
        Files.writeString(sourceFile, """
                package demo;
                class App {
                    void run() {}
                }
                """);

        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("active-provider-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectDescriptor project = new ProjectRegistry(projectRepository).register(projectRoot, "active-provider-demo");
        String providerName = "deep-test";
        int[] invocations = {0};
        CodeIntelligenceProvider provider = new CodeIntelligenceProvider() {
            @Override
            public String sourceProvider() {
                return providerName;
            }

            @Override
            public CodeIntelligenceSnapshot analyze(Path root) {
                invocations[0]++;
                return new CodeIntelligenceSnapshot(
                        providerName,
                        List.of(new IndexedSymbol(
                                "src/main/java/demo/App.java",
                                new CodeSymbol(
                                        SymbolKind.TYPE,
                                        "ResolvedDependency",
                                        "demo.ResolvedDependency",
                                        "ResolvedDependency",
                                        5,
                                        5,
                                        providerName))),
                        List.of(new IndexedRelation(
                                "src/main/java/demo/App.java",
                                new SymbolRelation(
                                        RelationKind.REFERENCES,
                                        "demo.App#run()",
                                        "demo.ResolvedDependency",
                                        1.0d,
                                        providerName))));
            }
        };

        ProjectIndexingService service = ProjectIndexingServices.withProviders(
                projectRepository,
                indexRepository,
                ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer()),
                new LuceneSearchIndex(paths),
                List.of(),
                List.of(provider));

        IndexingReport baseline = service.index(project.id());
        assertEquals(0, invocations[0]);
        assertEquals(IndexStatistics.of(Map.of("java", 1L), 2, 0), baseline.statistics());

        IndexingReport deep = service.indexWithCodeIntelligence(project.id());
        assertEquals(1, invocations[0]);
        assertEquals(IndexStatistics.of(Map.of("java", 1L), 3, 1), deep.statistics());

        IndexingReport unchanged = service.index(project.id());
        assertEquals(1, invocations[0]);
        assertEquals(IndexStatistics.of(Map.of("java", 1L), 3, 1), unchanged.statistics());

        Files.writeString(sourceFile, """
                package demo;
                class App {
                    void run() {}
                    void stop() {}
                }
                """);
        IndexingReport changed = service.index(project.id());
        assertEquals(1, invocations[0]);
        assertEquals(IndexStatistics.of(Map.of("java", 1L), 3, 0), changed.statistics());
        assertTrue(SqliteIndexReader.symbols(database, project.id()).stream()
                .noneMatch(indexed -> indexed.symbol().sourceProvider().equals(providerName)));

        IndexingReport deepAgain = service.indexWithCodeIntelligence(project.id());
        assertEquals(2, invocations[0]);
        assertEquals(IndexStatistics.of(Map.of("java", 1L), 4, 1), deepAgain.statistics());
    }

    @Test
    void anOversizedSecretExcludesOnlyItsFileFromDerivedIndexes() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("oversized"));
        String value = "y".repeat(5_000);
        Files.writeString(projectRoot.resolve("first.md"), "# firstMarker\n");
        Files.writeString(projectRoot.resolve("second.md"), "# secondMarker\n");
        Files.writeString(projectRoot.resolve("leak.md"), "# leakMarker\npassword = \"" + value + "\"\n");

        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("oversized-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        ProjectRegistry registry = new ProjectRegistry(projectRepository);
        ProjectDescriptor project = registry.register(projectRoot, "oversized");
        LuceneSearchIndex searchIndex = new LuceneSearchIndex(paths);
        SqliteIndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectIndexingService service = ProjectIndexingServices.of(
                projectRepository,
                indexRepository,
                ProjectScanners.withDefaults(),
                List.of(new MarkdownLanguageAnalyzer()),
                searchIndex);

        IndexingReport report = service.index(project.id());

        assertEquals(IndexStatus.READY, registry.get(project.id()).indexStatus());
        // Le fichier refusé par la redaction reste dans l'index structurel SQLite.
        assertTrue(indexRepository.findFiles(project.id()).containsKey("leak.md"));
        assertEquals(2, luceneDocumentCount(paths, project));
        assertEquals(1, searchIndex.search(project.id(), "firstMarker", 10).size());
        assertEquals(1, searchIndex.search(project.id(), "secondMarker", 10).size());
        assertTrue(searchIndex.search(project.id(), "leakMarker", 10).isEmpty());
        assertEquals(List.of(new IndexingDiagnostic("INDEX_REDACTION_LIMIT",
                        "fichier exclu des index lexical et sémantique", "leak.md",
                        "valeur sensible dépassant la limite de redaction")),
                report.diagnostics());
        assertFalse(report.diagnostics().toString().contains("yyyy"));

        Files.writeString(projectRoot.resolve("first.md"), "# firstMarker\npassword = \"" + value + "\"\n");
        IndexingReport incremental = service.index(project.id());
        assertFalse(incremental.fullSearchRebuild());
        assertTrue(searchIndex.search(project.id(), "firstMarker", 10).isEmpty());
        assertEquals(1, luceneDocumentCount(paths, project));
    }

    /** Projet indexé avant la règle de nom de Kotlin : la catégorie seule du fichier inchangé a changé. */
    @Test
    void aFileIndexedBeforeItsTestNamingRuleIsStaleThenRecategorizedAlone() throws Exception {
        IndexedProjectFixture project = new IndexedProjectFixture(
                temporaryDirectory, ProjectScanners.withDefaults(), new MarkdownLanguageAnalyzer());
        project.write("src/main/kotlin/demo/OrderIT.kt", "class OrderIT\n");
        project.write("src/main/kotlin/demo/Order.kt", "class Order\n");
        project.write("README.md", "# Commande\n");
        project.index();
        String expected = project.content();
        assertTrue(expected.contains("OrderIT.kt=kotlin TEST"));
        project.overwriteIndexedFile("src/main/kotlin/demo/OrderIT.kt", "category", "SOURCE");

        IndexFreshness freshness = project.freshness();
        assertEquals(new IndexFreshness(true, 0, 1, 0, freshness.lastIndexedAt()), freshness);

        IndexingReport report = project.index();
        assertEquals(1, report.changedFiles());
        assertFalse(report.fullSearchRebuild());
        assertEquals(expected, project.content());
        assertFalse(project.freshness().stale());
    }

    /** Spec {@code project-indexing-exclusions} : compte exact des fichiers nommés d'après leur contenu. */
    @Test
    void filesNamedAfterPasswordsTokensOrCredentialsAreNeverIndexed() throws Exception {
        IndexedProjectFixture project = new IndexedProjectFixture(
                temporaryDirectory, ProjectScanners.withDefaults(), new MarkdownLanguageAnalyzer());
        for (String name : List.of("passwords.txt", "passwords.csv", "pwd.txt", "token.txt", "tokens.csv",
                "conf/Secret.yaml", "gcp-credentials.json", "client_secret.json", "client_secret_12.apps.json",
                "passwords (1).txt")) {
            project.write(name, "FAKE\n");
        }
        project.write(".nexusignore", "!passwords.txt\n");
        project.write(".gitignore", ".gitignore\n.nexusignore\n");
        project.write("App.java", "class App {}\n");

        IndexingReport report = project.index();

        assertEquals(List.of("App.java"), project.indexedPaths());
        assertEquals(List.of("INDEX_FILES_SENSITIVE: fichiers sensibles non indexés : 10"), project.published(report));
    }

    /** Un fichier resté dans l'index d'une version antérieure disparaît à la réindexation. */
    @Test
    void aSensitiveFileIndexedByAnEarlierVersionDisappearsWhenReindexed() throws Exception {
        IndexedProjectFixture project = new IndexedProjectFixture(
                temporaryDirectory, ProjectScanners.withDefaults(), new MarkdownLanguageAnalyzer());
        project.write("notes.md", "marqueurtemoin\n");
        project.write("ancien.md", "marqueurancien\n");
        project.index();
        Files.delete(project.root.resolve("ancien.md"));
        project.write("token.txt", "marqueurancien\n");
        project.overwriteIndexedFile("ancien.md", "relative_path", "token.txt");

        project.rebuild();

        assertEquals(List.of("notes.md"), project.indexedPaths());
        assertFalse(project.finds("marqueurancien"));
        assertTrue(project.finds("marqueurtemoin"));
    }

    @Test
    void everyPublishedDiagnosticStartsWithItsCode() throws Exception {
        IndexedProjectFixture project = new IndexedProjectFixture(
                temporaryDirectory, ProjectScanners.withMaxFileSize(6_000L), new MarkdownLanguageAnalyzer());
        project.write("gros.txt", "x".repeat(6_001));
        project.write(".pgpass", "FAKE");
        project.write("cle.pem", "FAKE");
        project.write("leak.md", "password = \"" + "FAKE".repeat(1_250) + "\"\n");

        assertEquals(List.of(
                "INDEX_FILE_TOO_LARGE: fichier ignoré : gros.txt (6001 octets > limite 6000 octets)",
                "INDEX_FILES_SENSITIVE: fichiers sensibles non indexés : 2",
                "INDEX_REDACTION_LIMIT: fichier exclu des index lexical et sémantique : leak.md"
                        + " (valeur sensible dépassant la limite de redaction)"),
                project.published(project.index()));
    }

    private static int luceneDocumentCount(NexusPaths paths, ProjectDescriptor project) throws Exception {
        try (Directory directory = FSDirectory.open(paths.projectLuceneIndex(project.id()));
             DirectoryReader reader = DirectoryReader.open(directory)) {
            return reader.numDocs();
        }
    }
}
