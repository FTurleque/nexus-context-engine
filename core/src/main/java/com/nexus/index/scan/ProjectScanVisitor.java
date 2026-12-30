package com.nexus.index.scan;

import com.nexus.index.IndexingDiagnostic;
import com.nexus.index.ScannedFile;
import com.nexus.paths.RepositoryPath;
import com.nexus.scan.rules.ProjectIgnoreMatcher;
import com.nexus.security.ProjectPathGuard;
import com.nexus.security.ProjectReadException;
import com.nexus.security.ProjectTextDecoder.TextKind;
import com.nexus.security.UnsafeProjectPathException;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Décide du sort de chaque entrée d'un parcours ; une instance sert à un seul scan.
 *
 * <p>Une entrée dont l'accès est refusé est écartée seule, avec un diagnostic. Une borne dépassée, une racine
 * ou un fichier d'ignore illisible et toute autre erreur de lecture arrêtent le scan.</p>
 */
final class ProjectScanVisitor extends SimpleFileVisitor<Path> {

    private final ProjectPathGuard pathGuard;
    private final Path root;
    private final UnreadableEntryPolicy unreadableEntries;
    private final long maxFileSizeBytes;
    private final ProjectScanLimits scanLimits;
    private final ProjectScanner.ContentReader contentReader;
    private final ProjectIgnoreMatcher ignoreMatcher;
    private final List<ScannedFile> files = new ArrayList<>();
    private final List<IndexingDiagnostic> entryDiagnostics = new ArrayList<>();
    private int skippedFiles;
    private int visitedEntries;
    private long consumedBytes;
    private int binaryFiles;
    private int latin1Files;
    private int generatedFiles;
    private int sensitiveFiles;

    ProjectScanVisitor(ProjectPathGuard pathGuard, long maxFileSizeBytes, ProjectScanLimits scanLimits,
            ProjectScanner.ContentReader contentReader) throws IOException {
        this.pathGuard = pathGuard;
        this.root = pathGuard.root();
        this.unreadableEntries = UnreadableEntryPolicy.of(root);
        this.maxFileSizeBytes = maxFileSizeBytes;
        this.scanLimits = scanLimits;
        this.contentReader = contentReader;
        this.ignoreMatcher = new ProjectIgnoreMatcher(
                root, (ignoreFile, bytes) -> consumeByteBudget(bytes, "octets de scan (fichiers d'ignore)"));
    }

    @Override
    public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) throws IOException {
        if (!directory.equals(root)) {
            consumeVisitedEntry();
            if (isExcluded(directory, true)) {
                return FileVisitResult.SKIP_SUBTREE;
            }
        }
        if (refusesTraversal(directory)) {
            skipRefused(directory);
            return FileVisitResult.SKIP_SUBTREE;
        }
        ignoreMatcher.registerDirectory(directory);
        return FileVisitResult.CONTINUE;
    }

    @Override
    public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
        consumeVisitedEntry();
        if (!isExcluded(file, false)) {
            visitKeptFile(file, attributes);
        }
        return FileVisitResult.CONTINUE;
    }

    /**
     * Entrée que le système n'ouvre pas : répertoire dont la liste est refusée, attributs illisibles ou
     * jonction sans répertoire cible.
     * Le parcours ne l'a pas encore présentée : elle est comptée ici.
     */
    @Override
    public FileVisitResult visitFileFailed(Path entry, IOException failure) throws IOException {
        if (entry.equals(root)) {
            throw unreadableRoot(failure);
        }
        consumeVisitedEntry();
        if (!isExcluded(entry, Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS))) {
            if (ProjectPathGuard.isDanglingJunction(entry)) {
                skipUnsafe(entry, ProjectPathGuard.DANGLING_JUNCTION);
            } else {
                skipUnreadable(entry, failure);
            }
        }
        return FileVisitResult.CONTINUE;
    }

    /** Liste d'un répertoire interrompue par une erreur : ses fichiers suivants seraient perdus sans le dire. */
    @Override
    public FileVisitResult postVisitDirectory(Path directory, IOException failure) throws IOException {
        if (failure == null) {
            return FileVisitResult.CONTINUE;
        }
        throw unreadableDirectory(directory, failure);
    }

    private boolean refusesTraversal(Path directory) throws IOException {
        boolean refused;
        try {
            refused = unreadableEntries.refusesTraversal(directory);
        } catch (IOException failure) {
            throw unreadableDirectory(directory, failure);
        }
        if (refused && directory.equals(root)) {
            throw unreadableRoot(null);
        }
        return refused;
    }

    private IOException unreadableDirectory(Path directory, IOException failure) {
        return directory.equals(root)
                ? unreadableRoot(failure)
                : ProjectReadException.named(repositoryPath(directory), failure);
    }

    /** Applique les règles d'exclusion ; compte un fichier généré ou sensible, signale un répertoire refusé. */
    private boolean isExcluded(Path entry, boolean directory) {
        ProjectIgnoreMatcher.Decision decision = ignoreMatcher.decide(entry, directory);
        if (decision == ProjectIgnoreMatcher.Decision.GENERATED) {
            skippedFiles++;
            generatedFiles++;
        } else if (decision == ProjectIgnoreMatcher.Decision.SENSITIVE) {
            skippedFiles++;
            sensitiveFiles++;
        } else if (decision == ProjectIgnoreMatcher.Decision.UNSAFE) {
            skipUnsafe(entry, ProjectPathGuard.UNSAFE_DIRECTORY);
        }
        return decision != ProjectIgnoreMatcher.Decision.KEPT;
    }

    private void visitKeptFile(Path file, BasicFileAttributes attributes) throws IOException {
        if (attributes.isSymbolicLink() || Files.isSymbolicLink(file)) {
            skip("INDEX_ENTRY_SYMLINK", "entrée ignorée, lien symbolique interdit", file, null);
            return;
        }
        if (!attributes.isRegularFile()) {
            skip("INDEX_ENTRY_NOT_REGULAR", "entrée ignorée, type non régulier", file, null);
            return;
        }
        try {
            readSafeFile(file, pathGuard.requireRegularFile(file));
        } catch (UnsafeProjectPathException unsafePath) {
            skipUnsafe(file, unsafePath.getMessage());
        } catch (ScanBudgetExceededException | ProjectReadException reported) {
            throw reported;
        } catch (IOException failure) {
            skipUnreadable(file, failure);
        }
    }

    /** Lit {@code safeFile}, chemin réel contrôlé ; tout ce que le scan retient porte {@code file}, chemin parcouru. */
    private void readSafeFile(Path file, Path safeFile) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(
                safeFile, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        long size = attributes.size();
        if (size > maxFileSizeBytes) {
            skip("INDEX_FILE_TOO_LARGE", "fichier ignoré", file,
                    size + " octets > limite " + maxFileSizeBytes + " octets");
            return;
        }
        ScannedContent content;
        try {
            content = contentReader.read(
                    safeFile, maxFileSizeBytes, bytes -> consumeByteBudget(bytes, "octets indexables"));
        } catch (ScanBudgetExceededException exceeded) {
            throw exceeded;
        } catch (IOException failure) {
            if (!unreadableEntries.refusesOpening(safeFile, failure)) {
                throw ProjectReadException.named(repositoryPath(file), failure);
            }
            skipRefused(file);
            return;
        }
        retain(file, safeFile, attributes, content);
    }

    private void retain(Path file, Path safeFile, BasicFileAttributes attributes, ScannedContent content) {
        Optional<ScannedFile> scanned = ProjectScanner.toScannedFile(
                root.relativize(file), safeFile, attributes, content);
        if (scanned.isEmpty()) {
            skippedFiles++;
            binaryFiles++;
            return;
        }
        if (content.kind() == TextKind.ISO_8859_1) {
            latin1Files++;
        }
        files.add(scanned.get());
    }

    /** Écarte l'entrée si l'accès lui est refusé ; toute autre erreur arrête le scan en la nommant. */
    private void skipUnreadable(Path entry, IOException failure) throws IOException {
        if (!unreadableEntries.refusesAccess(entry, failure)) {
            throw ProjectReadException.named(repositoryPath(entry), failure);
        }
        skipRefused(entry);
    }

    private void skipRefused(Path entry) {
        skip(ProjectScanResult.UNREADABLE_CODE, "entrée ignorée, accès refusé", entry, null);
    }

    private void skipUnsafe(Path entry, String detail) {
        skip("INDEX_ENTRY_UNSAFE", "entrée ignorée, chemin refusé", entry, detail);
    }

    private static IOException unreadableRoot(IOException cause) {
        return new IOException("Racine du projet illisible", cause);
    }

    private void skip(String code, String message, Path entry, String detail) {
        skippedFiles++;
        entryDiagnostics.add(new IndexingDiagnostic(code, message, repositoryPath(entry), detail));
    }

    private String repositoryPath(Path entry) {
        return RepositoryPath.encode(root.relativize(entry));
    }

    /** Fichiers triés par chemin ; diagnostics d'entrée triés par chemin puis par code, puis nombres agrégés. */
    ProjectScanResult result() {
        files.sort(Comparator.comparing(ScannedFile::relativePath));
        List<IndexingDiagnostic> diagnostics = new ArrayList<>(entryDiagnostics);
        diagnostics.sort(Comparator.comparing(IndexingDiagnostic::repositoryPath).thenComparing(IndexingDiagnostic::code));
        addCount(diagnostics, "INDEX_FILES_BINARY", "fichiers binaires non indexés", binaryFiles);
        addCount(diagnostics, "INDEX_FILES_LATIN1", "fichiers hors UTF-8 décodés en ISO-8859-1", latin1Files);
        addCount(diagnostics, "INDEX_FILES_GENERATED", "fichiers générés non indexés", generatedFiles);
        addCount(diagnostics, "INDEX_FILES_SENSITIVE", "fichiers sensibles non indexés", sensitiveFiles);
        return new ProjectScanResult(files, skippedFiles, diagnostics);
    }

    private static void addCount(List<IndexingDiagnostic> diagnostics, String code, String label, int count) {
        if (count > 0) {
            diagnostics.add(new IndexingDiagnostic(code, label + " : " + count));
        }
    }

    private void consumeVisitedEntry() throws IOException {
        visitedEntries++;
        if (visitedEntries > scanLimits.maxFiles()) {
            throw new ScanBudgetExceededException(visitedEntries + " entrées visitées > limite " + scanLimits.maxFiles());
        }
    }

    private void consumeByteBudget(long bytes, String label) throws IOException {
        if (bytes < 0L) {
            throw new IllegalArgumentException("bytes must be positive or zero");
        }
        if (bytes > scanLimits.maxTotalBytes() - consumedBytes) {
            long attempted = consumedBytes > Long.MAX_VALUE - bytes ? Long.MAX_VALUE : consumedBytes + bytes;
            throw new ScanBudgetExceededException(attempted + " " + label + " > limite " + scanLimits.maxTotalBytes() + " octets");
        }
        consumedBytes += bytes;
    }
}
