package com.nexus.context.source.skill;

import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import com.nexus.testsupport.SymbolicLinks;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiSkillsRegistryProviderTest {

    @TempDir
    Path temporaryDirectory;

    private Path projectRoot;

    @BeforeEach
    void createProjectRoot() throws IOException {
        projectRoot = Files.createDirectories(temporaryDirectory.resolve("project"));
    }

    @Test
    void discoversRegistryMetadataBeforeLoadingTheSelectedSkillBody() throws Exception {
        write(".nexus/registry/skills/shared/development/java-code-review/SKILL.md", """
                ---
                name: java-code-review
                displayName: Java Code Review
                description: Review Java code for defects, risks and maintainability issues.
                version: 1.0.0
                status: stable
                category: development
                compatibility:
                  - generic
                  - github-copilot
                  - claude-code
                license: MIT
                ---
                REGISTRY_SKILL_BODY_LOADED_ONLY_AFTER_SELECTION
                """);

        ProjectDescriptor project = project();
        SkillProviderResult providerResult = new AiSkillsRegistryProvider().discover(
                new SkillSourceQuery(project, true));

        SkillDescriptor registrySkill = providerResult.skills().stream()
                .filter(skill -> skill.provider().equals("ai-skills-registry"))
                .findFirst()
                .orElseThrow();

        assertEquals("java-code-review", registrySkill.name());
        assertEquals(60, registrySkill.priority());
        assertTrue(registrySkill.definitionPath().toString().replace('\\', '/')
                .startsWith(".nexus/registry/skills/"));
        assertFalse(registrySkill.toString().contains("REGISTRY_SKILL_BODY_LOADED_ONLY_AFTER_SELECTION"));

        SkillActivationResult activation = new SkillLoader().load(
                project,
                List.of(new SkillMatch(registrySkill, 0.9d, List.of("test selection"))));

        assertEquals(1, activation.skills().size());
        assertTrue(activation.skills().getFirst().content()
                .contains("REGISTRY_SKILL_BODY_LOADED_ONLY_AFTER_SELECTION"));
    }

    @Test
    void keepsProjectLocalSkillWhenRegistryContainsTheSameName() throws Exception {
        write(".agents/skills/java-code-review/SKILL.md", """
                ---
                name: java-code-review
                description: Project-specific Java review rules.
                ---
                LOCAL_BODY
                """);
        write(".nexus/registry/skills/shared/development/java-code-review/SKILL.md", """
                ---
                name: java-code-review
                description: Shared registry Java review rules.
                ---
                REGISTRY_BODY
                """);

        SkillDiscoveryResult result = new SkillDiscoveryService().discover(
                List.of(new LocalAgentSkillsProvider(), new AiSkillsRegistryProvider()),
                new SkillSourceQuery(project(), true));

        assertEquals(1, result.skills().size());
        assertEquals("local-agent-skills", result.skills().getFirst().provider());
        assertEquals(80, result.skills().getFirst().priority());
        assertTrue(result.deduplicatedSkills().stream()
                .anyMatch(message -> message.contains(".nexus/registry")));
    }

    @Test
    void rejectsAncestorSymlinkForRegistrySkillsRoot() throws Exception {
        Path outside = Files.createDirectories(temporaryDirectory.resolve("outside-registry"));
        Path outsideSkill = outside.resolve("shared/java/SKILL.md");
        Files.createDirectories(outsideSkill.getParent());
        Files.writeString(outsideSkill, """
                ---
                name: escaped
                description: Must never be discovered outside the project.
                ---
                OUTSIDE
                """);

        Path registry = Files.createDirectories(projectRoot.resolve(".nexus/registry"));
        SymbolicLinks.createOrSkip(registry.resolve("skills"), outside);

        SkillSourceQuery query = new SkillSourceQuery(project(), true);
        SkillProviderResult result = new AiSkillsRegistryProvider().discover(query);

        assertTrue(result.skills().isEmpty());
        assertEquals(1, query.discoveryBudget().drainRefusals().size());
    }

    @Test
    void rejectsFinalSkillDefinitionSymlink() throws Exception {
        Path outside = temporaryDirectory.resolve("outside-skill.md");
        Files.writeString(outside, """
                ---
                name: escaped-final
                description: Must never be loaded through a symlink.
                ---
                OUTSIDE
                """);
        Path skillDirectory = Files.createDirectories(
                projectRoot.resolve(".nexus/registry/skills/shared/java/escaped-final"));
        SymbolicLinks.createOrSkip(skillDirectory.resolve("SKILL.md"), outside);

        SkillSourceQuery query = new SkillSourceQuery(project(), true);
        SkillProviderResult result = new AiSkillsRegistryProvider().discover(query);

        assertTrue(result.skills().isEmpty());
        assertEquals(1, query.discoveryBudget().drainRefusals().size());
    }

    private ProjectDescriptor project() {
        return new ProjectDescriptor(
                UUID.randomUUID(),
                "registry-test",
                projectRoot,
                ProjectSourceType.LOCAL,
                Set.of(),
                Set.of(),
                null,
                IndexStatus.NOT_INDEXED);
    }

    private void write(String relativePath, String content) throws Exception {
        Path file = projectRoot.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
