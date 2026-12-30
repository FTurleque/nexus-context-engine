package com.nexus.index;

import com.nexus.config.NexusPaths;
import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.index.service.ProjectIndexingService;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.ProjectRegistry;
import com.nexus.search.lucene.LuceneSearchIndex;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Héritage de l'analyseur embarqué vu par les consommateurs de relations : usages et graphe. */
class EmbeddedSupertypeRelationsTest {

    private static final String CONTRACT = "src/PaymentGateway.java";
    private static final String CONTRACT_TYPE = "pay.PaymentGateway";
    private static final String STRIPE = "src/StripeGateway.java";
    private static final String STRIPE_TYPE = "pay.StripeGateway";
    private static final String JDT = "jdtls";

    @TempDir
    Path tempDir;

    private SqliteIndexRepository repository;
    private ProjectIndexingService indexing;
    private UUID projectId;

    @BeforeEach
    void setUp() throws Exception {
        Path root = tempDir.resolve("project");
        Files.createDirectories(root.resolve("src"));
        Files.writeString(root.resolve(CONTRACT), "package pay;\ninterface PaymentGateway {}\n");
        Files.writeString(root.resolve(STRIPE), "package pay;\nclass StripeGateway implements PaymentGateway {}\n");
        NexusPaths paths = new NexusPaths(tempDir.resolve("home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        SqliteProjectRepository projects = new SqliteProjectRepository(database);
        repository = new SqliteIndexRepository(database);
        projectId = new ProjectRegistry(projects).register(root, "pay").id();
        indexing = ProjectIndexingServices.of(projects, repository, ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer()), new LuceneSearchIndex(paths));
        indexing.index(projectId);
    }

    @Test
    void usagesReturnTheSupertypeAndARebuildDoesNotDuplicateIt() throws IOException {
        SymbolRelation expected = new SymbolRelation(RelationKind.IMPLEMENTS, STRIPE_TYPE, CONTRACT_TYPE);
        assertEquals(List.of(expected), repository.searchRelations(projectId, "PaymentGateway", 10));

        indexing.rebuild(projectId);

        assertEquals(List.of(expected), repository.searchRelations(projectId, "PaymentGateway", 10));
    }

    /** Un nom de deux caractères se cherche par égalité : {@code Grid} et ses usages n'en font pas partie. */
    @Test
    void usagesOfATwoCharacterTypeAreFoundByItsExactName() throws IOException {
        Path root = tempDir.resolve("project");
        Files.writeString(root.resolve("src/Id.java"), "package pay;\ninterface Id {}\n");
        Files.writeString(root.resolve("src/Grid.java"), "package pay;\ninterface Grid {}\n");
        Files.writeString(root.resolve("src/OrderId.java"), "package pay;\nclass OrderId implements Id {}\n");
        Files.writeString(root.resolve("src/Cells.java"), "package pay;\nclass Cells implements Grid {}\n");
        indexing.index(projectId);

        assertEquals(List.of(new SymbolRelation(RelationKind.IMPLEMENTS, "pay.OrderId", "pay.Id")),
                repository.searchRelations(projectId, "id", 10));
    }

    @Test
    void theSameRelationFromAProviderKeepsItsProvenanceAndAddsNoEdge() {
        SymbolRelation provided = new SymbolRelation(
                RelationKind.IMPLEMENTS, STRIPE_TYPE, CONTRACT_TYPE, 1.0d, JDT);
        CodeIntelligenceSnapshot snapshot = new CodeIntelligenceSnapshot(
                JDT, List.of(), List.of(new IndexedRelation(STRIPE, provided)));

        repository.replaceExternalCodeIntelligence(projectId, snapshot);
        repository.replaceExternalCodeIntelligence(projectId, snapshot);

        // Une ligne par fournisseur, départagée par son nom ; la limite s'applique après ce tri.
        assertEquals(List.of("javaparser", JDT), providers(10));
        assertEquals(List.of("javaparser"), providers(1));
        assertEquals(Map.of(CONTRACT, Set.of(STRIPE)),
                repository.findGraphNeighbors(projectId, Set.of(CONTRACT), 10));
    }

    @Test
    void anOmittedSupertypeIsReportedAndTheProjectStaysIndexed() throws IOException {
        String oversized = "src/Oversized.java";
        Files.writeString(tempDir.resolve("project").resolve(oversized),
                "package pay;\nclass Oversized extends " + "B".repeat(20_000) + " implements PaymentGateway {}\n");

        IndexingReport report = indexing.index(projectId);

        List<IndexingDiagnostic> supertypeDiagnostics = report.diagnostics().stream()
                .filter(diagnostic -> diagnostic.code().equals("INDEX_SUPERTYPE_LIMIT"))
                .toList();
        assertEquals(1, supertypeDiagnostics.size(), report.diagnostics().toString());
        assertEquals(oversized, supertypeDiagnostics.getFirst().repositoryPath());
        assertFalse(supertypeDiagnostics.toString().contains(tempDir.toString()), supertypeDiagnostics.toString());
        assertEquals(Map.of(CONTRACT, Set.of(STRIPE, oversized)),
                repository.findGraphNeighbors(projectId, Set.of(CONTRACT), 10));
    }

    private List<String> providers(int limit) {
        return repository.searchRelations(projectId, CONTRACT_TYPE, limit).stream()
                .map(SymbolRelation::sourceProvider)
                .toList();
    }
}
