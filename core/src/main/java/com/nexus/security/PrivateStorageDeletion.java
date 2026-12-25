package com.nexus.security;

import com.nexus.config.NexusPaths;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * Suppression d'un répertoire persistant sous {@code NEXUS_HOME}, sans jamais suivre de lien.
 *
 * <p>Le chemin est revalidé composant par composant comme par {@link PrivateStoragePolicy} : un
 * composant symbolique ou une jonction Windows est refusé avant toute suppression. Un lien rencontré
 * dans l'arborescence est supprimé comme lien ; sa cible n'est ni lue ni modifiée.</p>
 *
 * <p>Quand le provider de fichiers expose {@link SecureDirectoryStream}, le parcours et les
 * suppressions sont relatifs à des descripteurs de répertoire ouverts sans suivre de lien depuis
 * {@code NEXUS_HOME}, dont l'identité est comparée avant et après l'ouverture : une substitution
 * concurrente ne les redirige pas. Le parent de {@code NEXUS_HOME} n'est jamais ouvert. Sinon (Windows NTFS), l'identité du répertoire et de
 * ses ancêtres est relevée avant l'ouverture, puis revalidée après l'ouverture et avant chaque entrée
 * supprimée. Ce repli reste best-effort, comme celui de {@link SafeFileIO} (SEC-0082) : une
 * substitution faite entre la dernière revalidation et la suppression, ou restaurée avant la
 * revalidation (ABA), n'est pas détectée.</p>
 *
 * <p>Les messages nomment un répertoire relativement à {@code NEXUS_HOME}, sans chemin absolu.</p>
 */
public final class PrivateStorageDeletion {

    private PrivateStorageDeletion() {
    }

    /**
     * Vérifie sans rien supprimer que {@code directory} est un descendant strict de
     * {@code NEXUS_HOME} dont chaque composant existant est un répertoire réel.
     *
     * @throws IOException si le chemin sort du stockage, le désigne lui-même ou traverse un lien
     */
    public static void requireDeletable(NexusPaths paths, Path directory) throws IOException {
        Path home = Objects.requireNonNull(paths, "paths").home();
        Path normalized = PrivateStoragePolicy.requireInsideHome(home, directory);
        if (normalized.equals(home)) {
            throw new IOException("Refus de supprimer NEXUS_HOME");
        }
        if (Files.isSymbolicLink(home)) {
            throw new IOException("Refus d'un répertoire NEXUS symbolique : NEXUS_HOME");
        }
        Path current = home;
        for (Path segment : home.relativize(normalized)) {
            current = current.resolve(segment);
            BasicFileAttributes attributes;
            try {
                attributes = attributesOrNull(current);
            } catch (IOException unreadable) {
                throw new IOException("Répertoire NEXUS illisible : " + publicName(paths, current), unreadable);
            }
            if (attributes == null) {
                return;
            }
            if (attributes.isSymbolicLink() || attributes.isOther()) {
                throw new IOException("Refus d'un répertoire NEXUS symbolique : " + publicName(paths, current));
            }
            if (!attributes.isDirectory()) {
                throw new IOException("Répertoire NEXUS attendu : " + publicName(paths, current));
            }
        }
    }

    /** Nom publiable d'un chemin du stockage : {@code NEXUS_HOME/…}, séparé par des barres obliques. */
    public static String publicName(NexusPaths paths, Path path) throws IOException {
        Path home = Objects.requireNonNull(paths, "paths").home();
        Path relative = home.relativize(PrivateStoragePolicy.requireInsideHome(home, path));
        return StreamSupport.stream(relative.spliterator(), false).map(Path::toString)
                .collect(Collectors.joining("/", "NEXUS_HOME/", ""));
    }

    /**
     * Supprime {@code directory} et son contenu ; un répertoire absent n'est pas une erreur. Un
     * échec sur une entrée n'arrête pas la suppression des autres : le premier est levé à la fin.
     */
    public static void deleteDirectory(NexusPaths paths, Path directory) throws IOException {
        deleteDirectory(paths, directory, Files::newDirectoryStream);
    }

    /** Variante du package : les tests observent ou perturbent chaque ouverture de répertoire. */
    static void deleteDirectory(NexusPaths paths, Path directory, DirectoryOpener opener) throws IOException {
        requireDeletable(paths, directory);
        Path target = directory.toAbsolutePath().normalize();
        if (attributesOrNull(target) == null) {
            return;
        }
        Path home = paths.home();
        DirectoryIdentity homeIdentity = DirectoryIdentity.of(home, attributesOrNull(home));
        IOException failure;
        try (DirectoryStream<Path> homeStream = opener.open(home)) {
            homeIdentity.revalidate(home);
            if (homeStream instanceof SecureDirectoryStream<Path> secureHome) {
                homeIdentity.requireSame(secureHome);
                failure = deleteSecurely(secureHome, home.relativize(target));
            } else {
                failure = deleteTree(target, opener);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    @FunctionalInterface
    interface DirectoryOpener {
        DirectoryStream<Path> open(Path directory) throws IOException;
    }

    /** Descend jusqu'au parent de l'entrée sans suivre de lien, puis supprime l'entrée. */
    private static IOException deleteSecurely(SecureDirectoryStream<Path> directory, Path relative) {
        if (relative.getNameCount() == 1) {
            return deleteEntry(directory, relative);
        }
        try (SecureDirectoryStream<Path> child =
                directory.newDirectoryStream(relative.getName(0), LinkOption.NOFOLLOW_LINKS)) {
            return deleteSecurely(child, relative.subpath(1, relative.getNameCount()));
        } catch (IOException exception) {
            return exception;
        }
    }

    private static IOException deleteEntry(SecureDirectoryStream<Path> parent, Path name) {
        try {
            BasicFileAttributes attributes = parent
                    .getFileAttributeView(name, BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS)
                    .readAttributes();
            if (!attributes.isDirectory()) {
                parent.deleteFile(name);
                return null;
            }
            IOException failure = null;
            try (SecureDirectoryStream<Path> children =
                    parent.newDirectoryStream(name, LinkOption.NOFOLLOW_LINKS)) {
                for (Path child : children) {
                    failure = firstOf(failure, deleteEntry(children, child.getFileName()));
                }
            }
            if (failure == null) {
                parent.deleteDirectory(name);
            }
            return failure;
        } catch (NoSuchFileException alreadyDeleted) {
            return null;
        } catch (DirectoryIteratorException iteration) {
            return iteration.getCause();
        } catch (IOException exception) {
            return exception;
        }
    }

    /**
     * Repli par chemins, sans {@link SecureDirectoryStream}. Visible du package pour que les tests
     * l'exercent avec une ouverture qui substitue le répertoire, quel que soit le provider.
     *
     * @return le premier échec, ou {@code null}
     */
    static IOException deleteTree(Path path, DirectoryOpener opener) {
        IOException failure = null;
        try {
            BasicFileAttributes attributes = attributesOrNull(path);
            if (attributes == null) {
                return null;
            }
            // Une jonction Windows est « répertoire » et « autre » : elle est supprimée, jamais parcourue.
            if (attributes.isDirectory() && !attributes.isOther()) {
                failure = deleteChildren(path, DirectoryIdentity.of(path, attributes), opener);
            }
            if (failure == null) {
                Files.deleteIfExists(path);
            }
        } catch (IOException exception) {
            failure = exception;
        }
        return failure;
    }

    private static IOException deleteChildren(
            Path directory, DirectoryIdentity identity, DirectoryOpener opener) throws IOException {
        IOException failure = null;
        try (DirectoryStream<Path> children = opener.open(directory)) {
            for (Path child : children) {
                identity.revalidate(directory);
                failure = firstOf(failure, deleteTree(child, opener));
            }
        } catch (DirectoryIteratorException iteration) {
            throw iteration.getCause();
        }
        return failure;
    }

    private static IOException firstOf(IOException previous, IOException next) {
        return previous == null ? next : previous;
    }

    private static BasicFileAttributes attributesOrNull(Path path) throws IOException {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException absent) {
            return null;
        }
    }

    /**
     * Identité d'un répertoire avant son ouverture. {@code realPath} suit les liens : il change si le
     * répertoire ou l'un de ses ancêtres est remplacé par un lien ou une jonction.
     */
    private record DirectoryIdentity(Path realPath, Object fileKey, boolean reparsePoint) {

        static DirectoryIdentity of(Path directory, BasicFileAttributes attributes) throws IOException {
            return new DirectoryIdentity(directory.toRealPath(), attributes.fileKey(), attributes.isOther());
        }

        void revalidate(Path directory) throws IOException {
            BasicFileAttributes attributes = attributesOrNull(directory);
            if (attributes == null || !attributes.isDirectory() || attributes.isOther() != reparsePoint
                    || !realPath.equals(directory.toRealPath())
                    || (fileKey != null && !fileKey.equals(attributes.fileKey()))) {
                throw replaced(directory);
            }
        }

        /** Compare le répertoire réellement ouvert, que son chemin ait été rétabli ou non depuis. */
        void requireSame(SecureDirectoryStream<Path> opened) throws IOException {
            Object openedKey = opened.getFileAttributeView(BasicFileAttributeView.class).readAttributes().fileKey();
            if (fileKey != null && !fileKey.equals(openedKey)) {
                throw replaced(realPath);
            }
        }

        private static IOException replaced(Path directory) {
            return new IOException("Répertoire NEXUS remplacé pendant sa suppression : " + directory.getFileName());
        }
    }
}
