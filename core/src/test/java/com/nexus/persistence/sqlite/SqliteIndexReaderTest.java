package com.nexus.persistence.sqlite;

import com.nexus.config.NexusPaths;
import com.nexus.index.CodeIntelligenceSnapshot;
import com.nexus.index.CodeSymbol;
import com.nexus.index.FileCategory;
import com.nexus.index.IndexRepository;
import com.nexus.index.IndexedRelation;
import com.nexus.index.IndexedSymbol;
import com.nexus.index.RelationKind;
import com.nexus.index.SymbolKind;
import com.nexus.index.SymbolRelation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lecture complète réservée aux tests, et absence de cette lecture dans le port de production. */
class SqliteIndexReaderTest {

    private static final String PROVIDER = "scip";
    private static final UUID PROJECT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID EMPTY_PROJECT = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @TempDir
    Path temporaryDirectory;

    private SqliteDatabase database;

    @BeforeEach
    void persistASnapshotInReverseOrder() throws Exception {
        database = new SqliteDatabase(new NexusPaths(temporaryDirectory.resolve("home")));
        try (Connection connection = database.openConnection()) {
            insertProject(connection, PROJECT);
            insertProject(connection, EMPTY_PROJECT);
            insertFile(connection, "a.txt");
            insertFile(connection, "b.txt");
        }
        new SqliteIndexRepository(database).replaceExternalCodeIntelligence(PROJECT, new CodeIntelligenceSnapshot(
                PROVIDER,
                List.of(symbol("b.txt", "First", 1), symbol("a.txt", "Second", 2), symbol("a.txt", "Beta", 1),
                        symbol("a.txt", "Alpha", 1)),
                List.of(relation("Beta", RelationKind.CALLS, "Alpha"), relation("Alpha", RelationKind.REFERENCES, "Beta"),
                        relation("Alpha", RelationKind.CALLS, "Second"), relation("Alpha", RelationKind.CALLS, "First"))));
    }

    @Test
    void everySymbolIsReadByPathLineThenName() {
        assertEquals(List.of("a.txt:1 Alpha", "a.txt:1 Beta", "a.txt:2 Second", "b.txt:1 First"),
                SqliteIndexReader.symbols(database, PROJECT).stream()
                        .map(indexed -> indexed.relativePath() + ":" + indexed.symbol().startLine() + " "
                                + indexed.symbol().name())
                        .toList());
        assertEquals(List.of(), SqliteIndexReader.symbols(database, EMPTY_PROJECT));
    }

    @Test
    void everyRelationIsReadBySourceKindThenTarget() {
        assertEquals(List.of("Alpha CALLS First", "Alpha CALLS Second", "Alpha REFERENCES Beta", "Beta CALLS Alpha"),
                SqliteIndexReader.relations(database, PROJECT).stream()
                        .map(relation -> relation.source() + " " + relation.kind() + " " + relation.target())
                        .toList());
        assertEquals(List.of(), SqliteIndexReader.relations(database, EMPTY_PROJECT));
    }

    @Test
    void theProductionPortReadsNeitherEverySymbolNorEveryRelation() {
        List<String> unbounded = Arrays.stream(IndexRepository.class.getMethods())
                .filter(method -> Arrays.equals(method.getParameterTypes(), new Class<?>[] {UUID.class}))
                .filter(SqliteIndexReaderTest::readsSymbolsOrRelations)
                .map(Method::getName)
                .sorted()
                .toList();

        assertEquals(List.of(), unbounded);
        assertTrue(Arrays.stream(IndexRepository.class.getMethods()).map(Method::getName).toList()
                .containsAll(List.of("searchSymbols", "searchRelations", "statistics")));
    }

    /** Symboles et relations, ou projection des types vers leur fichier : seule map de textes du port. */
    private static boolean readsSymbolsOrRelations(Method method) {
        String result = method.getGenericReturnType().getTypeName();
        return result.contains(IndexedSymbol.class.getName())
                || result.contains(SymbolRelation.class.getName())
                || result.equals("java.util.Map<java.lang.String, java.lang.String>");
    }

    private static IndexedSymbol symbol(String path, String name, int line) {
        return new IndexedSymbol(path, new CodeSymbol(SymbolKind.CLASS, name, name, name, line, line, PROVIDER));
    }

    private static IndexedRelation relation(String source, RelationKind kind, String target) {
        return new IndexedRelation("a.txt", new SymbolRelation(kind, source, target, 1.0d, PROVIDER));
    }

    private static void insertProject(Connection connection, UUID projectId) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO projects(id, name, root_path, source_type, last_indexed_at, index_status)
                VALUES (?, ?, ?, 'LOCAL', NULL, 'READY')
                """)) {
            statement.setString(1, projectId.toString());
            statement.setString(2, projectId.toString());
            statement.setString(3, projectId.toString());
            statement.executeUpdate();
        }
    }

    private static void insertFile(Connection connection, String path) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO indexed_files(project_id, relative_path, language, size_bytes, content_hash,
                                          modified_at, estimated_tokens, category)
                VALUES (?, ?, 'text', 1, 'hash', '2026-01-01T00:00:00Z', 1, ?)
                """)) {
            statement.setString(1, PROJECT.toString());
            statement.setString(2, path);
            statement.setString(3, FileCategory.SOURCE.name());
            statement.executeUpdate();
        }
    }
}
