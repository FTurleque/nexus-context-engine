package com.nexus.index;

import com.nexus.config.NexusPaths;
import com.nexus.exposure.PublicOutputProjection;
import com.nexus.index.scan.ProjectScanner;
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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Projet temporaire enregistré, son index et le service qui l'indexe, pour les tests d'indexation. */
final class IndexedProjectFixture {

    final Path root;
    private final SqliteDatabase database;
    private final ProjectRegistry registry;
    private final IndexRepository repository;
    private final LuceneSearchIndex searchIndex;
    private final ProjectIndexingService service;
    private final ProjectDescriptor project;

    IndexedProjectFixture(Path directory, ProjectScanner scanner, LanguageAnalyzer... analyzers) throws Exception {
        root = Files.createDirectories(directory.resolve("project"));
        NexusPaths paths = new NexusPaths(directory.resolve("nexus-home"));
        database = new SqliteDatabase(paths);
        ProjectRepository projects = new SqliteProjectRepository(database);
        registry = new ProjectRegistry(projects);
        repository = new SqliteIndexRepository(database);
        searchIndex = new LuceneSearchIndex(paths);
        service = ProjectIndexingServices.of(projects, repository, scanner, List.of(analyzers), searchIndex);
        project = registry.register(root, "fixture");
    }

    void write(String relativePath, String content) throws IOException {
        Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    IndexingReport index() throws IOException {
        return service.index(project.id());
    }

    IndexingReport rebuild() throws IOException {
        return service.rebuild(project.id());
    }

    IndexFreshness freshness() throws IOException {
        return service.freshness(registry.get(project.id()));
    }

    IndexStatus status() {
        return registry.get(project.id()).indexStatus();
    }

    List<String> indexedPaths() {
        return repository.findFiles(project.id()).keySet().stream().sorted().toList();
    }

    List<String> symbolNames() {
        return SqliteIndexReader.symbols(database, project.id()).stream()
                .map(indexed -> indexed.symbol().name()).sorted().toList();
    }

    boolean finds(String word) throws IOException {
        return !searchIndex.search(project.id(), word, 10).isEmpty();
    }

    /** Diagnostics du rapport tels que les trois canaux les publient. */
    List<String> published(IndexingReport report) {
        return PublicOutputProjection.index(project, report).report().diagnostics();
    }

    /** Fichiers, symboles et relations de l'index, sans les identifiants que SQLite attribue. */
    String content() {
        Map<String, String> files = new TreeMap<>();
        repository.findFiles(project.id()).forEach((path, file) ->
                files.put(path, file.language() + " " + file.category() + " " + file.contentHash()));
        return files + "\n"
                + SqliteIndexReader.symbols(database, project.id()).stream().map(Object::toString).sorted().toList() + "\n"
                + SqliteIndexReader.relations(database, project.id()).stream().map(Object::toString).sorted().toList();
    }

    /** Modifie directement une ligne de fichier indexé, comme l'aurait laissée une autre version de NEXUS. */
    void overwriteIndexedFile(String relativePath, String column, String value) throws Exception {
        try (var connection = database.openConnection();
             var update = connection.prepareStatement(
                     "UPDATE indexed_files SET " + column + " = ? WHERE relative_path = ?")) {
            update.setString(1, value);
            update.setString(2, relativePath);
            if (update.executeUpdate() != 1) {
                throw new IllegalStateException("Fichier indexé introuvable : " + relativePath);
            }
        }
    }
}
