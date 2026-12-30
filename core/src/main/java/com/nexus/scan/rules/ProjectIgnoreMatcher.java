package com.nexus.scan.rules;

import com.nexus.paths.RepositoryPath;

import com.nexus.security.ProjectPathGuard;
import com.nexus.security.ProjectReadException;
import com.nexus.security.SafeFileIO;
import org.eclipse.jgit.ignore.IgnoreNode;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Résout les exclusions NEXUS en combinant les règles .gitignore,
 * .nexusignore et une liste conservatrice d'exclusions intégrées.
 *
 * <p>Les fichiers d'ignore sont des entrées de repository non fiables au même
 * titre que les sources. Leur lecture est donc bornée individuellement et
 * cumulativement, puis débitée d'un budget externe lorsqu'un appelant fournit
 * un budget global de scan/découverte.</p>
 */
public final class ProjectIgnoreMatcher {

    /** Borne physique stricte d'un fichier .gitignore/.nexusignore. */
    public static final long MAX_IGNORE_FILE_BYTES = 1024L * 1024L;
    /** Borne cumulée stricte de tous les fichiers d'ignore chargés par un matcher. */
    public static final long MAX_IGNORE_TOTAL_BYTES = 8L * 1024L * 1024L;

    private static final Set<String> BUILT_IN_DIRECTORIES = Set.of(
            ".git",
            ".idea",
            ".gradle",
            ".nexus",
            ".aws",
            ".ssh",
            ".gnupg",
            ".kube",
            ".secrets",
            "target",
            "build",
            "out",
            "node_modules",
            "dist",
            "coverage");

    /** Noms de {@link #BUILT_IN_DIRECTORIES} qu'un fichier peut porter : un script {@code build} reste indexé. */
    private static final Set<String> BUILD_OUTPUT_DIRECTORIES = Set.of(
            "target",
            "build",
            "out",
            "dist",
            "coverage");

    /**
     * Répertoires d'outils identifiés par une suite de segments consécutifs,
     * exclus à toute profondeur. Une entrée de {@link #BUILT_IN_DIRECTORIES}
     * ne porte qu'un segment : {@code .claude/worktrees} y exclurait soit tout
     * {@code .claude/}, soit tout répertoire nommé {@code worktrees}.
     */
    private static final List<List<String>> BUILT_IN_DIRECTORY_SEQUENCES = List.of(
            List.of(".claude", "worktrees"));

    /** Fichiers générés, exclus sauf négation dans un {@code .nexusignore}. */
    private static final Set<String> GENERATED_FILE_NAMES = Set.of(
            "package-lock.json",
            "npm-shrinkwrap.json",
            "yarn.lock",
            "pnpm-lock.yaml",
            "cargo.lock",
            "poetry.lock",
            "pipfile.lock",
            "composer.lock",
            "gemfile.lock",
            "go.sum");

    private static final List<String> GENERATED_SUFFIXES = List.of(
            ".min.js",
            ".min.css",
            ".map");

    private static final IgnoreFileBudget NO_EXTERNAL_BUDGET = (file, bytes) -> { };

    private final ProjectPathGuard pathGuard;
    private final Path projectRoot;
    private final List<ScopedIgnoreNode> gitScopes = new ArrayList<>();
    private final List<ScopedIgnoreNode> nexusScopes = new ArrayList<>();
    private final Set<Path> loadedDirectories = new HashSet<>();
    private final Map<Path, Path> realDirectories = new HashMap<>();
    private final long maxIgnoreFileBytes;
    private final long maxIgnoreTotalBytes;
    private final IgnoreFileBudget externalBudget;
    private long consumedIgnoreBytes;

    public ProjectIgnoreMatcher(Path projectRoot) throws IOException {
        this(projectRoot, MAX_IGNORE_FILE_BYTES, MAX_IGNORE_TOTAL_BYTES, NO_EXTERNAL_BUDGET);
    }

    /**
     * Crée un matcher dont toutes les lectures de fichiers d'ignore sont aussi
     * débitées du budget global fourni par l'appelant.
     */
    public ProjectIgnoreMatcher(Path projectRoot, IgnoreFileBudget externalBudget) throws IOException {
        this(projectRoot, MAX_IGNORE_FILE_BYTES, MAX_IGNORE_TOTAL_BYTES, externalBudget);
    }

    ProjectIgnoreMatcher(
            Path projectRoot,
            long maxIgnoreFileBytes,
            long maxIgnoreTotalBytes,
            IgnoreFileBudget externalBudget) throws IOException {
        if (maxIgnoreFileBytes <= 0L) {
            throw new IllegalArgumentException("maxIgnoreFileBytes must be greater than zero");
        }
        if (maxIgnoreTotalBytes <= 0L) {
            throw new IllegalArgumentException("maxIgnoreTotalBytes must be greater than zero");
        }
        this.pathGuard = new ProjectPathGuard(projectRoot);
        this.projectRoot = pathGuard.root();
        this.maxIgnoreFileBytes = maxIgnoreFileBytes;
        this.maxIgnoreTotalBytes = maxIgnoreTotalBytes;
        this.externalBudget = Objects.requireNonNull(externalBudget, "externalBudget");
        registerDirectory(this.projectRoot);
    }

    public void registerDirectory(Path directory) throws IOException {
        Path normalizedDirectory = directory.toAbsolutePath().normalize();
        if (!normalizedDirectory.startsWith(projectRoot) || !loadedDirectories.add(normalizedDirectory)) {
            return;
        }
        Path safeDirectory;
        try {
            safeDirectory = pathGuard.requireDirectory(normalizedDirectory);
        } catch (IOException failure) {
            throw normalizedDirectory.equals(projectRoot)
                    ? new IOException("Racine du projet illisible", failure)
                    : ProjectReadException.named(pathGuard.repositoryPath(normalizedDirectory), failure);
        }
        loadIgnoreFile(normalizedDirectory, safeDirectory, ".gitignore", gitScopes);
        loadIgnoreFile(normalizedDirectory, safeDirectory, ".nexusignore", nexusScopes);
    }

    /** Décision d'exclusion d'un chemin. */
    public enum Decision {
        KEPT,
        /** Écarté par une exclusion intégrée ou par une règle du projet. */
        EXCLUDED,
        /** Écarté parce que son chemin est celui d'un fichier sensible. */
        SENSITIVE,
        /** Écarté parce que son nom est celui d'un fichier généré et qu'aucune règle ne le réinclut. */
        GENERATED,
        /** Répertoire redirigé hors du projet, ou vers un répertoire en cours de parcours. */
        UNSAFE
    }

    public boolean isIgnored(Path path, boolean directory) {
        return decide(path, directory) != Decision.KEPT;
    }

    /**
     * Décide pour un fichier désigné hors parcours, par exemple par l'historique Git, qu'il existe encore ou
     * non. Un fichier sous un répertoire exclu l'est aussi ; les fichiers d'ignore des répertoires présents
     * sont chargés au passage.
     */
    public boolean isFileIgnored(Path relativeFile) throws IOException {
        Path file = projectRoot.resolve(relativeFile).normalize();
        Path current = projectRoot;
        for (Path segment : projectRoot.relativize(file.getParent())) {
            current = current.resolve(segment);
            if (isIgnored(current, true)) {
                return true;
            }
            if (Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                registerDirectory(current);
            }
        }
        return isIgnored(file, false);
    }

    /** Vrai pour un répertoire exclu, faux pour un répertoire refusé ; charge les règles d'un répertoire gardé. */
    public boolean excludes(Path directory) throws IOException {
        Decision decision = decide(directory, true);
        if (decision == Decision.KEPT && !Files.isSymbolicLink(directory) && Files.isDirectory(directory)) {
            registerDirectory(directory);
        }
        return decision != Decision.KEPT && decision != Decision.UNSAFE;
    }

    public boolean excludesWithParents(Path directory) throws IOException {
        Path current = projectRoot;
        for (Path segment : projectRoot.relativize(directory)) {
            current = current.resolve(segment);
            if (excludes(current)) {
                return true;
            }
            if (Files.isSymbolicLink(current)) {
                return false;
            }
        }
        return false;
    }

    /** Charge les règles de chaque répertoire, de la racine à {@code directory} compris. */
    public void registerWithParents(Path directory) throws IOException {
        Path current = projectRoot;
        for (Path segment : projectRoot.relativize(directory)) {
            current = current.resolve(segment);
            registerDirectory(current);
        }
    }

    /**
     * Les exclusions intégrées et les fichiers sensibles se jugent sur le chemin parcouru et sur le chemin
     * réel ; les règles du projet, sur le seul chemin parcouru.
     */
    public Decision decide(Path path, boolean directory) {
        Path normalizedPath = path.toAbsolutePath().normalize();
        if (!normalizedPath.startsWith(projectRoot)) {
            throw new IllegalArgumentException("Le chemin n'appartient pas au projet : " + normalizedPath);
        }
        if (normalizedPath.equals(projectRoot)) {
            return Decision.KEPT;
        }

        Path relativePath = projectRoot.relativize(normalizedPath);
        Decision builtIn = builtInDecision(relativePath, directory);
        if (builtIn != Decision.KEPT) {
            return builtIn;
        }
        Path realPath = directory
                ? realDirectory(normalizedPath)
                : realDirectory(normalizedPath.getParent()).resolve(normalizedPath.getFileName());
        boolean redirected = !realPath.equals(normalizedPath);
        if (redirected && realPath.startsWith(projectRoot) && !realPath.equals(projectRoot)) {
            builtIn = builtInDecision(projectRoot.relativize(realPath), directory);
            if (builtIn != Decision.KEPT) {
                return builtIn;
            }
        }
        Decision decision = projectDecision(normalizedPath, relativePath, directory);
        return decision == Decision.KEPT && directory && redirected && isUnsafe(normalizedPath, realPath)
                ? Decision.UNSAFE
                : decision;
    }

    private static Decision builtInDecision(Path relativePath, boolean directory) {
        if (isBuiltInDirectory(relativePath, directory)) {
            return Decision.EXCLUDED;
        }
        return !directory && SensitiveFiles.contains(relativePath) ? Decision.SENSITIVE : Decision.KEPT;
    }

    private Decision projectDecision(Path normalizedPath, Path relativePath, boolean directory) {
        if (evaluate(gitScopes, normalizedPath, directory).orElse(false)) {
            return Decision.EXCLUDED;
        }
        return evaluate(nexusScopes, normalizedPath, directory)
                .map(excluded -> Boolean.TRUE.equals(excluded) ? Decision.EXCLUDED : Decision.KEPT)
                .orElseGet(() -> !directory && isGenerated(relativePath) ? Decision.GENERATED : Decision.KEPT);
    }

    /** Le parcours sortirait du projet, ou repasserait par un répertoire qui le contient. */
    private boolean isUnsafe(Path directory, Path realPath) {
        if (!realPath.startsWith(projectRoot)) {
            return true;
        }
        for (Path ancestor = directory.getParent(); ancestor.startsWith(projectRoot); ancestor = ancestor.getParent()) {
            if (realDirectory(ancestor).startsWith(realPath)) {
                return true;
            }
            if (ancestor.equals(projectRoot)) {
                break;
            }
        }
        return false;
    }

    /**
     * Chemin réel d'un répertoire parcouru, qui ne diffère que derrière une jonction Windows : le parcours ne
     * traverse aucun lien symbolique. Un répertoire absent ou illisible garde son nom sous son parent ; son
     * chargement signale l'erreur.
     */
    private Path realDirectory(Path directory) {
        if (directory.equals(projectRoot)) {
            return projectRoot;
        }
        Path known = realDirectories.get(directory);
        if (known != null) {
            return known;
        }
        Path real = realDirectory(directory.getParent()).resolve(directory.getFileName());
        if (Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            try {
                real = directory.toRealPath();
            } catch (IOException unresolved) {
                return real;
            }
        }
        realDirectories.put(directory, real);
        return real;
    }

    /** Les règles portent sur le chemin parcouru ; seul le chemin réel contrôlé est lu. */
    private void loadIgnoreFile(
            Path traversedDirectory,
            Path safeDirectory,
            String fileName,
            List<ScopedIgnoreNode> scopes) throws IOException {
        Path ignoreFile = safeDirectory.resolve(fileName);
        String repositoryPath = pathGuard.repositoryPath(traversedDirectory.resolve(fileName));
        if (Files.isSymbolicLink(ignoreFile)
                || !Files.isRegularFile(ignoreFile, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }

        Path safeIgnoreFile;
        BasicFileAttributes attributes;
        try {
            safeIgnoreFile = pathGuard.requireRegularFile(ignoreFile);
            attributes = Files.readAttributes(
                    safeIgnoreFile, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException failure) {
            throw ProjectReadException.named(repositoryPath, failure);
        }
        if (!attributes.isRegularFile()) {
            throw ProjectReadException.refused(
                    "Fichier d'ignore devenu non régulier avant lecture", repositoryPath, null);
        }
        long declaredSize = attributes.size();
        if (declaredSize > maxIgnoreFileBytes) {
            throw ProjectReadException.refused("Fichier d'ignore trop volumineux", repositoryPath,
                    "maximum " + maxIgnoreFileBytes + " octets");
        }

        // Réserve le budget avant ouverture : un budget global volontairement
        // petit ne doit jamais permettre jusqu'à 1 MiB d'I/O avant son rejet.
        // La lecture est ensuite bornée à la taille observée ; si le fichier
        // grandit entre les deux opérations, SafeFileIO échoue au premier octet
        // supplémentaire au lieu de sous-compter silencieusement la mutation.
        consumeIgnoreBytes(safeIgnoreFile, declaredSize);
        long readLimit = Math.max(1L, declaredSize);
        byte[] content;
        try {
            content = SafeFileIO.readBytesNoFollow(safeIgnoreFile, readLimit);
        } catch (IOException failure) {
            // Sans ses règles, le scan pourrait indexer un fichier que le projet exclut.
            throw ProjectReadException.named(repositoryPath, failure);
        }
        long additionalObservedBytes = additionalObservedBytes(declaredSize, content.length);
        if (additionalObservedBytes > 0L) {
            consumeIgnoreBytes(safeIgnoreFile, additionalObservedBytes);
        }

        IgnoreNode node = new IgnoreNode();
        try (InputStream input = new ByteArrayInputStream(content)) {
            node.parse(input);
        }
        scopes.add(new ScopedIgnoreNode(traversedDirectory, node));
    }

    static long additionalObservedBytes(long declaredSize, long actualBytes) {
        if (declaredSize < 0L || actualBytes < 0L) {
            throw new IllegalArgumentException("ignore file sizes must be non-negative");
        }
        return Math.max(0L, actualBytes - declaredSize);
    }

    private void consumeIgnoreBytes(Path file, long bytes) throws IOException {
        if (bytes > maxIgnoreTotalBytes - consumedIgnoreBytes) {
            long attempted = consumedIgnoreBytes > Long.MAX_VALUE - bytes
                    ? Long.MAX_VALUE
                    : consumedIgnoreBytes + bytes;
            throw new IOException(
                    "Budget cumulé des fichiers d'ignore dépassé : " + attempted
                            + " octets > limite " + maxIgnoreTotalBytes + " octets");
        }
        externalBudget.consume(file, bytes);
        consumedIgnoreBytes += bytes;
    }

    /** Décision de la dernière règle qui vise {@code path}, vide si aucune ne le vise. */
    private static Optional<Boolean> evaluate(List<ScopedIgnoreNode> scopes, Path path, boolean directory) {
        Optional<Boolean> decision = Optional.empty();
        for (ScopedIgnoreNode scope : scopes) {
            if (!path.startsWith(scope.baseDirectory())) {
                continue;
            }
            Path relativeToScope = scope.baseDirectory().relativize(path);
            if (relativeToScope.getNameCount() == 0) {
                continue;
            }
            Boolean scopedDecision = scope.node().checkIgnored(toGitPath(relativeToScope), directory);
            if (scopedDecision != null) {
                decision = Optional.of(scopedDecision);
            }
        }
        return decision;
    }

    private static boolean isBuiltInDirectory(Path relativePath, boolean directory) {
        int lastSegment = relativePath.getNameCount() - 1;
        for (int index = 0; index <= lastSegment; index++) {
            String segment = relativePath.getName(index).toString().toLowerCase(Locale.ROOT);
            boolean ordinaryFile = !directory && index == lastSegment && BUILD_OUTPUT_DIRECTORIES.contains(segment);
            if (BUILT_IN_DIRECTORIES.contains(segment) && !ordinaryFile) {
                return true;
            }
        }
        return containsBuiltInDirectorySequence(relativePath);
    }

    private static boolean isGenerated(Path relativePath) {
        String fileName = relativePath.getFileName().toString().toLowerCase(Locale.ROOT);
        return GENERATED_FILE_NAMES.contains(fileName)
                || GENERATED_SUFFIXES.stream().anyMatch(fileName::endsWith);
    }

    private static boolean containsBuiltInDirectorySequence(Path relativePath) {
        int segmentCount = relativePath.getNameCount();
        for (List<String> sequence : BUILT_IN_DIRECTORY_SEQUENCES) {
            for (int start = 0; start + sequence.size() <= segmentCount; start++) {
                if (matchesSequenceAt(relativePath, start, sequence)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesSequenceAt(Path relativePath, int start, List<String> sequence) {
        for (int offset = 0; offset < sequence.size(); offset++) {
            String segment = relativePath.getName(start + offset).toString().toLowerCase(Locale.ROOT);
            if (!segment.equals(sequence.get(offset))) {
                return false;
            }
        }
        return true;
    }

    private static String toGitPath(Path path) {
        return RepositoryPath.encode(path);
    }

    @FunctionalInterface
    public interface IgnoreFileBudget {
        void consume(Path file, long bytes) throws IOException;
    }

    private record ScopedIgnoreNode(Path baseDirectory, IgnoreNode node) {
    }
}
