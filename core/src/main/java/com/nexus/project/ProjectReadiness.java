package com.nexus.project;

import java.util.Objects;

/** Invariant commun aux lectures d'un index publié. */
public final class ProjectReadiness {
    private ProjectReadiness() { }

    public static ProjectDescriptor requireReady(ProjectDescriptor project) {
        Objects.requireNonNull(project, "project");
        if (project.indexStatus() != IndexStatus.READY) {
            throw new ProjectNotReadyException(project.id(), project.indexStatus());
        }
        return project;
    }
}
