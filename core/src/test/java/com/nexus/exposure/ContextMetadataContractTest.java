package com.nexus.exposure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import com.nexus.context.ContextMetadata;
import com.nexus.project.ProjectDescriptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contrat typé des métadonnées de contexte (AUD-QUA-04), sur des contextes construits par le cœur : le JSON exposé a
 * les composantes des records publics, dans leur ordre, et leurs valeurs.
 */
class ContextMetadataContractTest {

    private static final String QUERY = "OrderService process order";

    @TempDir
    Path temporary;

    private NexusApplication application;
    private ProjectDescriptor first;
    private ProjectDescriptor second;

    @BeforeEach
    void indexTwoProjects() throws Exception {
        application = NexusApplication.create(new NexusPaths(temporary.resolve("home")));
        first = indexed("first");
        second = indexed("second");
    }

    @AfterEach
    void close() throws Exception {
        application.close();
    }

    @Test
    void aSimpleContextExposesTheComponentsOfTheStandardRecord() {
        assertEquals(PublicOutputSchema.keys(PublicOutput.StandardContextMetadata.class), exposed(false));
    }

    @Test
    void aRuntimeWithoutGitCacheExposesTheStandardComponentsUnderExplain() {
        assertEquals(PublicOutputSchema.keys(PublicOutput.StandardContextMetadata.class), exposed(true));
    }

    @Test
    void aFederatedContextExposesTheComponentsOfTheStandardRecord() {
        assertEquals(PublicOutputSchema.keys(PublicOutput.StandardFederatedContextMetadata.class), federated(false));
    }

    @Test
    void aRuntimeWithoutGitCacheExposesTheStandardFederatedComponentsUnderExplain() {
        assertEquals(PublicOutputSchema.keys(PublicOutput.StandardFederatedContextMetadata.class), federated(true));
    }

    @Test
    void theProjectionOfARealContextKeepsEveryProducedValue() {
        var operation = application.context(first.id(), QUERY, 400, Set.of(), Map.of(), false);
        ContextMetadata produced = operation.bundle().metadata();

        PublicOutput.StandardContextMetadata typed = (PublicOutput.StandardContextMetadata)
                PublicOutputProjection.context(first, QUERY, false, 0, operation.bundle()).metadata();

        assertEquals(QUERY, typed.query());
        assertTrue(typed.rankedCandidates() > 0);
        assertEquals(produced.candidates().ranked(), typed.rankedCandidates());
        assertEquals(operation.bundle().items().size(), typed.selectedItems());
        assertEquals(produced.selection().selectedEstimatedTokens(), typed.selectedEstimatedTokens());
        assertEquals(false, typed.skillsExecuted());
    }

    private List<String> exposed(boolean explain) {
        var operation = application.context(first.id(), QUERY, 400, Set.of(), Map.of(), explain);
        return keys(PublicOutputProjection.context(first, QUERY, explain, 0, operation.bundle()).metadata());
    }

    private List<String> federated(boolean explain) {
        var operation = application.contextAcrossProjects(
                List.of(first.id(), second.id()), QUERY, 400, Set.of(), Map.of(), explain);
        return keys(PublicOutputProjection.federatedContext(
                List.of(first, second), QUERY, explain, 0, operation.bundle()).metadata());
    }

    /** Clés du JSON sérialisé, dans leur ordre d'écriture. */
    private static List<String> keys(Object metadata) {
        List<String> keys = new ArrayList<>();
        new ObjectMapper().valueToTree(metadata).fieldNames().forEachRemaining(keys::add);
        return keys;
    }

    private ProjectDescriptor indexed(String name) throws Exception {
        Path root = Files.createDirectories(temporary.resolve(name).resolve("src/main/java/demo"));
        Files.writeString(root.resolve("OrderService.java"), """
                package demo;

                public class OrderService {
                    public String process(String order) {
                        return order;
                    }
                }
                """);
        ProjectDescriptor project = application.registerProject(temporary.resolve(name), name);
        application.index(project.id(), true, false);
        return application.getProject(project.id());
    }
}
