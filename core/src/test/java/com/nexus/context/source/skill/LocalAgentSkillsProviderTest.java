package com.nexus.context.source.skill;

import com.nexus.paths.RepositoryPath;

import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import com.nexus.testsupport.SymbolicLinks;
import org.junit.jupiter.api.Assumptions;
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

class LocalAgentSkillsProviderTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void resourceInventoryKeepsBothPosixIdentities() throws Exception {
        Assumptions.assumeTrue(temporaryDirectory.getFileSystem().getSeparator().equals("/"));
        write(temporaryDirectory, ".agents/skills/identity/SKILL.md",
                "---\nname: identity\ndescription: Test path identity\n---\nbody");
        write(temporaryDirectory, ".agents/skills/identity/references/a\\b.md", "BACKSLASH");
        write(temporaryDirectory, ".agents/skills/identity/references/a/b.md", "SLASH");
        var result = new LocalAgentSkillsProvider().discover(new SkillSourceQuery(project(temporaryDirectory, "identity"), true));
        var resources = result.skills().getFirst().resources();
        assertEquals(2, resources.size());
        assertEquals(2, resources.stream().map(r -> RepositoryPath.encode(r.path())).distinct().count());
    }

    @Test
    void discoversOnlyValidSkillsAndInventoriesResourcesWithoutLoadingTheirContent() throws Exception {
        write(temporaryDirectory, ".agents/skills/pdf-processing/SKILL.md", """
                ---
                name: pdf-processing
                description: >
                  Extract PDF text and tables. Use when handling PDF documents or forms.
                license: Apache-2.0
                compatibility: Requires a PDF-capable agent.
                metadata:
                  author: nexus-test
                  version: "1.0"
                allowed-tools: Read Bash(pdfinfo:*)
                ---
                SECRET_BODY_MARKER_SHOULD_NOT_BE_IN_DESCRIPTOR
                """);
        write(temporaryDirectory, ".agents/skills/pdf-processing/references/REFERENCE.md", "REFERENCE_BODY");
        write(temporaryDirectory, ".agents/skills/pdf-processing/scripts/extract.py", "print('SCRIPT_BODY')");
        write(temporaryDirectory, ".agents/skills/pdf-processing/assets/template.txt", "ASSET_BODY");

        write(temporaryDirectory, ".github/skills/wrong-folder/SKILL.md", """
                ---
                name: different-name
                description: Invalid because the name does not match the directory.
                ---
                body
                """);

        write(temporaryDirectory, ".claude/skills/.nexusignore", "private/\n");
        write(temporaryDirectory, ".claude/skills/private/SKILL.md", """
                ---
                name: private
                description: This skill must be ignored by nested nexusignore rules.
                ---
                body
                """);

        ProjectDescriptor project = project(temporaryDirectory, "skills-test");

        SkillProviderResult result = new LocalAgentSkillsProvider().discover(
                new SkillSourceQuery(project, true));

        assertEquals(1, result.skills().size());
        SkillDescriptor skill = result.skills().getFirst();
        assertEquals("pdf-processing", skill.name());
        assertTrue(skill.description().contains("PDF documents"));
        assertEquals("Apache-2.0", skill.license());
        assertEquals("nexus-test", skill.metadata().get("author"));
        assertTrue(skill.allowedTools().contains("Read"));
        assertEquals(3, skill.resources().size());
        assertTrue(skill.resources().stream().anyMatch(resource -> resource.type() == SkillResourceType.REFERENCE));
        assertTrue(skill.resources().stream().anyMatch(resource -> resource.type() == SkillResourceType.SCRIPT));
        assertTrue(skill.resources().stream().anyMatch(resource -> resource.type() == SkillResourceType.ASSET));
        assertFalse(skill.toString().contains("SECRET_BODY_MARKER_SHOULD_NOT_BE_IN_DESCRIPTOR"));
        assertTrue(result.diagnostics().stream().anyMatch(message -> message.contains("different-name")));
        assertFalse(result.diagnostics().stream().anyMatch(message -> message.contains("private")));
    }

    @Test
    void malformedSkillDiagnosticsAreSortedAcrossRoots() throws Exception {
        for (String path : List.of(".github/skills/b", ".github/skills/a", ".claude/skills/c", ".agents/skills/d")) {
            write(temporaryDirectory, path + "/SKILL.md", "sans frontmatter\n");
        }

        List<String> diagnostics = new SkillDiscoveryService().discover(List.of(new LocalAgentSkillsProvider()),
                new SkillSourceQuery(project(temporaryDirectory, "malformed"), true)).diagnostics();

        assertEquals(List.of(".agents/skills/d/SKILL.md", ".claude/skills/c/SKILL.md", ".github/skills/a/SKILL.md",
                ".github/skills/b/SKILL.md"), diagnostics.stream().map(line -> line.split(" ")[0]).toList());
    }

    @Test
    void refusesASkillRootThatIsASymbolicLinkOutsideTheRepository() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("symlink-project"));
        Path outsideSkills = Files.createDirectories(temporaryDirectory.resolve("outside-skills"));
        write(outsideSkills, "secret/SKILL.md", """
                ---
                name: secret
                description: Must never be discovered through an external symlink.
                ---
                SECRET_SKILL_BODY
                """);
        Path agents = Files.createDirectories(projectRoot.resolve(".agents"));
        Path skillLink = agents.resolve("skills");

        SymbolicLinks.createOrSkip(skillLink, outsideSkills.toAbsolutePath());

        Files.createDirectories(outsideSkills.resolve("skills"));
        SymbolicLinks.createOrSkip(projectRoot.resolve(".github"), outsideSkills.toAbsolutePath());

        SkillSourceQuery query = new SkillSourceQuery(project(projectRoot, "symlink-skills"), true);
        SkillProviderResult result = new LocalAgentSkillsProvider().discover(query);

        assertTrue(result.skills().isEmpty());
        List<String> refusals = query.discoveryBudget().drainRefusals();
        assertEquals(2, refusals.size(), refusals::toString);
        assertTrue(refusals.getFirst().contains(".agents/skills") && refusals.getFirst().contains("Lien symbolique"));
        assertTrue(refusals.getLast().contains(".github/skills") && refusals.getLast().contains("Lien symbolique"));
    }

    private static ProjectDescriptor project(Path root, String name) {
        return new ProjectDescriptor(
                UUID.randomUUID(),
                name,
                root,
                ProjectSourceType.LOCAL,
                Set.of(),
                Set.of(),
                null,
                IndexStatus.NOT_INDEXED);
    }

    private static void write(Path root, String relativePath, String content) throws Exception {
        Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
