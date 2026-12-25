package com.nexus.security;

import com.nexus.config.NexusPaths;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;

/**
 * Suppression d'un répertoire persistant sous {@code NEXUS_HOME}, sans jamais suivre de lien.
 *
 * <p>Le chemin est revalidé composant par composant comme par {@link PrivateStoragePolicy} : un
 * composant symbolique ou une jonction Windows est refusé avant toute suppression. Un lien rencontré
 * dans l'arborescence est supprimé comme lien ; sa cible n'est ni lue ni modifiée.</p>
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
            throw new IOException("Refus d'un répertoire NEXUS symbolique : " + home);
        }
        Path current = home;
        for (Path segment : home.relativize(normalized)) {
            current = current.resolve(segment);
            BasicFileAttributes attributes = attributesOrNull(current);
            if (attributes == null) {
                return;
            }
            if (attributes.isSymbolicLink() || attributes.isOther()) {
                throw new IOException("Refus d'un répertoire NEXUS symbolique : " + current);
            }
            if (!attributes.isDirectory()) {
                throw new IOException("Répertoire NEXUS attendu : " + current);
            }
        }
    }

    /**
     * Supprime {@code directory} et son contenu ; un répertoire absent n'est pas une erreur. Un
     * échec sur une entrée n'arrête pas la suppression des autres : le premier est levé à la fin.
     */
    public static void deleteDirectory(NexusPaths paths, Path directory) throws IOException {
        requireDeletable(paths, directory);
        IOException failure = deleteTree(directory.toAbsolutePath().normalize());
        if (failure != null) {
            throw failure;
        }
    }

    private static IOException deleteTree(Path path) {
        IOException failure = null;
        try {
            BasicFileAttributes attributes = attributesOrNull(path);
            if (attributes == null) {
                return null;
            }
            // Une jonction Windows est « répertoire » et « autre » : elle est supprimée, jamais parcourue.
            if (attributes.isDirectory() && !attributes.isOther()) {
                failure = deleteChildren(path);
            }
            if (failure == null) {
                Files.deleteIfExists(path);
            }
        } catch (IOException exception) {
            failure = exception;
        }
        return failure;
    }

    private static IOException deleteChildren(Path directory) throws IOException {
        IOException failure = null;
        try (DirectoryStream<Path> children = Files.newDirectoryStream(directory)) {
            for (Path child : children) {
                IOException childFailure = deleteTree(child);
                if (failure == null) {
                    failure = childFailure;
                }
            }
        } catch (DirectoryIteratorException iteration) {
            throw iteration.getCause();
        }
        return failure;
    }

    private static BasicFileAttributes attributesOrNull(Path path) throws IOException {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException absent) {
            return null;
        }
    }
}
