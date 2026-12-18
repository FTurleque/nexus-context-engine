package com.nexus.exposure;

import com.nexus.application.NexusApplication;
import com.nexus.config.NexusPaths;
import com.nexus.project.ProjectDescriptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Garde de dérive du contrat typé des métadonnées de contexte (AUD-QUA-04) : les clés réellement
 * produites par le cœur et les composantes des records publics sont les mêmes, dans les deux sens.
 * Un producteur qui renomme, ajoute ou retire une clé sans changer le record fait échouer ce test.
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
    void theKeysProducedForASimpleContextAreTheComponentsOfTheStandardRecord() {
        Map<String, Object> produced = application.context(first.id(), QUERY, 400, Set.of(), Map.of(), false)
                .bundle().metadata();

        assertEquals(
                new TreeSet<>(PublicOutputSchema.keys(PublicOutput.StandardContextMetadata.class)),
                new TreeSet<>(produced.keySet()));
    }

    @Test
    void theKeysProducedUnderExplainAreTheStandardOnesPlusTheOptionalGitContextCache() {
        Map<String, Object> produced = application.context(first.id(), QUERY, 400, Set.of(), Map.of(), true)
                .bundle().metadata();

        Set<String> expected = new TreeSet<>(PublicOutputSchema.keys(PublicOutput.StandardContextMetadata.class));
        Set<String> actual = new TreeSet<>(produced.keySet());
        actual.remove(ContextMetadataProjection.GIT_CONTEXT_CACHE);
        assertEquals(expected, actual);
        assertTrue(PublicOutputSchema.keys(PublicOutput.ExplainedContextMetadata.class)
                .containsAll(produced.keySet()));
    }

    @Test
    void theKeysProducedForAFederatedContextAreTheComponentsOfTheStandardRecord() {
        Map<String, Object> produced = application.contextAcrossProjects(
                List.of(first.id(), second.id()), QUERY, 400, Set.of(), Map.of(), false).bundle().metadata();

        assertEquals(
                new TreeSet<>(PublicOutputSchema.keys(PublicOutput.StandardFederatedContextMetadata.class)),
                new TreeSet<>(produced.keySet()));
    }

    @Test
    void theKeysProducedUnderExplainForAFederatedContextAreCoveredByTheExplainedRecord() {
        Map<String, Object> produced = application.contextAcrossProjects(
                List.of(first.id(), second.id()), QUERY, 400, Set.of(), Map.of(), true).bundle().metadata();

        Set<String> actual = new TreeSet<>(produced.keySet());
        actual.remove(ContextMetadataProjection.GIT_CONTEXT_CACHE);
        assertEquals(new TreeSet<>(PublicOutputSchema.keys(PublicOutput.StandardFederatedContextMetadata.class)), actual);
    }

    @Test
    void theProjectionOfARealContextKeepsEveryProducedValue() {
        var operation = application.context(first.id(), QUERY, 400, Set.of(), Map.of(), false);

        PublicOutput.StandardContextMetadata typed = (PublicOutput.StandardContextMetadata)
                PublicOutputProjection.context(first, QUERY, false, 0, operation.bundle()).metadata();

        assertEquals(QUERY, typed.query());
        assertEquals(((Number) operation.bundle().metadata().get("rankedCandidates")).intValue(), typed.rankedCandidates());
        assertEquals(operation.bundle().items().size(), typed.selectedItems());
        assertEquals(false, typed.skillsExecuted());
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
