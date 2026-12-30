package com.nexus.context.source;

import com.nexus.context.source.instruction.AgentsMdInstructionProvider;
import com.nexus.context.source.instruction.CopilotInstructionProvider;
import com.nexus.context.source.skill.AiSkillsRegistryProvider;
import com.nexus.context.source.skill.LocalAgentSkillsProvider;
import com.nexus.context.source.skill.SkillProviderResult;
import com.nexus.context.source.skill.SkillSourceProvider;
import com.nexus.context.source.skill.SkillSourceQuery;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import com.nexus.testsupport.WindowsJunctions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Une jonction refusée ou sans cible n'écarte qu'elle de la découverte native, avec un diagnostic. */
@EnabledOnOs(OS.WINDOWS)
class JunctionDiscoveryTest {

    private static final String OUTSIDE = "répertoire hors du projet ou déjà parcouru";
    private static final String DANGLING = "jonction sans répertoire cible accessible";

    private static final String SKILL = "---\nname: revue\ndescription: Relire un changement\n---\n";

    @TempDir
    Path temporaryDirectory;

    private final List<Path> junctions = new ArrayList<>();
    private final ContextDiscoveryBudget budget = ContextDiscoveryLimits.defaults().newBudget();
    private Path root;
    private ProjectDescriptor project;

    @BeforeEach
    void createProject() throws IOException {
        root = Files.createDirectories(temporaryDirectory.resolve("project")).toRealPath();
        project = new ProjectDescriptor(UUID.randomUUID(), "junctions", root, ProjectSourceType.LOCAL,
                Set.of(), Set.of(), null, IndexStatus.NOT_INDEXED);
    }

    /** Avant le nettoyage du dossier temporaire, qui parcourrait les jonctions. */
    @AfterEach
    void removeJunctions() throws IOException {
        for (Path junction : junctions) {
            Files.delete(junction);
        }
    }

    @Test
    void theInstructionsBesideARefusedJunctionAreFound() throws Exception {
        write("AGENTS.md", "# Consignes\n");
        outside("docs/externe");
        dangling("docs/morte");
        dangling("node_modules");

        assertEquals(1, new AgentsMdInstructionProvider().discover(query()).size());

        assertEquals(List.of(refusal(DANGLING, "docs/morte"), refusal(OUTSIDE, "docs/externe")),
                budget.drainRefusals());
    }

    @Test
    void aRefusedInstructionDirectoryIsReported() throws Exception {
        outside(".github/instructions");

        assertEquals(List.of(), new CopilotInstructionProvider().discover(query()));

        assertEquals(List.of(refusal(OUTSIDE, ".github/instructions")), budget.drainRefusals());
    }

    @Test
    void aRefusedParentIsReportedOnceForAllItsDirectories() throws Exception {
        for (String path : List.of("instructions", "skills")) {
            Files.createDirectories(temporaryDirectory.resolve("outside").resolve(path));
        }
        outside(".github");
        outside(".agents");
        outside(".nexus/registry");

        assertEquals(List.of(), new CopilotInstructionProvider().discover(query()));
        discover(new LocalAgentSkillsProvider());
        discover(new AiSkillsRegistryProvider());

        assertEquals(List.of(refusal(OUTSIDE, ".agents"), refusal(OUTSIDE, ".github"),
                refusal(OUTSIDE, ".nexus/registry")), budget.drainRefusals());
    }

    @Test
    void anIgnoredInstructionOrSkillDirectoryIsNotReported() throws Exception {
        write(".nexusignore", ".github/instructions/\n.claude/\n");
        outside(".github/instructions");
        outside(".claude/skills");

        new CopilotInstructionProvider().discover(query());
        new AgentsMdInstructionProvider().discover(query());
        SkillProviderResult result = discover(new LocalAgentSkillsProvider());

        assertEquals(List.of(), result.diagnostics());
        assertEquals(List.of(), budget.drainRefusals());
    }

    @Test
    void aJunctionToAnAncestorIsNotFollowed() throws Exception {
        write(".nexus/registry/skills/revue/SKILL.md", SKILL);
        write(".agents/skills/revue/SKILL.md", SKILL);
        write(".claude/agents/relecteur.md", "# Relecteur\n");
        junction(".nexus/registry/skills/boucle", root.resolve(".nexus/registry"));
        junction(".agents/skills/revue/boucle", root.resolve(".agents/skills"));
        junction(".claude/agents/boucle", root);

        assertEquals(1, discover(new AiSkillsRegistryProvider()).skills().size());
        assertEquals(1, discover(new LocalAgentSkillsProvider()).skills().size());
        new AgentsMdInstructionProvider().discover(query());
        assertEquals(List.of(".claude/agents/relecteur.md"),
                new NativeProjectCustomizationDetector().detect(project, budget).get("agentProfiles"));

        assertEquals(List.of(refusal(OUTSIDE, ".agents/skills/revue/boucle"), refusal(OUTSIDE, ".claude/agents/boucle"),
                refusal(OUTSIDE, ".nexus/registry/skills/boucle")), budget.drainRefusals());
    }

    /** Une jonction interne reste suivie : son contenu appartient au projet. */
    @Test
    void aJunctionInsideTheProjectIsFollowed() throws Exception {
        write("commun/revue/SKILL.md", SKILL);
        junction(".nexus/registry/skills/lien", root.resolve("commun"));

        assertEquals(1, discover(new AiSkillsRegistryProvider()).skills().size());
        assertEquals(List.of(), budget.drainRefusals());
    }

    @Test
    void theSkillsBesideARefusedJunctionAreFoundAndEachRefusalIsReportedOnce() throws Exception {
        write(".agents/skills/revue/SKILL.md", SKILL);
        outside(".agents/skills/revue/externe");
        dangling(".agents/skills/revue/morte");

        outside(".claude/skills");

        SkillProviderResult result = discover(new LocalAgentSkillsProvider());
        // Même budget que dans un contexte : les instructions parcourent aussi les dossiers de skills.
        new AgentsMdInstructionProvider().discover(query());

        assertEquals(1, result.skills().size());
        assertEquals(List.of(), result.diagnostics());
        assertEquals(List.of(refusal(DANGLING, ".agents/skills/revue/morte"),
                refusal(OUTSIDE, ".agents/skills/revue/externe"),
                refusal(OUTSIDE, ".claude/skills")), budget.drainRefusals());
    }

    @Test
    void theRegistryAndTheCustomizationsSkipARefusedJunction() throws Exception {
        write(".nexus/registry/skills/revue/SKILL.md", SKILL);
        write(".claude/agents/relecteur.md", "# Relecteur\n");
        dangling(".nexus/registry/skills/morte");
        dangling(".claude/agents/morte");
        outside(".nexus/registry/skills/externe");
        outside(".claude/agents/externe");
        Files.writeString(temporaryDirectory.resolve("outside/x.md"), "FAKE");

        SkillProviderResult result = discover(new AiSkillsRegistryProvider());

        assertEquals(1, result.skills().size());
        assertEquals(List.of(), result.diagnostics());
        assertEquals(List.of(".claude/agents/relecteur.md"),
                new NativeProjectCustomizationDetector().detect(project, budget).get("agentProfiles"));
        assertEquals(List.of(refusal(DANGLING, ".claude/agents/morte"),
                refusal(DANGLING, ".nexus/registry/skills/morte"),
                refusal(OUTSIDE, ".claude/agents/externe"),
                refusal(OUTSIDE, ".nexus/registry/skills/externe")), budget.drainRefusals());
    }

    private static String refusal(String reason, String path) {
        return "CONTEXT_READ_REFUSED: Source native exclue : " + reason + " : " + path
                + " (UnsafeProjectPathException)";
    }

    private SkillProviderResult discover(SkillSourceProvider provider) throws IOException {
        return provider.discover(new SkillSourceQuery(project, true, budget));
    }

    private ContextSourceQuery query() {
        return new ContextSourceQuery(project, "q", List.of(), true, budget);
    }

    private void write(String path, String content) throws IOException {
        Files.createDirectories(root.resolve(path).getParent());
        Files.writeString(root.resolve(path), content);
    }

    private void outside(String path) throws IOException {
        junction(path, Files.createDirectories(temporaryDirectory.resolve("outside")));
    }

    private void dangling(String path) throws IOException {
        Path target = Files.createDirectories(temporaryDirectory.resolve("gone"));
        junction(path, target);
        Files.delete(target);
    }

    private void junction(String path, Path target) throws IOException {
        Path junction = root.resolve(path);
        Files.createDirectories(junction.getParent());
        WindowsJunctions.create(junction, target);
        junctions.add(junction);
    }
}
