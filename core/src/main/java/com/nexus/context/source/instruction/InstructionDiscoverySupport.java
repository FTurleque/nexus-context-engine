package com.nexus.context.source.instruction;

import com.nexus.paths.RepositoryPath;

import com.nexus.context.source.ContextDiscoveryBudget;
import com.nexus.context.source.ContextDiscoveryLimits;
import com.nexus.context.source.GuardedDirectoryVisitor;
import com.nexus.scan.rules.ProjectIgnoreMatcher;
import com.nexus.project.ProjectDescriptor;
import com.nexus.security.ProjectPathGuard;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

final class InstructionDiscoverySupport {

    private InstructionDiscoverySupport() {
    }

    static List<Path> findNamedFiles(ProjectDescriptor project, Set<String> names) throws IOException {
        return findNamedFiles(project, names, ContextDiscoveryLimits.defaults().newBudget());
    }

    static List<Path> findNamedFiles(
            ProjectDescriptor project,
            Set<String> names,
            ContextDiscoveryBudget budget) throws IOException {
        ProjectPathGuard pathGuard = new ProjectPathGuard(project.rootPath());
        Path root = pathGuard.root();
        ProjectIgnoreMatcher ignoreMatcher = new ProjectIgnoreMatcher(root, budget::bytes);
        Set<String> normalizedNames = names.stream()
                .map(name -> name.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
        List<Path> matches = new ArrayList<>();

        Files.walkFileTree(root, new GuardedDirectoryVisitor(root, pathGuard, budget, ignoreMatcher::excludes) {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                budget.visit(file);
                if (ignoreMatcher.isIgnored(file, false)
                        || attributes.isSymbolicLink()
                        || Files.isSymbolicLink(file)
                        || !attributes.isRegularFile()) {
                    return FileVisitResult.CONTINUE;
                }
                String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                if (normalizedNames.contains(name)) {
                    Path safeFile;
                    try {
                        safeFile = pathGuard.requireRegularFile(file);
                    } catch (IOException unsafePath) {
                        budget.refuse(root, file, unsafePath);
                        return FileVisitResult.CONTINUE;
                    }
                    budget.candidate(safeFile);
                    matches.add(safeFile);
                }
                return FileVisitResult.CONTINUE;
            }
        });

        matches.sort(Comparator.comparing(path -> repositoryPath(root.relativize(path))));
        return List.copyOf(matches);
    }

    static List<Path> findFilesBelow(ProjectDescriptor project, Path relativeDirectory, String suffix)
            throws IOException {
        return findFilesBelow(
                project,
                relativeDirectory,
                suffix,
                ContextDiscoveryLimits.defaults().newBudget());
    }

    static List<Path> findFilesBelow(
            ProjectDescriptor project,
            Path relativeDirectory,
            String suffix,
            ContextDiscoveryBudget budget) throws IOException {
        ProjectPathGuard pathGuard = new ProjectPathGuard(project.rootPath());
        Path root = pathGuard.root();
        ProjectIgnoreMatcher ignoreMatcher = new ProjectIgnoreMatcher(root, budget::bytes);
        Path directory;
        try {
            directory = pathGuard.requireDirectory(pathGuard.resolve(relativeDirectory));
        } catch (IOException missingOrUnsafeDirectory) {
            budget.refuseDirectory(pathGuard, root.resolve(relativeDirectory), missingOrUnsafeDirectory,
                    ignoreMatcher::excludesWithParents);
            return List.of();
        }

        if (!directory.equals(root)) {
            ignoreMatcher.registerWithParents(directory.getParent());
            if (ignoreMatcher.isIgnored(directory, true)) {
                return List.of();
            }
        }
        ignoreMatcher.registerDirectory(directory);

        List<Path> matches = new ArrayList<>();
        Files.walkFileTree(directory, new GuardedDirectoryVisitor(
                directory, pathGuard, budget, ignoreMatcher::excludes) {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                budget.visit(file);
                if (ignoreMatcher.isIgnored(file, false)
                        || attributes.isSymbolicLink()
                        || Files.isSymbolicLink(file)
                        || !attributes.isRegularFile()) {
                    return FileVisitResult.CONTINUE;
                }
                if (file.getFileName().toString().toLowerCase(Locale.ROOT)
                        .endsWith(suffix.toLowerCase(Locale.ROOT))) {
                    Path safeFile;
                    try {
                        safeFile = pathGuard.requireRegularFile(file);
                    } catch (IOException unsafePath) {
                        budget.refuse(root, file, unsafePath);
                        return FileVisitResult.CONTINUE;
                    }
                    budget.candidate(safeFile);
                    matches.add(safeFile);
                }
                return FileVisitResult.CONTINUE;
            }
        });

        matches.sort(Comparator.comparing(path -> repositoryPath(root.relativize(path))));
        return List.copyOf(matches);
    }

    static Optional<String> read(ProjectDescriptor project, Path file) throws IOException {
        return read(project, file, ContextDiscoveryLimits.defaults().newBudget());
    }

    /** Texte d'une instruction, vide si son contenu est illisible : le refus est consigné dans {@code budget}. */
    static Optional<String> read(
            ProjectDescriptor project,
            Path file,
            ContextDiscoveryBudget budget) throws IOException {
        ProjectPathGuard pathGuard = new ProjectPathGuard(project.rootPath());
        Path safeFile = pathGuard.requireRegularFile(file);
        return budget.readTextOrRefuse(pathGuard.root(), safeFile);
    }

    static Path relative(ProjectDescriptor project, Path absolutePath) throws IOException {
        ProjectPathGuard pathGuard = new ProjectPathGuard(project.rootPath());
        Path safePath = pathGuard.requireRegularFile(absolutePath);
        return pathGuard.root().relativize(safePath);
    }

    static boolean directoryScopeApplies(Path instructionRelativePath, List<Path> targetPaths) {
        Path parent = instructionRelativePath.getParent();
        if (parent == null || parent.getNameCount() == 0) {
            return true;
        }
        return targetPaths.stream().anyMatch(target -> target.normalize().startsWith(parent.normalize()));
    }

    static int directoryDepth(Path instructionRelativePath) {
        Path parent = instructionRelativePath.getParent();
        return parent == null ? 0 : parent.getNameCount();
    }

    static String repositoryPath(Path path) {
        return RepositoryPath.encode(path);
    }
}
