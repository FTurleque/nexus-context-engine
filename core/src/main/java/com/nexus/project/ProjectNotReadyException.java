package com.nexus.project;

import java.util.Objects;
import java.util.UUID;

/**
 * Levée quand une opération exige un projet {@link IndexStatus#READY} et que le projet ne l'est pas, ou
 * quand son index lexical vient d'une autre version : dans les deux cas, une indexation le rend servable.
 *
 * <p>Sous-classe d'{@link IllegalStateException} : tout appelant qui attrape ce type garde son
 * comportement. Les adaptateurs la distinguent par son type, jamais par son message, qui reste
 * interne (il nomme le projet et son état).</p>
 */
public final class ProjectNotReadyException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    private final UUID projectId;
    private final IndexStatus status;

    public ProjectNotReadyException(UUID projectId, IndexStatus status) {
        this("Le projet " + Objects.requireNonNull(projectId, "projectId")
                + " n'est pas READY (état " + Objects.requireNonNull(status, "status") + ")", projectId, status);
    }

    private ProjectNotReadyException(String message, UUID projectId, IndexStatus status) {
        super(message);
        this.projectId = projectId;
        this.status = status;
    }

    /** Projet {@code READY} dont l'index lexical porte une autre version d'analyse ou de redaction. */
    public static ProjectNotReadyException incompatibleLexicalIndex(UUID projectId) {
        return new ProjectNotReadyException(
                "L'index lexical du projet " + Objects.requireNonNull(projectId, "projectId")
                        + " vient d'une autre version de NEXUS : réindexer le projet avec « nexus index »",
                projectId, IndexStatus.READY);
    }

    public UUID projectId() {
        return projectId;
    }

    public IndexStatus status() {
        return status;
    }
}
