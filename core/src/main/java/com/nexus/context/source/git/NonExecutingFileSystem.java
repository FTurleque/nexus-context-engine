package com.nexus.context.source.git;

import org.eclipse.jgit.util.FS;
import org.eclipse.jgit.util.FS_POSIX;
import org.eclipse.jgit.util.FS_Win32;
import org.eclipse.jgit.util.SystemReader;

/**
 * Système de fichiers JGit qui ne lance aucune commande définie par un dépôt.
 *
 * <p>Les filtres et les hooks de JGit passent tous par {@code runInShell} : le refus précède la
 * création du processus. Il est non contrôlé, car JGit avale les {@code IOException} levées pendant
 * la lecture d'un fichier filtré et le déclarerait modifié sans rien signaler.</p>
 */
final class NonExecutingFileSystem {

    /** Commande qu'un dépôt demandait de lancer ; le message ne nomme ni commande ni chemin. */
    static final class ExternalCommandRefusedException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        ExternalCommandRefusedException() {
            super("commande externe refusée");
        }
    }

    private NonExecutingFileSystem() {
    }

    static FS create() {
        return SystemReader.getInstance().isWindows() ? new Windows() : new Posix();
    }

    /** Vrai si la chaîne des causes contient un refus : JGit peut l'envelopper. */
    static boolean isRefusal(Throwable failure) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current instanceof ExternalCommandRefusedException) {
                return true;
            }
        }
        return false;
    }

    private static final class Posix extends FS_POSIX {
        @Override
        public ProcessBuilder runInShell(String command, String[] arguments) {
            throw new ExternalCommandRefusedException();
        }

        @Override
        public FS newInstance() {
            return new Posix();
        }
    }

    private static final class Windows extends FS_Win32 {
        @Override
        public ProcessBuilder runInShell(String command, String[] arguments) {
            throw new ExternalCommandRefusedException();
        }

        @Override
        public FS newInstance() {
            return new Windows();
        }
    }
}
