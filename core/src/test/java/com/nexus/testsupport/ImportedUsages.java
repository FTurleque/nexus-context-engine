package com.nexus.testsupport;

import com.nexus.config.NexusPaths;
import com.nexus.index.CodeIntelligenceSnapshot;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.ProjectRegistry;
import com.nexus.search.lucene.LuceneSearchIndex;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** Usages rendus après la persistance de l'instantané d'un fournisseur, sans relation d'un autre fournisseur. */
public final class ImportedUsages {

    private ImportedUsages() {
    }

    /** Relations {@code source -> cible}, dans l'ordre servi. */
    public static List<String> of(Path home, Path projectRoot, CodeIntelligenceSnapshot snapshot, String symbol)
            throws Exception {
        NexusPaths paths = new NexusPaths(home);
        SqliteDatabase database = new SqliteDatabase(paths);
        SqliteProjectRepository projects = new SqliteProjectRepository(database);
        SqliteIndexRepository repository = new SqliteIndexRepository(database);
        UUID projectId = new ProjectRegistry(projects).register(projectRoot, "imported").id();
        ProjectIndexingServices.of(projects, repository, ProjectScanners.withDefaults(),
                List.of(), new LuceneSearchIndex(paths)).index(projectId);
        repository.replaceExternalCodeIntelligence(projectId, snapshot);
        return repository.searchRelations(projectId, symbol, 10).stream()
                .map(relation -> relation.source() + " -> " + relation.target())
                .toList();
    }
}
