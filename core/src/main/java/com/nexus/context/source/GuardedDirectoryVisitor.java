package com.nexus.context.source;

import com.nexus.security.ProjectPathGuard;
import com.nexus.security.UnsafeProjectPathException;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;

/** Parcours sous {@code start} qui débite le budget, saute les exclusions et consigne chaque répertoire refusé. */
public abstract class GuardedDirectoryVisitor extends SimpleFileVisitor<Path> {

    /** Un répertoire exclu n'est pas signalé. */
    @FunctionalInterface
    public interface Exclusions {
        boolean excludes(Path directory) throws IOException;
    }

    private final Path start;
    private final ProjectPathGuard pathGuard;
    private final ContextDiscoveryBudget budget;
    private final Exclusions exclusions;

    protected GuardedDirectoryVisitor(
            Path start, ProjectPathGuard pathGuard, ContextDiscoveryBudget budget, Exclusions exclusions) {
        this.start = start;
        this.pathGuard = pathGuard;
        this.budget = budget;
        this.exclusions = exclusions;
    }

    @Override
    public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) throws IOException {
        budget.visit(directory);
        if (directory.equals(start)) {
            return FileVisitResult.CONTINUE;
        }
        if (exclusions.excludes(directory)) {
            return FileVisitResult.SKIP_SUBTREE;
        }
        try {
            pathGuard.requireTraversable(directory);
            return FileVisitResult.CONTINUE;
        } catch (UnsafeProjectPathException unsafe) {
            budget.refuse(pathGuard.root(), directory, unsafe);
            return FileVisitResult.SKIP_SUBTREE;
        }
    }

    @Override
    public FileVisitResult visitFileFailed(Path entry, IOException failure) throws IOException {
        budget.visit(entry);
        ProjectPathGuard.requireDanglingJunction(entry, failure);
        if (!exclusions.excludes(entry)) {
            budget.refuse(pathGuard.root(), entry, ProjectPathGuard.DANGLING_JUNCTION);
        }
        return FileVisitResult.CONTINUE;
    }
}
