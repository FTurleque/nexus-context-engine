package com.nexus.index;

import com.nexus.config.NexusPaths;
import com.nexus.exposure.PublicOutputProjection;
import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.index.service.ProjectIndexingService;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexReader;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRegistry;
import com.nexus.project.ProjectRepository;
import com.nexus.search.lucene.LuceneSearchIndex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExternalCodeIntelligenceInvalidationTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void onlyAChangeInALanguageThatCarriesTheFactsPurgesThem() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("project"));
        Path source = projectRoot.resolve("src/main/java/demo/App.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "package demo; class App { void run() {} }\n");
        Files.writeString(projectRoot.resolve("tool.py"), "print('a')\n");
        Files.writeString(projectRoot.resolve("build.sh"), "echo a\n");
        Files.writeString(projectRoot.resolve("Dockerfile"), "FROM scratch\n");
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository repository = new SqliteIndexRepository(database);
        ProjectDescriptor project = new ProjectRegistry(projectRepository).register(projectRoot, "demo");
        ProjectIndexingService service = ProjectIndexingServices.of(
                projectRepository, repository, ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer()), new LuceneSearchIndex(paths));
        service.index(project.id());
        persistExternalSnapshot(repository, project, "jdtls");
        persistExternalSnapshot(repository, project, "minos", "tool.py");
        assertEquals(Map.of("jdtls", Set.of("java"), "minos", Set.of("python")),
                repository.findExternalProviderLanguages(project.id()));

        Files.writeString(projectRoot.resolve("build.sh"), "echo b\n");
        Files.writeString(projectRoot.resolve("Dockerfile"), "FROM scratch AS b\n");
        assertEquals(2, service.index(project.id()).changedFiles());
        assertTrue(hasProvider(database, project, "jdtls"));
        assertTrue(hasProvider(database, project, "minos"));

        Files.delete(projectRoot.resolve("build.sh"));
        service.index(project.id());
        assertTrue(hasProvider(database, project, "jdtls"));

        Files.writeString(projectRoot.resolve("tool.py"), "print('b')\n");
        service.index(project.id());
        assertTrue(hasProvider(database, project, "jdtls"));
        assertFalse(hasProvider(database, project, "minos"));

        Files.writeString(source.resolveSibling("Other.java"), "package demo; class Other {}\n");
        service.index(project.id());
        assertFalse(hasProvider(database, project, "jdtls"));

        persistExternalSnapshot(repository, project, "jdtls");
        Files.delete(source.resolveSibling("Other.java"));
        service.index(project.id());
        assertFalse(hasProvider(database, project, "jdtls"));
    }

    @Test
    void aRebuildNamesTheInvalidatedProviderInFrench() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("project"));
        Path source = projectRoot.resolve("src/main/java/demo/App.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "package demo; class App { void run() {} }\n");
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository repository = new SqliteIndexRepository(database);
        ProjectDescriptor project = new ProjectRegistry(projectRepository).register(projectRoot, "demo");
        ProjectIndexingService service = ProjectIndexingServices.of(
                projectRepository, repository, ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer()), new LuceneSearchIndex(paths));
        service.index(project.id());
        persistExternalSnapshot(repository, project, "minos");

        assertEquals(List.of("INDEX_EXTERNAL_INVALIDATED: intelligence de code externe invalidée : minos"),
                PublicOutputProjection.index(project, service.rebuild(project.id())).report().diagnostics());
    }

    @Test
    void purgesSnapshotsFromProvidersThatAreNoLongerConfiguredAfterSourceChanges() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("project"));
        Path source = projectRoot.resolve("src/main/java/demo/App.java");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "package demo; class App { void run() {} }\n");

        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectDescriptor project = new ProjectRegistry(projectRepository).register(projectRoot, "demo");

        ProjectIndexingService service = ProjectIndexingServices.of(
                projectRepository,
                indexRepository,
                ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer()),
                new LuceneSearchIndex(paths));
        service.index(project.id());

        persistExternalSnapshot(indexRepository, project, "jdtls-stale");
        persistExternalSnapshot(indexRepository, project, "minos-stale");

        assertTrue(hasProvider(database, project, "jdtls-stale"));
        assertTrue(hasProvider(database, project, "minos-stale"));

        // Aucun provider n'est configuré dans ce service : les snapshots
        // représentent donc un runtime précédent (JDT) ou un import explicite
        // précédent (MINOS).
        Files.writeString(source, "package demo; class App { void run() {} void stop() {} }\n");
        service.index(project.id());

        assertTrue(!hasProvider(database, project, "jdtls-stale"));
        assertTrue(!hasProvider(database, project, "minos-stale"));
    }

    private static void persistExternalSnapshot(
            IndexRepository repository,
            ProjectDescriptor project,
            String provider) {
        persistExternalSnapshot(repository, project, provider, "src/main/java/demo/App.java");
    }

    private static void persistExternalSnapshot(
            IndexRepository repository,
            ProjectDescriptor project,
            String provider,
            String path) {
        repository.replaceExternalCodeIntelligence(
                project.id(),
                new CodeIntelligenceSnapshot(
                        provider,
                        List.of(new IndexedSymbol(
                                path,
                                new CodeSymbol(
                                        SymbolKind.TYPE,
                                        "ExternalType",
                                        provider + ":demo.ExternalType",
                                        "ExternalType",
                                        1,
                                        1,
                                        provider))),
                        List.of(new IndexedRelation(
                                path,
                                new SymbolRelation(
                                        RelationKind.REFERENCES,
                                        "demo.App#run()",
                                        provider + ":demo.ExternalType",
                                        1.0d,
                                        provider)))));
    }

    private static boolean hasProvider(
            SqliteDatabase database,
            ProjectDescriptor project,
            String provider) {
        return SqliteIndexReader.symbols(database, project.id()).stream()
                        .anyMatch(symbol -> provider.equals(symbol.symbol().sourceProvider()))
                || SqliteIndexReader.relations(database, project.id()).stream()
                        .anyMatch(relation -> provider.equals(relation.sourceProvider()));
    }
}
