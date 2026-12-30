package com.nexus.persistence.sqlite;

import com.nexus.config.NexusPaths;
import com.nexus.index.RelationKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqliteGraphNeighborhoodProjectionTest {

    private static final int UNRELATED_STRUCTURAL_TYPES = 20_000;
    private static final String APP_PATH = "src/App.java";
    private static final String CONTRACT = "src/PaymentGateway.java";
    private static final String CONTRACT_TYPE = "pay.PaymentGateway";
    private static final String STRIPE = "src/StripeGateway.java";
    private static final String STRIPE_TYPE = "pay.StripeGateway";
    private static final String CALLER = "src/OrderService.java";
    private static final String CALLER_METHOD = "pay.OrderService#pay()";
    private static final String WRITER = "src/InvoiceWriter.java";
    private static final String WRITER_TYPE = "pay.InvoiceWriter";
    private static final String CLASS = "CLASS";
    private static final String METHOD = "METHOD";

    @TempDir
    Path tempDir;

    private Connection structuralConnection;
    private SqliteIndexRepository structuralRepository;
    private UUID structuralProjectId;

    @Test
    void incomingUnionDeduplicatesNestedOwnersAndPreservesProjectAndPrefixBoundaries() throws Exception {
        SqliteDatabase database = new SqliteDatabase(new NexusPaths(tempDir.resolve("incoming-home")));
        UUID projectId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        try (Connection connection = database.openConnection()) {
            insertProject(connection, projectId);
            insertProject(connection, otherId);
            long seed = insertFile(connection, projectId, "src/Seed.java");
            long caller = insertFile(connection, projectId, "src/Caller.java");
            long nearMiss = insertFile(connection, projectId, "src/NearMiss.java");
            long other = insertFile(connection, otherId, "src/Other.java");
            insertType(connection, seed, "Seed", "demo.Seed");
            insertType(connection, seed, "Inner", "demo.Seed.Inner");
            insertImport(connection, projectId, caller, "src/Caller.java", "demo.Seed");
            insertImport(connection, projectId, caller, "src/Caller.java", "demo.Seed.Inner");
            insertImport(connection, projectId, caller, "src/Caller.java", "demo.Seed.Inner.method");
            insertImport(connection, projectId, nearMiss, "src/NearMiss.java", "demo.Seedling");
            insertImport(connection, projectId, nearMiss, "src/NearMiss.java", "demo.Seed/Excluded");
            insertImport(connection, otherId, other, "src/Other.java", "demo.Seed");
        }
        SqliteIndexRepository repository = new SqliteIndexRepository(database);
        assertEquals(Map.of("src/Seed.java", Set.of("src/Caller.java")),
                repository.findGraphNeighbors(projectId, Set.of("src/Seed.java"), 10));
    }

    @Test
    void projectsOnlyRequestedGraphNeighborhoodAndHonorsEdgeBudget() throws Exception {
        SqliteDatabase database = new SqliteDatabase(new NexusPaths(tempDir.resolve("home")));
        UUID projectId = UUID.randomUUID();
        try (Connection connection = database.openConnection()) {
            insertProject(connection, projectId);
            long app = insertFile(connection, projectId, APP_PATH);
            long dependency = insertFile(connection, projectId, "src/Dependency.java");
            long caller = insertFile(connection, projectId, "src/Caller.java");
            long unrelated = insertFile(connection, projectId, "src/Unrelated.java");

            insertType(connection, app, "App", "demo.App");
            insertType(connection, dependency, "Dependency", "demo.Dependency");
            insertType(connection, caller, "Caller", "demo.Caller");
            insertType(connection, unrelated, "Unrelated", "demo.Unrelated");

            insertImport(connection, projectId, app, APP_PATH, "demo.Dependency.Inner");
            insertImport(connection, projectId, caller, "src/Caller.java", "demo.App");
            insertImport(connection, projectId, unrelated, "src/Unrelated.java", "demo.Dependency");
        }

        SqliteIndexRepository repository = new SqliteIndexRepository(database);
        Map<String, Set<String>> neighbors =
                repository.findGraphNeighbors(projectId, Set.of(APP_PATH), 10);

        assertEquals(
                Set.of("src/Dependency.java", "src/Caller.java"),
                neighbors.get(APP_PATH));

        Map<String, Set<String>> bounded =
                repository.findGraphNeighbors(projectId, Set.of(APP_PATH), 1);
        long materializedEdges = bounded.values().stream().mapToLong(Set::size).sum();
        assertTrue(materializedEdges <= 1, "graph projection must honor the global edge budget");
    }

    @Test
    void skipsUnresolvedOutgoingImportsBeforeApplyingEdgeBudget() throws Exception {
        SqliteDatabase database = new SqliteDatabase(new NexusPaths(tempDir.resolve("unresolved-home")));
        UUID projectId = UUID.randomUUID();
        try (Connection connection = database.openConnection()) {
            insertProject(connection, projectId);
            long app = insertFile(connection, projectId, APP_PATH);
            long local = insertFile(connection, projectId, "src/Local.java");

            insertType(connection, app, "App", "demo.App");
            insertType(connection, local, "Local", "zzz.Local");

            // L'import externe trie avant l'import local. Une limite appliquée aux
            // relations brutes retournerait donc zéro voisin avec maxEdges=1.
            insertImport(connection, projectId, app, APP_PATH, "aaa.External");
            insertImport(connection, projectId, app, APP_PATH, "zzz.Local");
        }

        SqliteIndexRepository repository = new SqliteIndexRepository(database);

        assertEquals(
                Map.of(APP_PATH, Set.of("src/Local.java")),
                repository.findGraphNeighbors(projectId, Set.of(APP_PATH), 1));
    }

    @Test
    void resumesOutgoingScanAfterLastPairAcrossSeveralPagesOfUnresolvedImports() throws Exception {
        SqliteDatabase database = new SqliteDatabase(new NexusPaths(tempDir.resolve("keyset-home")));
        UUID projectId = UUID.randomUUID();
        // Plus de trois pages de 64 imports externes triés avant les imports locaux,
        // répartis sur deux fichiers demandés : la reprise doit franchir la frontière
        // entre source_ref sans sauter ni répéter de couple.
        int unresolvedPerSeed = 100;
        try (Connection connection = database.openConnection()) {
            connection.setAutoCommit(false);
            insertProject(connection, projectId);
            long app = insertFile(connection, projectId, APP_PATH);
            long other = insertFile(connection, projectId, "src/Other.java");
            long local = insertFile(connection, projectId, "src/Local.java");
            long tail = insertFile(connection, projectId, "src/Tail.java");
            insertType(connection, local, "Local", "zzz.Local");
            insertType(connection, tail, "Tail", "zzz.Tail");
            for (int index = 0; index < unresolvedPerSeed; index++) {
                String suffix = String.format("%03d", index);
                insertImport(connection, projectId, app, APP_PATH, "aaa.External" + suffix);
                insertImport(connection, projectId, other, "src/Other.java", "aaa.External" + suffix);
            }
            insertImport(connection, projectId, app, APP_PATH, "zzz.Local");
            insertImport(connection, projectId, other, "src/Other.java", "zzz.Tail");
            connection.commit();
        }

        SqliteIndexRepository repository = new SqliteIndexRepository(database);

        assertEquals(
                Map.of(APP_PATH, Set.of("src/Local.java"), "src/Other.java", Set.of("src/Tail.java")),
                repository.findGraphNeighbors(projectId, Set.of(APP_PATH, "src/Other.java"), 2));
        assertEquals(
                Map.of(APP_PATH, Set.of("src/Local.java")),
                repository.findGraphNeighbors(projectId, Set.of(APP_PATH, "src/Other.java"), 1));
    }

    @Test
    void keysetPagesConcatenateToTheFullOrderedOutgoingScan() throws Exception {
        SqliteDatabase database = new SqliteDatabase(new NexusPaths(tempDir.resolve("keyset-exact-home")));
        UUID projectId = UUID.randomUUID();
        try (Connection connection = database.openConnection()) {
            connection.setAutoCommit(false);
            insertProject(connection, projectId);
            for (String seed : List.of("src/A.java", "src/B.java", "src/C.java")) {
                long file = insertFile(connection, projectId, seed);
                // Cibles hautes avant les cibles basses de la source suivante : une clé
                // réduite à target_ref sauterait les premières lignes de chaque source.
                for (String target : List.of("a.One", "m.Two", "z.Three", "z.Three.method", "z.Zeta")) {
                    insertImport(connection, projectId, file, seed, target);
                }
                // Doublon : DISTINCT doit garder des couples uniques.
                insertImport(connection, projectId, file, seed, "m.Two");
            }
            connection.commit();
        }

        String requested = "[\"src/C.java\",\"src/A.java\",\"src/B.java\"]";
        try (Connection connection = database.openConnection()) {
            List<String> expected = outgoingPage(connection, projectId, requested, null, null, 1_000);
            assertEquals(15, expected.size(), expected.toString());

            for (int pageSize = 1; pageSize <= 4; pageSize++) {
                List<String> paged = new ArrayList<>();
                String lastSource = null;
                String lastTarget = null;
                List<String> page;
                do {
                    page = outgoingPage(connection, projectId, requested, lastSource, lastTarget, pageSize);
                    paged.addAll(page);
                    if (!page.isEmpty()) {
                        String[] last = page.get(page.size() - 1).split("\\|", 2);
                        lastSource = last[0];
                        lastTarget = last[1];
                    }
                } while (page.size() == pageSize);
                assertEquals(expected, paged, "pages de " + pageSize);
            }
        }
    }

    private static List<String> outgoingPage(
            Connection connection,
            UUID projectId,
            String requested,
            String afterSource,
            String afterTarget,
            int pageSize) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(SqliteGraphQueries.OUTGOING_GRAPH_SQL)) {
            statement.setString(1, requested);
            statement.setString(2, projectId.toString());
            statement.setString(3, "IMPORTS");
            statement.setString(4, afterSource);
            statement.setString(5, afterTarget);
            statement.setInt(6, pageSize);
            List<String> rows = new ArrayList<>();
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    rows.add(resultSet.getString("seed_path") + "|" + resultSet.getString("target_ref"));
                }
            }
            return rows;
        }
    }

    @Test
    void remainsBoundedAndDeterministicWithHighStructuralTypeCardinality() throws Exception {
        SqliteDatabase database = new SqliteDatabase(new NexusPaths(tempDir.resolve("high-cardinality-home")));
        UUID projectId = UUID.randomUUID();
        try (Connection connection = database.openConnection()) {
            connection.setAutoCommit(false);
            insertProject(connection, projectId);
            long seed = insertFile(connection, projectId, "src/Seed.java");
            long target = insertFile(connection, projectId, "src/Target.java");
            long importer = insertFile(connection, projectId, "src/Importer.java");
            long unrelated = insertFile(connection, projectId, "src/StructuralNoise.java");

            insertType(connection, seed, "Seed", "demo.Seed");
            insertType(connection, target, "Target", "demo.Target");
            insertType(connection, target, "Inner", "demo.Target.Inner");
            insertType(connection, importer, "Importer", "demo.Importer");
            insertStructuralTypes(connection, unrelated, UNRELATED_STRUCTURAL_TYPES);

            insertImport(connection, projectId, seed, "src/Seed.java", "demo.Target.Inner.Deep");
            insertImport(connection, projectId, importer, "src/Importer.java", "demo.Seed");
            insertImport(connection, projectId, unrelated, "src/StructuralNoise.java", "noise.Type19999");
            connection.commit();
        }

        SqliteIndexRepository repository = new SqliteIndexRepository(database);
        Map<String, Set<String>> expected = Map.of(
                "src/Seed.java", Set.of("src/Target.java", "src/Importer.java"));

        for (int attempt = 0; attempt < 5; attempt++) {
            Map<String, Set<String>> projection =
                    repository.findGraphNeighbors(projectId, Set.of("src/Seed.java"), 2);
            assertEquals(expected, projection, "graph projection must be deterministic");
            long materializedEdges = projection.values().stream().mapToLong(Set::size).sum();
            assertTrue(materializedEdges <= 2, "graph projection must stay within the global edge budget");
        }
    }

    private static void insertProject(Connection connection, UUID projectId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO projects(id, name, root_path, source_type, last_indexed_at, index_status)
                VALUES (?, 'graph-test', ?, 'LOCAL', NULL, 'READY')
                """)) {
            statement.setString(1, projectId.toString());
            statement.setString(2, "/graph-test/" + projectId);
            statement.executeUpdate();
        }
    }

    private static long insertFile(Connection connection, UUID projectId, String relativePath) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO indexed_files(
                    project_id, relative_path, language, size_bytes,
                    content_hash, modified_at, estimated_tokens, category)
                VALUES (?, ?, 'java', 1, ?, '2026-08-08T00:00:00Z', 1, 'SOURCE')
                """)) {
            statement.setString(1, projectId.toString());
            statement.setString(2, relativePath);
            statement.setString(3, "hash-" + relativePath);
            statement.executeUpdate();
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT id FROM indexed_files WHERE project_id = ? AND relative_path = ?
                """)) {
            statement.setString(1, projectId.toString());
            statement.setString(2, relativePath);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    throw new SQLException("missing inserted file " + relativePath);
                }
                return resultSet.getLong(1);
            }
        }
    }

    private static void insertType(Connection connection, long fileId, String name, String qualifiedName)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO symbols(
                    file_id, kind, name, qualified_name, signature,
                    start_line, end_line, source_provider)
                VALUES (?, 'CLASS', ?, ?, ?, 1, 2, 'embedded')
                """)) {
            statement.setLong(1, fileId);
            statement.setString(2, name);
            statement.setString(3, qualifiedName);
            statement.setString(4, "class " + name);
            statement.executeUpdate();
        }
    }

    private static void insertStructuralTypes(Connection connection, long fileId, int count) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO symbols(
                    file_id, kind, name, qualified_name, signature,
                    start_line, end_line, source_provider)
                VALUES (?, 'CLASS', ?, ?, ?, ?, ?, 'embedded')
                """)) {
            for (int index = 0; index < count; index++) {
                String name = "Type" + index;
                statement.setLong(1, fileId);
                statement.setString(2, name);
                statement.setString(3, "noise." + name);
                statement.setString(4, "class " + name);
                statement.setInt(5, index + 1);
                statement.setInt(6, index + 1);
                statement.addBatch();
                if ((index + 1) % 1_000 == 0) {
                    statement.executeBatch();
                }
            }
            statement.executeBatch();
        }
    }

    private static void insertImport(
            Connection connection,
            UUID projectId,
            long fileId,
            String sourcePath,
            String targetRef) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO symbol_relations(
                    project_id, file_id, kind, source_ref, target_ref, confidence, source_provider)
                VALUES (?, ?, 'IMPORTS', ?, ?, 1.0, 'embedded')
                """)) {
            statement.setString(1, projectId.toString());
            statement.setLong(2, fileId);
            statement.setString(3, sourcePath);
            statement.setString(4, targetRef);
            statement.executeUpdate();
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        SqliteDatabase database = new SqliteDatabase(new NexusPaths(tempDir.resolve("structural-home")));
        structuralConnection = database.openConnection();
        structuralRepository = new SqliteIndexRepository(database);
        structuralProjectId = project();
        file(structuralProjectId, CONTRACT);
        file(structuralProjectId, STRIPE);
        file(structuralProjectId, CALLER);
        file(structuralProjectId, WRITER);
        symbol(structuralProjectId, CONTRACT, "INTERFACE", CONTRACT_TYPE);
        symbol(structuralProjectId, STRIPE, CLASS, STRIPE_TYPE);
        symbol(structuralProjectId, WRITER, CLASS, WRITER_TYPE);
    }

    @AfterEach
    void tearDown() throws SQLException {
        structuralConnection.close();
    }

    @Test
    void anImplementationIsLinkedToItsContractInBothDirections() throws SQLException {
        relation(structuralProjectId, STRIPE, RelationKind.IMPLEMENTS, STRIPE_TYPE, CONTRACT_TYPE);

        assertEquals(Map.of(CONTRACT, Set.of(STRIPE)), neighbors(10, CONTRACT));
        assertEquals(Map.of(STRIPE, Set.of(CONTRACT)), neighbors(10, STRIPE));
    }

    @Test
    void aSubclassIsLinkedToItsSuperclassInBothDirections() throws SQLException {
        relation(structuralProjectId, WRITER, RelationKind.EXTENDS, WRITER_TYPE, STRIPE_TYPE);

        assertEquals(Map.of(STRIPE, Set.of(WRITER)), neighbors(10, STRIPE));
        assertEquals(Map.of(WRITER, Set.of(STRIPE)), neighbors(10, WRITER));
    }

    @Test
    void aCallIsLinkedToTheFileThatDefinesTheMethodInBothDirections() throws SQLException {
        // Une fonction hors de tout type : seule l'égalité avec le symbole la résout.
        symbol(structuralProjectId, WRITER, METHOD, "billing::write");
        relation(structuralProjectId, CALLER, RelationKind.CALLS, CALLER_METHOD, "billing::write");

        assertEquals(Map.of(CALLER, Set.of(WRITER)), neighbors(10, CALLER));
        assertEquals(Map.of(WRITER, Set.of(CALLER)), neighbors(10, WRITER));
    }

    @Test
    void aCallToAMethodThatIsNotIndexedFallsBackToItsOwnerType() throws SQLException {
        relation(structuralProjectId, CALLER, RelationKind.CALLS, CALLER_METHOD, WRITER_TYPE + "#write(java.util.List)");
        relation(structuralProjectId, STRIPE, RelationKind.CALLS, STRIPE_TYPE, WRITER_TYPE + ".flush");

        assertEquals(Map.of(CALLER, Set.of(WRITER)), neighbors(10, CALLER));
        assertEquals(Map.of(STRIPE, Set.of(WRITER)), neighbors(10, STRIPE));
        assertEquals(Map.of(WRITER, Set.of(CALLER, STRIPE)), neighbors(10, WRITER));
    }

    @Test
    void theOwnerFallbackDoesNotApplyToASupertype() throws SQLException {
        relation(structuralProjectId, STRIPE, RelationKind.EXTENDS, STRIPE_TYPE, WRITER_TYPE + ".Missing");
        relation(structuralProjectId, STRIPE, RelationKind.IMPLEMENTS, STRIPE_TYPE, CONTRACT_TYPE);

        assertEquals(Map.of(STRIPE, Set.of(CONTRACT)), neighbors(10, STRIPE));
        assertEquals(Map.of(), neighbors(10, WRITER));
    }

    @Test
    void aNameThatOnlySharesAPrefixIsNotAMember() throws SQLException {
        relation(structuralProjectId, CALLER, RelationKind.CALLS, CALLER_METHOD, WRITER_TYPE + "Factory#create()");
        relation(structuralProjectId, STRIPE, RelationKind.CALLS, STRIPE_TYPE, WRITER_TYPE + "#write()");

        assertEquals(Map.of(WRITER, Set.of(STRIPE)), neighbors(10, WRITER));
        assertEquals(Map.of(), neighbors(10, CALLER));
    }

    @Test
    void aRelationInsideOneFileCreatesNoEdge() throws SQLException {
        symbol(structuralProjectId, STRIPE, CLASS, STRIPE_TYPE + ".Retry");
        relation(structuralProjectId, STRIPE, RelationKind.EXTENDS, STRIPE_TYPE + ".Retry", STRIPE_TYPE);
        relation(structuralProjectId, STRIPE, RelationKind.IMPLEMENTS, STRIPE_TYPE, CONTRACT_TYPE);

        assertEquals(Map.of(STRIPE, Set.of(CONTRACT)), neighbors(10, STRIPE));
    }

    @Test
    void aRelationInsideOneFileIgnoresAnotherDefinitionOfTheSameName() throws SQLException {
        // Le même type existe dans un autre module, dont le chemin trie avant.
        String copy = "other/StripeGateway.java";
        file(structuralProjectId, copy);
        symbol(structuralProjectId, copy, CLASS, STRIPE_TYPE);
        relation(structuralProjectId, STRIPE, RelationKind.EXTENDS, STRIPE_TYPE + ".Retry", STRIPE_TYPE);
        relation(structuralProjectId, WRITER, RelationKind.EXTENDS, WRITER_TYPE, STRIPE_TYPE);

        assertEquals(Map.of(copy, Set.of(WRITER)), neighbors(10, copy));
        assertEquals(Map.of(STRIPE, Set.of(WRITER)), neighbors(10, STRIPE));
    }

    @Test
    void anExternalSuperclassCreatesNoEdge() throws SQLException {
        relation(structuralProjectId, STRIPE, RelationKind.EXTENDS, STRIPE_TYPE, "java.util.ArrayList");
        relation(structuralProjectId, STRIPE, RelationKind.IMPLEMENTS, STRIPE_TYPE, CONTRACT_TYPE);

        assertEquals(Map.of(STRIPE, Set.of(CONTRACT)), neighbors(10, STRIPE));
    }

    @Test
    void externalRelationsDoNotConsumeTheBoundEvenAcrossPages() throws SQLException {
        // Plus de deux pages de 64 cibles externes, triées avant la cible du projet.
        for (int index = 0; index < 150; index++) {
            relation(structuralProjectId, STRIPE, RelationKind.IMPLEMENTS, STRIPE_TYPE,
                    String.format("aaa.External%03d", index));
        }
        relation(structuralProjectId, STRIPE, RelationKind.IMPLEMENTS, STRIPE_TYPE, CONTRACT_TYPE);

        assertEquals(Map.of(STRIPE, Set.of(CONTRACT)), neighbors(1, STRIPE));
    }

    @Test
    void theOtherRelationKindsCreateNoEdge() throws SQLException {
        for (RelationKind kind : List.of(RelationKind.REFERENCES, RelationKind.USES,
                RelationKind.TYPE_DEFINITION, RelationKind.DEFINITION_OF)) {
            relation(structuralProjectId, CALLER, kind, CALLER_METHOD, CONTRACT_TYPE);
        }
        relation(structuralProjectId, STRIPE, RelationKind.IMPLEMENTS, STRIPE_TYPE, CONTRACT_TYPE);

        assertEquals(Map.of(CONTRACT, Set.of(STRIPE)), neighbors(10, CONTRACT));
        assertEquals(Map.of(), neighbors(10, CALLER));
    }

    @Test
    void theBoundIsReachedExactlyThenKeepsTheImportFirst() throws SQLException {
        // L'import trie après les cibles structurelles : seule la priorité des imports le retient.
        String imported = "src/Zebra.java";
        file(structuralProjectId, imported);
        symbol(structuralProjectId, imported, CLASS, "zoo.Zebra");
        relation(structuralProjectId, STRIPE, RelationKind.IMPORTS, STRIPE, "zoo.Zebra");
        relation(structuralProjectId, STRIPE, RelationKind.EXTENDS, STRIPE_TYPE, WRITER_TYPE);
        relation(structuralProjectId, STRIPE, RelationKind.IMPLEMENTS, STRIPE_TYPE, CONTRACT_TYPE);

        assertEquals(Map.of(STRIPE, Set.of(imported, WRITER, CONTRACT)), neighbors(3, STRIPE));
        assertEquals(Map.of(STRIPE, Set.of(imported, WRITER)), neighbors(2, STRIPE));
    }

    @Test
    void outgoingEdgesAreServedBeforeIncomingOnes() throws SQLException {
        relation(structuralProjectId, STRIPE, RelationKind.IMPLEMENTS, STRIPE_TYPE, CONTRACT_TYPE);
        relation(structuralProjectId, CALLER, RelationKind.CALLS, CALLER_METHOD, STRIPE_TYPE + "#charge()");

        assertEquals(Map.of(STRIPE, Set.of(CONTRACT)), neighbors(1, STRIPE));
        assertEquals(Map.of(STRIPE, Set.of(CONTRACT, CALLER)), neighbors(2, STRIPE));
    }

    @Test
    void anEdgeAlreadyFoundedByAnImportDoesNotHideTheNextOnes() throws SQLException {
        // 70 fichiers importent et implémentent le contrat : les arêtes déjà connues ne prennent pas la place de la nouvelle.
        for (int index = 0; index < 70; index++) {
            String path = String.format("src/Known%02d.java", index);
            file(structuralProjectId, path);
            relation(structuralProjectId, path, RelationKind.IMPORTS, path, CONTRACT_TYPE);
            relation(structuralProjectId, path, RelationKind.IMPLEMENTS, "pay.Known" + index, CONTRACT_TYPE);
        }
        relation(structuralProjectId, STRIPE, RelationKind.IMPLEMENTS, STRIPE_TYPE, CONTRACT_TYPE);

        Set<String> found = neighbors(71, CONTRACT).get(CONTRACT);

        assertEquals(71, found.size());
        assertEquals(Set.of(STRIPE), Set.copyOf(found.stream().filter(STRIPE::equals).toList()));
    }

    @Test
    void severalRelationsBetweenTwoFilesCountAsOneEdge() throws SQLException {
        relation(structuralProjectId, STRIPE, RelationKind.IMPORTS, STRIPE, CONTRACT_TYPE);
        relation(structuralProjectId, STRIPE, RelationKind.IMPLEMENTS, STRIPE_TYPE, CONTRACT_TYPE);
        relation(structuralProjectId, STRIPE, RelationKind.CALLS, STRIPE_TYPE, CONTRACT_TYPE + "#pay()");
        relation(structuralProjectId, STRIPE, RelationKind.EXTENDS, STRIPE_TYPE, WRITER_TYPE);

        assertEquals(Map.of(STRIPE, Set.of(CONTRACT, WRITER)), neighbors(2, STRIPE));
    }

    @Test
    void anotherProjectIsNeverRead() throws SQLException {
        UUID other = project();
        String foreign = "src/Foreign.java";
        file(other, foreign);
        symbol(other, foreign, CLASS, "pay.OnlyInTheOtherProject");
        relation(other, foreign, RelationKind.IMPLEMENTS, "pay.Foreign", CONTRACT_TYPE);
        relation(structuralProjectId, STRIPE, RelationKind.EXTENDS, STRIPE_TYPE, "pay.OnlyInTheOtherProject");
        relation(structuralProjectId, STRIPE, RelationKind.IMPLEMENTS, STRIPE_TYPE, CONTRACT_TYPE);

        assertEquals(Map.of(CONTRACT, Set.of(STRIPE)), neighbors(10, CONTRACT));
        assertEquals(Map.of(STRIPE, Set.of(CONTRACT)), neighbors(10, STRIPE));
    }

    @Test
    void theSameNeighborhoodIsProjectedTwice() throws SQLException {
        relation(structuralProjectId, STRIPE, RelationKind.IMPLEMENTS, STRIPE_TYPE, CONTRACT_TYPE);
        relation(structuralProjectId, CALLER, RelationKind.CALLS, CALLER_METHOD, WRITER_TYPE + "#write()");
        relation(structuralProjectId, CALLER, RelationKind.CALLS, CALLER_METHOD, CONTRACT_TYPE + "#pay()");

        Map<String, Set<String>> first = neighbors(2, STRIPE, CALLER);

        // Sources triées, puis cibles triées : pay.InvoiceWriter passe avant pay.PaymentGateway.
        assertEquals(Map.of(CALLER, Set.of(WRITER, CONTRACT)), first);
        assertEquals(first, neighbors(2, CALLER, STRIPE));
    }

    @ParameterizedTest
    @ValueSource(strings = {STRIPE, CONTRACT})
    void theWorkStaysProportionalWithManyHomonyms(String requested) throws SQLException {
        // N relations vers un nom que N symboles du contrat partagent : le produit donnerait N * N lectures.
        addHomonymousSupertypes(0, 400);
        long small = virtualMachineSteps(2, requested);
        addHomonymousSupertypes(400, 800);
        long doubled = virtualMachineSteps(2, requested);

        assertTrue(doubled < 3 * small, requested + " : " + small + " puis " + doubled);
    }

    @Test
    void theWorkStaysProportionalWithManyRequestedImplementations() throws SQLException {
        // Chaque implémentation appelle dix membres définis par la suivante : une exclusion relue par relation
        // coûterait le carré du nombre de fichiers demandés.
        addImplementations(0, 100);
        long small = virtualMachineSteps(2_000, contractAndImplementations(100));
        addImplementations(100, 200);
        long doubled = virtualMachineSteps(2_000, contractAndImplementations(200));

        assertTrue(doubled < 3 * small, small + " puis " + doubled);
        assertEquals(200, neighbors(2_000, contractAndImplementations(200)).get(CONTRACT).size());
    }

    @Test
    void aCallerThatDefinesTheNameItselfIsLinkedOnlyByItsOtherCalls() throws SQLException {
        String shared = "pay.Shared#run()";
        symbol(structuralProjectId, WRITER, METHOD, shared);
        symbol(structuralProjectId, CALLER, METHOD, shared);
        relation(structuralProjectId, CALLER, RelationKind.CALLS, CALLER_METHOD, shared);
        assertEquals(Map.of(), neighbors(10, WRITER));

        symbol(structuralProjectId, WRITER, METHOD, "pay.OnlyInTheWriter#run()");
        relation(structuralProjectId, CALLER, RelationKind.CALLS, CALLER_METHOD, "pay.OnlyInTheWriter#run()");
        assertEquals(Map.of(WRITER, Set.of(CALLER)), neighbors(10, WRITER));
    }

    @Test
    void callsThatRepeatAnImportAreReadOnce() throws SQLException {
        // Aucun de ces appels ne donne d'arête nouvelle : la borne n'arrête pas la lecture.
        relation(structuralProjectId, CALLER, RelationKind.IMPORTS, CALLER, WRITER_TYPE);
        addCallsToTheWriter(0, 4_000);
        long small = virtualMachineSteps(2, CALLER);
        addCallsToTheWriter(4_000, 8_000);
        long doubled = virtualMachineSteps(2, CALLER);

        assertTrue(doubled < 3 * small, small + " puis " + doubled);
        assertEquals(Map.of(CALLER, Set.of(WRITER)), neighbors(2, CALLER));
    }

    @Test
    void aNewEdgeIsFoundAfterSeveralPagesOfKnownOnes() throws SQLException {
        relation(structuralProjectId, CALLER, RelationKind.IMPORTS, CALLER, WRITER_TYPE);
        addCallsToTheWriter(0, 4_000);
        relation(structuralProjectId, CALLER, RelationKind.CALLS, CALLER_METHOD, CONTRACT_TYPE + "#pay()");

        assertEquals(Map.of(CALLER, Set.of(WRITER, CONTRACT)), neighbors(2, CALLER));
    }

    private void addHomonymousSupertypes(int from, int until) throws SQLException {
        structuralConnection.setAutoCommit(false);
        for (int index = from; index < until; index++) {
            symbol(structuralProjectId, CONTRACT, CLASS, "pay.Homonym");
            relation(structuralProjectId, STRIPE, RelationKind.EXTENDS, "pay.Child" + index, "pay.Homonym");
        }
        structuralConnection.setAutoCommit(true);
    }

    private void addImplementations(int from, int until) throws SQLException {
        structuralConnection.setAutoCommit(false);
        for (int index = from; index < until; index++) {
            String path = implementation(index);
            file(structuralProjectId, path);
            relation(structuralProjectId, path, RelationKind.IMPLEMENTS, "pay.Impl" + index, CONTRACT_TYPE);
            for (int member = 0; member < 10; member++) {
                symbol(structuralProjectId, path, METHOD, "pay.Impl" + index + "#run" + member + "()");
                relation(structuralProjectId, path, RelationKind.CALLS, "pay.Impl" + index,
                        "pay.Impl" + (index + 1) + "#run" + member + "()");
            }
        }
        structuralConnection.setAutoCommit(true);
    }

    private static String[] contractAndImplementations(int count) {
        return Stream.concat(Stream.of(CONTRACT),
                IntStream.range(0, count).mapToObj(SqliteGraphNeighborhoodProjectionTest::implementation))
                .toArray(String[]::new);
    }

    private static String implementation(int index) {
        return "src/Impl%04d.java".formatted(index);
    }

    private void addCallsToTheWriter(int from, int until) throws SQLException {
        structuralConnection.setAutoCommit(false);
        for (int index = from; index < until; index++) {
            relation(structuralProjectId, CALLER, RelationKind.CALLS, CALLER_METHOD,
                    WRITER_TYPE + "#write" + index + "()");
        }
        structuralConnection.setAutoCommit(true);
    }

    private long virtualMachineSteps(int maxEdges, String... paths) throws SQLException {
        return SqliteVirtualMachineSteps.count(structuralConnection, () -> SqliteGraphQueries.projectNeighbors(
                structuralConnection, structuralProjectId, Set.of(paths), maxEdges));
    }

    private Map<String, Set<String>> neighbors(int maxEdges, String... paths) {
        return structuralRepository.findGraphNeighbors(structuralProjectId, Set.of(paths), maxEdges);
    }

    private UUID project() throws SQLException {
        UUID id = UUID.randomUUID();
        update("""
                INSERT INTO projects(id, name, root_path, source_type, last_indexed_at, index_status)
                VALUES (?, 'structural-test', ?, 'LOCAL', NULL, 'READY')
                """, id.toString(), "/structural-test/" + id);
        return id;
    }

    private void file(UUID project, String path) throws SQLException {
        update("""
                INSERT INTO indexed_files(
                    project_id, relative_path, language, size_bytes,
                    content_hash, modified_at, estimated_tokens, category)
                VALUES (?, ?, 'java', 1, 'hash', '2026-12-25T00:00:00Z', 1, 'SOURCE')
                """, project.toString(), path);
    }

    private void symbol(UUID project, String path, String kind, String qualifiedName) throws SQLException {
        update("""
                INSERT INTO symbols(
                    file_id, kind, name, qualified_name, signature,
                    start_line, end_line, source_provider)
                VALUES (?, ?, ?, ?, '', 1, 2, 'jdtls')
                """, fileId(project, path), kind, qualifiedName, qualifiedName);
    }

    private void relation(UUID project, String path, RelationKind kind, String source, String target)
            throws SQLException {
        update("""
                INSERT INTO symbol_relations(
                    project_id, file_id, kind, source_ref, target_ref, confidence, source_provider)
                VALUES (?, ?, ?, ?, ?, 1.0, 'jdtls')
                """, project.toString(), fileId(project, path), kind.name(), source, target);
    }

    private long fileId(UUID project, String path) throws SQLException {
        try (PreparedStatement statement = structuralConnection.prepareStatement(
                "SELECT id FROM indexed_files WHERE project_id = ? AND relative_path = ?")) {
            statement.setString(1, project.toString());
            statement.setString(2, path);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    throw new SQLException("fichier absent : " + path);
                }
                return rows.getLong(1);
            }
        }
    }

    private void update(String sql, Object... parameters) throws SQLException {
        try (PreparedStatement statement = structuralConnection.prepareStatement(sql)) {
            for (int index = 0; index < parameters.length; index++) {
                statement.setObject(index + 1, parameters[index]);
            }
            statement.executeUpdate();
        }
    }
}
