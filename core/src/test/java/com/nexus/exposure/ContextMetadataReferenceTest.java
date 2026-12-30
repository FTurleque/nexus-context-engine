package com.nexus.exposure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.context.ContextBundle;
import com.nexus.context.ContextMaterializationBudget;
import com.nexus.context.ContextMaterializationLimits;
import com.nexus.context.ContextMetadata;
import com.nexus.context.ContextMetadata.CandidateCounts;
import com.nexus.context.ContextMetadata.GitUsage;
import com.nexus.context.ContextMetadata.InstructionUsage;
import com.nexus.context.ContextMetadata.SelectionTotals;
import com.nexus.context.ContextMetadata.SkillUsage;
import com.nexus.context.ContextWork;
import com.nexus.context.FederatedContextBundle;
import com.nexus.context.FederatedContextMetadata;
import com.nexus.context.FederatedContextMetadata.ProjectBudgets;
import com.nexus.context.FederatedContextMetadata.RefillTotals;
import com.nexus.context.model.GitCacheStatistics;
import com.nexus.context.source.ContextDiscoveryBudget;
import com.nexus.context.source.ContextDiscoveryLimits;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * JSON public des métadonnées de contexte, comparé octet pour octet à une référence enregistrée avant leur
 * typage. Chaque compteur a une valeur différente : deux valeurs interverties changent le JSON. Une référence de
 * {@code exposure/} ne se régénère pas : une différence est un changement du contrat public.
 */
class ContextMetadataReferenceTest {

    private static final String QUERY = "requête du client";
    private static final String FIRST = "00000000-0000-0000-0000-00000000000a";
    private static final String SECOND = "00000000-0000-0000-0000-00000000000b";
    private static final String THIRD = "00000000-0000-0000-0000-00000000000c";

    @TempDir
    Path root;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aSimpleContextKeepsItsReferenceJson(boolean gitCache) throws IOException {
        var bundle = new ContextBundle(List.of(), 901, 0, List.of(), simple(gitCache));

        assertReference(gitCache ? "context-with-git-cache.json" : "context.json",
                PublicOutputProjection.context(project(), QUERY, gitCache, 0, bundle));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aFederatedContextKeepsItsReferenceJson(boolean gitCache) throws IOException {
        var bundle = new FederatedContextBundle(List.of(), 902, 0, List.of(), federated(gitCache));

        assertReference(gitCache ? "federated-context-with-git-cache.json" : "federated-context.json",
                PublicOutputProjection.federatedContext(List.of(project()), QUERY, gitCache, 0, bundle));
    }

    private static ContextMetadata simple(boolean gitCache) {
        return new ContextMetadata(
                QUERY,
                "estimateur",
                new CandidateCounts(201, 202, 203L, 204, 205, 206, 207),
                new InstructionUsage(List.of("instruction-provider-b", "instruction-provider-a"), 208,
                        List.of("instruction-dupliquee"), 209, 210, 211),
                new SkillUsage(List.of("skill-provider"), 212, List.of("skill-duplique"), List.of("diagnostic-skill"),
                        List.of("skill-reconnu"), List.of("skill-active"), 213, 214, 215, 216,
                        List.of("skills/retenu/SKILL.md"), true),
                new GitUsage("git-provider", true, false, List.of("diagnostic-git"), 217, 218, 219, 220, 221, 222,
                        cache(gitCache)),
                new SelectionTotals(223, 224, 225, 226, 227, 0.228d),
                work(),
                new TreeMap<>(Map.of("outil-b", List.of("b/2.md", "b/1.md"), "outil-a", List.of("a/1.md"))),
                List.of("diagnostic-lecture-2", "diagnostic-lecture-1"));
    }

    private static FederatedContextMetadata federated(boolean gitCache) {
        return new FederatedContextMetadata(
                List.of(SECOND, FIRST, THIRD),
                new ProjectBudgets(byProject(301, 302), byProject(303, 304), 305, byProject(306, 307),
                        byProject(308, 309), byProject(310, 311), byProject(312, 313)),
                new RefillTotals(314, 315, 316),
                List.of("projet-b", "projet-a"),
                317,
                "politique-de-fusion",
                "portee-native",
                work(),
                cache(gitCache));
    }

    private static SortedMap<String, Integer> byProject(int first, int second) {
        return new TreeMap<>(Map.of(FIRST, first, SECOND, second));
    }

    private static ContextWork work() {
        return new ContextWork(
                new ContextDiscoveryLimits(401, 402, 403L, 404L),
                new ContextDiscoveryBudget.Snapshot(405, 406, 407L, 408L),
                new ContextMaterializationLimits(409L, 410, 411L),
                new ContextMaterializationBudget.Snapshot(412, 413L, 414L, 415, 416L, 417L));
    }

    private static GitCacheStatistics cache(boolean present) {
        return present ? new GitCacheStatistics(501, 502, 505, 503, 504) : null;
    }

    private ProjectDescriptor project() {
        return new ProjectDescriptor(UUID.fromString(FIRST), "reference", root,
                ProjectSourceType.LOCAL, Set.of("java"), Set.of(), null, IndexStatus.READY);
    }

    private static void assertReference(String name, Object output) throws IOException {
        try (InputStream reference = ContextMetadataReferenceTest.class.getResourceAsStream("/exposure/" + name)) {
            assertNotNull(reference, name);
            // La fin de ligne finale du fichier dépend de la copie de travail Git, pas du JSON.
            assertEquals(new String(reference.readAllBytes(), StandardCharsets.UTF_8).stripTrailing(),
                    new ObjectMapper().writeValueAsString(output));
        }
    }
}
