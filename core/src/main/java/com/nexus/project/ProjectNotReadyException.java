package com.nexus.project;

import java.util.Objects;
import java.util.UUID;

/**
 * Levée quand une opération exige un projet {@link IndexStatus#READY} et que le projet ne l'est pas.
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
        super("Le projet " + Objects.requireNonNull(projectId, "projectId")
                + " n'est pas READY (état " + Objects.requireNonNull(status, "status") + ")");
        this.projectId = projectId;
        this.status = status;
    }

    public UUID projectId() {
        return projectId;
    }

    public IndexStatus status() {
        return status;
    }
}
