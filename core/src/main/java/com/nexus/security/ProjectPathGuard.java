package com.nexus.security;

import com.nexus.paths.RepositoryPath;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;

/**
 * Canonicalise un repository et protège toutes les lectures effectuées par NEXUS.
 *
 * <p>Les liens symboliques sont volontairement refusés sous la racine du projet.
 * Cette politique évite qu'un fichier apparemment versionné dans le repository
 * redirige une lecture vers un chemin extérieur. La racine elle-même peut être
 * fournie via un lien symbolique : elle est résolue une fois, puis cette cible
 * canonique devient la frontière de confiance.</p>
 */
public final class ProjectPathGuard {

    public static final String DANGLING_JUNCTION = "jonction sans répertoire cible accessible";
    public static final String UNSAFE_DIRECTORY = "répertoire hors du projet ou déjà parcouru";

    private final Path root;

    public ProjectPathGuard(Path projectRoot) throws IOException {
        Objects.requireNonNull(projectRoot, "projectRoot");
        Path canonicalRoot = projectRoot.toAbsolutePath().normalize().toRealPath();
        if (!Files.isDirectory(canonicalRoot, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Le chemin du projet n'est pas un répertoire : " + canonicalRoot);
        }
        this.root = canonicalRoot;
    }

    /** Racine canonique qui constitue la frontière de confiance du repository. */
    public Path root() {
        return root;
    }

    /** Résout un chemin relatif sans autoriser de sortie lexicale du repository. */
    public Path resolve(Path relativePath) throws IOException {
        Objects.requireNonNull(relativePath, "relativePath");
        if (relativePath.isAbsolute()) {
            throw new UnsafeProjectPathException("Chemin absolu interdit dans le repository : " + relativePath);
        }
        return requireContained(root.resolve(relativePath).normalize());
    }

    /** Décode une identité NEXUS sans appliquer les séparateurs de l'OS source. */
    public Path resolve(RepositoryPath relativePath) throws IOException {
        try {
            return resolve(relativePath.toPath(root.getFileSystem()));
        } catch (IllegalArgumentException exception) {
            throw new IOException("Chemin repository invalide", exception);
        }
    }

    /**
     * Retourne le fichier canonique uniquement s'il est régulier, contenu dans le
     * repository et si aucun composant sous la racine n'est un lien symbolique.
     *
     * @throws UnsafeProjectPathException si la politique refuse le chemin ; toute autre exception est une
     *                                    erreur d'entrée-sortie
     */
    public Path requireRegularFile(Path candidate) throws IOException {
        Path contained = requireContained(candidate);
        rejectSymbolicLinkComponents(contained);
        Path real = contained.toRealPath();
        if (!real.startsWith(root)) {
            throw new UnsafeProjectPathException("Chemin réel hors repository : " + candidate);
        }
        if (!Files.isRegularFile(real, LinkOption.NOFOLLOW_LINKS)) {
            throw new UnsafeProjectPathException("Fichier absent ou non régulier : " + repositoryPath(contained));
        }
        return real;
    }

    /**
     * Retourne le répertoire canonique uniquement s'il reste contenu dans le
     * repository et ne traverse aucun lien symbolique sous la racine.
     */
    public Path requireDirectory(Path candidate) throws IOException {
        Path contained = requireContained(candidate);
        rejectSymbolicLinkComponents(contained);
        Path real = contained.toRealPath();
        if (!real.startsWith(root)) {
            throw new UnsafeProjectPathException("Chemin réel hors repository : " + candidate);
        }
        if (!Files.isDirectory(real, LinkOption.NOFOLLOW_LINKS)) {
            throw new UnsafeProjectPathException("Répertoire absent ou invalide : " + repositoryPath(contained));
        }
        return real;
    }

    /** Refuse une jonction Windows qui sort du projet, ne mène à aucun répertoire ou mène à un de ses ancêtres. */
    public void requireTraversable(Path directory) throws IOException {
        if (isDanglingJunction(directory)) {
            throw new UnsafeProjectPathException(DANGLING_JUNCTION);
        }
        Path real = directory.toRealPath();
        if (real.equals(directory)) {
            return;
        }
        boolean safe = real.startsWith(root);
        for (Path ancestor = directory.getParent();
                safe && ancestor != null && ancestor.startsWith(root); ancestor = ancestor.getParent()) {
            safe = !ancestor.toRealPath().startsWith(real);
        }
        if (!safe) {
            throw new UnsafeProjectPathException(UNSAFE_DIRECTORY);
        }
    }

    /** Jonction Windows sans cible, en boucle ou vers un fichier : la parcourir échoue. */
    public static boolean isDanglingJunction(Path entry) throws IOException {
        if (!Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)
                || !Files.readAttributes(entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isOther()) {
            return false;
        }
        try {
            return !Files.readAttributes(entry, BasicFileAttributes.class).isDirectory();
        } catch (AccessDeniedException inaccessible) {
            return false; // La cible existe.
        } catch (IOException absentOrLooping) {
            return true;
        }
    }

    /** Relance {@code failure}, sauf si une telle jonction en est la cause. */
    public static void requireDanglingJunction(Path entry, IOException failure) throws IOException {
        if (!isDanglingJunction(entry)) {
            throw failure;
        }
    }

    /** Indique explicitement si le chemin contient un lien symbolique sous la racine. */
    boolean containsSymbolicLink(Path candidate) throws IOException {
        Path contained = requireContained(candidate);
        Path current = root;
        for (Path segment : root.relativize(contained)) {
            current = current.resolve(segment);
            if (Files.isSymbolicLink(current)) {
                return true;
            }
        }
        return false;
    }

    /** Chemin repository stable pour les diagnostics. */
    public String repositoryPath(Path candidate) {
        Path absolute = candidate.toAbsolutePath().normalize();
        if (!absolute.startsWith(root)) {
            return "[INTERNAL_PATH]";
        }
        return RepositoryPath.encode(root.relativize(absolute));
    }

    private Path requireContained(Path candidate) throws IOException {
        Objects.requireNonNull(candidate, "candidate");
        Path absolute = candidate.toAbsolutePath().normalize();
        // On Windows, toAbsolutePath() may preserve 8.3 short names (e.g. RUNNER~1)
        // that don't match the canonical root resolved via toRealPath() at construction.
        // Resolve without following symlinks so the prefix comparison is consistent.
        try {
            absolute = absolute.toRealPath(LinkOption.NOFOLLOW_LINKS);
        } catch (IOException ignored) {
            // Path does not exist yet; the caller's existence check will surface a clear error.
        }
        if (!absolute.startsWith(root)) {
            throw new UnsafeProjectPathException("Chemin hors repository : " + candidate.toAbsolutePath().normalize());
        }
        return absolute;
    }

    private void rejectSymbolicLinkComponents(Path candidate) throws IOException {
        Path current = root;
        for (Path segment : root.relativize(candidate)) {
            current = current.resolve(segment);
            if (Files.isSymbolicLink(current)) {
                throw new UnsafeProjectPathException("Lien symbolique interdit dans le repository : " + repositoryPath(current));
            }
        }
    }
}
