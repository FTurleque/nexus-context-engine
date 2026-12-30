package com.nexus.context.source.skill;

import com.nexus.context.source.ContextDiscoveryLimitExceededException;
import com.nexus.context.source.GuardedDirectoryVisitor;
import com.nexus.security.ProjectPathGuard;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static com.nexus.context.source.skill.SkillDefinitionDiscoverySupport.repositoryPath;

/**
 * Découvre les skills d'un snapshot local AI Skills Registry placé sous
 * .nexus/registry/skills dans le projet courant.
 */
public final class AiSkillsRegistryProvider implements SkillSourceProvider {

    private static final Path REGISTRY_SKILLS = Path.of(".nexus", "registry", "skills");
    private static final int PRIORITY = 60;

    private final SkillFrontmatterParser parser = new SkillFrontmatterParser();

    @Override
    public String id() {
        return "ai-skills-registry";
    }

    @Override
    public SkillProviderResult discover(SkillSourceQuery query) throws IOException {
        ProjectPathGuard pathGuard = new ProjectPathGuard(query.project().rootPath());
        Path projectRoot = pathGuard.root();
        Path candidate = pathGuard.resolve(REGISTRY_SKILLS);
        List<SkillDescriptor> skills = new ArrayList<>();
        List<String> diagnostics = new ArrayList<>();

        Path skillsRoot;
        try {
            skillsRoot = pathGuard.requireDirectory(candidate);
        } catch (IOException missingOrUnsafe) {
            query.discoveryBudget().refuseDirectory(pathGuard, candidate, missingOrUnsafe, directory -> false);
            return new SkillProviderResult(skills, diagnostics);
        }

        Files.walkFileTree(skillsRoot, new GuardedDirectoryVisitor(
                skillsRoot, pathGuard, query.discoveryBudget(), directory -> false) {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                query.discoveryBudget().visit(file);
                if (!file.getFileName().toString().equalsIgnoreCase("SKILL.md")) {
                    return FileVisitResult.CONTINUE;
                }

                Path safeFile = SkillDefinitionDiscoverySupport.validateAndCharge(
                        pathGuard,
                        projectRoot,
                        file,
                        attributes,
                        query.discoveryBudget());
                if (safeFile == null) {
                    return FileVisitResult.CONTINUE;
                }

                try {
                    skills.add(describe(projectRoot, safeFile, parser.parse(safeFile, query.discoveryBudget())));
                } catch (ContextDiscoveryLimitExceededException limitExceeded) {
                    throw limitExceeded;
                } catch (IllegalArgumentException | IOException exception) {
                    diagnostics.add(repositoryPath(projectRoot.relativize(file))
                            + " ignoré : " + exception.getMessage());
                }
                return FileVisitResult.CONTINUE;
            }
        });

        skills.sort(Comparator
                .comparing(SkillDescriptor::name)
                .thenComparing(skill -> repositoryPath(skill.definitionPath())));
        return new SkillProviderResult(skills, diagnostics);
    }

    private SkillDescriptor describe(Path projectRoot, Path definition, SkillFrontmatter frontmatter) {
        Path relativeDefinition = projectRoot.relativize(definition);
        return new SkillDescriptor(
                id() + ":" + repositoryPath(relativeDefinition),
                id(),
                frontmatter.name(),
                frontmatter.description(),
                projectRoot.relativize(definition.getParent()),
                relativeDefinition,
                frontmatter.license(),
                frontmatter.compatibility(),
                frontmatter.metadata(),
                frontmatter.allowedTools(),
                List.of(),
                PRIORITY,
                List.of(
                        "Agent Skill découvert dans AI Skills Registry",
                        "découverte progressive : frontmatter uniquement",
                        "priorité registre inférieure aux skills locaux du projet"));
    }
}
