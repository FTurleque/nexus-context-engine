package com.nexus.security;

import com.nexus.paths.RepositoryPath;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;

/** Échec sur une entrée du projet, nommée par son chemin relatif et sans chemin absolu. */
public final class ProjectReadException extends IOException {

    private static final PublicDiagnosticPolicy DIAGNOSTICS = PublicDiagnosticPolicy.internal();

    private final String problem;
    private final String repositoryPath;
    private final String reason;

    private ProjectReadException(String problem, String repositoryPath, String reason, IOException cause) {
        super(text(problem, new RepositoryPath(repositoryPath).value(), reason), cause);
        this.problem = problem;
        this.repositoryPath = repositoryPath;
        this.reason = reason;
    }

    /** Lecture en échec : la raison n'est reprise que si elle ne contient pas de chemin absolu. */
    public static ProjectReadException named(String repositoryPath, IOException cause) {
        return new ProjectReadException("Lecture impossible dans le projet", repositoryPath, reason(cause), cause);
    }

    /**
     * Entrée lisible, mais refusée par un contrôle.
     *
     * @param problem texte fixe, sans chemin
     * @param reason précision, ou {@code null}
     */
    public static ProjectReadException refused(String problem, String repositoryPath, String reason) {
        return new ProjectReadException(problem, repositoryPath, reason, null);
    }

    /**
     * Texte public : le chemin suit {@link PublicProjectPathPolicy}, comme tout chemin rendu ; le reste, qui
     * est du texte libre, suit {@link PublicDiagnosticPolicy}.
     */
    public String publicMessage() {
        return text(DIAGNOSTICS.text(problem),
                PublicProjectPathPolicy.expose(new RepositoryPath(repositoryPath)), DIAGNOSTICS.text(reason));
    }

    private static String text(String problem, String path, String reason) {
        return problem + " : " + path + (reason == null ? "" : " (" + reason + ")");
    }

    private static String reason(IOException cause) {
        if (cause instanceof AccessDeniedException) {
            return "accès refusé";
        }
        String reason = PublicDiagnosticPolicy.causeMessage(cause);
        if (cause instanceof FileSystemException failure) {
            reason = failure.getReason() == null ? cause.getClass().getSimpleName() : failure.getReason();
        }
        return reason.equals(DIAGNOSTICS.text(reason)) ? reason : null;
    }
}
