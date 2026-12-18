package com.nexus.api;

import com.nexus.api.ApiModels.ErrorResponse;
import com.nexus.project.ProjectNotReadyException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

/**
 * Signale un projet non {@code READY} par le type de l'erreur du cœur : {@code 409 project_not_ready},
 * sans {@code Retry-After}, sans identifiant ni état interne du projet. Un conflit de cycle de vie
 * attendu n'est pas journalisé comme une erreur interne.
 */
@Provider
public class ProjectNotReadyExceptionMapper implements ExceptionMapper<ProjectNotReadyException> {

    @Override
    public Response toResponse(ProjectNotReadyException exception) {
        return Response.status(Response.Status.CONFLICT)
                .type(MediaType.APPLICATION_JSON)
                .entity(new ErrorResponse(
                        "project_not_ready",
                        "Le projet n'est pas prêt pour cette opération"))
                .build();
    }
}
