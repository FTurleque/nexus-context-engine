package com.nexus.index.scan;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.AccessMode;
import java.nio.file.FileSystemException;
import java.nio.file.Path;

/**
 * Reconnaît le refus d'accès à une entrée, qui n'écarte qu'elle ; toute autre erreur est un échec du projet.
 *
 * @param windows vrai quand le système de fichiers du projet suit les règles de Windows
 */
record UnreadableEntryPolicy(boolean windows) {

    static UnreadableEntryPolicy of(Path projectRoot) {
        return new UnreadableEntryPolicy("\\".equals(projectRoot.getFileSystem().getSeparator()));
    }

    /** Refus de lire les attributs d'une entrée ou la liste d'un répertoire. */
    boolean refusesAccess(Path entry, IOException failure) {
        return failure instanceof AccessDeniedException denied && names(entry, denied);
    }

    /**
     * Refus d'ouvrir le contenu d'un fichier. Sous Windows, le JDK signale un fichier ouvert sans partage par
     * une {@link FileSystemException} simple, à l'ouverture seulement : une erreur de lecture est une
     * {@code IOException}. Ailleurs, la même classe peut signaler un manque de descripteurs ou une panne du
     * disque.
     */
    boolean refusesOpening(Path file, IOException failure) {
        return refusesAccess(file, failure)
                || (windows && failure.getClass() == FileSystemException.class
                && names(file, (FileSystemException) failure));
    }

    /**
     * Sous POSIX, un répertoire peut être listé sans que ses entrées soient accessibles : chacune serait
     * refusée, et la racine viderait l'index. Toute autre erreur est un échec du projet.
     */
    boolean refusesTraversal(Path directory) throws IOException {
        if (windows) {
            return false;
        }
        try {
            directory.getFileSystem().provider().checkAccess(directory, AccessMode.EXECUTE);
            return false;
        } catch (AccessDeniedException denied) {
            return true;
        }
    }

    /**
     * L'ouverture traverse chaque répertoire depuis la racine du système. Un ancêtre refusé toucherait tous
     * les fichiers à la fois et viderait l'index : le refus ne compte que s'il porte sur l'entrée elle-même.
     */
    private static boolean names(Path entry, FileSystemException refusal) {
        String refused = refusal.getFile();
        return refused != null
                && entry.getFileName().equals(entry.getFileSystem().getPath(refused).getFileName());
    }
}
