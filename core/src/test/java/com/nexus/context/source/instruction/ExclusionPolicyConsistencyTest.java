package com.nexus.context.source.instruction;

import com.nexus.context.source.skill.LocalAgentSkillsProvider;
import com.nexus.context.source.skill.SkillDescriptor;
import com.nexus.context.source.skill.SkillSourceQuery;
import com.nexus.index.ScannedFile;
import com.nexus.index.scan.ProjectScanner;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * La politique d'exclusion (`.gitignore`, `.nexusignore`, répertoires exclus par défaut) est la même pour
 * le scan d'indexation et pour la découverte des instructions et des skills : elle vit dans
 * {@code com.nexus.scan.rules}, hors des deux.
 */
class ExclusionPolicyConsistencyTest {

    private static final String SKILL = "---\nname: %s\ndescription: Skill de test %s.\n---\ncorps\n";

    @TempDir
    Path temporaryDirectory;

    @Test
    void scanAndDiscoveryExcludeTheSameFiles() throws Exception {
        Path root = Files.createDirectories(temporaryDirectory.resolve("project")).toRealPath();
        write(root, ".gitignore", "git-ignored/\n.agents/skills/git-hidden/\n");
        write(root, ".nexusignore", "nexus-ignored/\n.agents/skills/nexus-hidden/\n");
        write(root, "AGENTS.md", "racine\n");
        write(root, "module/AGENTS.md", "module\n");
        write(root, "git-ignored/AGENTS.md", "exclu par .gitignore\n");
        write(root, "nexus-ignored/AGENTS.md", "exclu par .nexusignore\n");
        write(root, "node_modules/pkg/AGENTS.md", "exclu par défaut\n");
        write(root, ".agents/skills/kept/SKILL.md", SKILL.formatted("kept", "gardé"));
        write(root, ".agents/skills/git-hidden/SKILL.md", SKILL.formatted("git-hidden", "exclu par git"));
        write(root, ".agents/skills/nexus-hidden/SKILL.md", SKILL.formatted("nexus-hidden", "exclu par nexus"));

        Set<String> scanned = new TreeSet<>();
        for (ScannedFile file : new ProjectScanner().scan(root)) {
            String path = file.relativePath();
            if (path.endsWith("AGENTS.md") || path.endsWith("SKILL.md")) {
                scanned.add(path);
            }
        }

        ProjectDescriptor project = project(root);
        Set<String> discovered = new TreeSet<>();
        for (Path file : InstructionDiscoverySupport.findNamedFiles(project, Set.of("AGENTS.md"))) {
            discovered.add(InstructionDiscoverySupport.repositoryPath(InstructionDiscoverySupport.relative(project, file)));
        }
        for (SkillDescriptor skill : new LocalAgentSkillsProvider()
                .discover(new SkillSourceQuery(project, true)).skills()) {
            Path definition = skill.definitionPath().isAbsolute()
                    ? root.relativize(skill.definitionPath())
                    : skill.definitionPath();
            discovered.add(InstructionDiscoverySupport.repositoryPath(definition));
        }

        assertEquals(Set.of("AGENTS.md", "module/AGENTS.md", ".agents/skills/kept/SKILL.md"), scanned);
        assertEquals(scanned, discovered);
    }

    private static void write(Path root, String relative, String content) throws IOException {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private static ProjectDescriptor project(Path root) {
        return new ProjectDescriptor(
                UUID.randomUUID(), "exclusions", root, ProjectSourceType.LOCAL, Set.of(), Set.of(), null,
                IndexStatus.NOT_INDEXED);
    }
}
