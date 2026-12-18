package com.nexus.index.lock;

import java.util.Objects;
import java.util.UUID;

/**
 * Levée quand une mutation d'index est déjà en cours pour le projet visé.
 *
 * <p>Sous-classe d'{@link IllegalStateException} : tout appelant qui attrape ce type garde son
 * comportement. Les adaptateurs la distinguent par son type, jamais par son message, qui reste
 * interne (il nomme le projet). Aucun verrou n'est tenu quand elle sort.</p>
 */
public final class ProjectIndexBusyException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    private final UUID projectId;

    public ProjectIndexBusyException(UUID projectId) {
        super("Une mutation d'index est déjà en cours pour le projet " + Objects.requireNonNull(projectId, "projectId"));
        this.projectId = projectId;
    }

    public UUID projectId() {
        return projectId;
    }
}
