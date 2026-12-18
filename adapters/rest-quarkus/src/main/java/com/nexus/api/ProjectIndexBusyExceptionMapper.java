package com.nexus.api;

import com.nexus.api.ApiModels.ErrorResponse;
import com.nexus.index.lock.ProjectIndexBusyException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

/**
 * Signale une mutation d'index déjà en cours par le type de l'erreur du cœur : {@code 409
 * project_index_busy} avec {@code Retry-After: 1}, sans identifiant du projet. Un conflit de cycle de
 * vie attendu n'est pas journalisé comme une erreur interne.
 */
@Provider
public class ProjectIndexBusyExceptionMapper implements ExceptionMapper<ProjectIndexBusyException> {

    @Override
    public Response toResponse(ProjectIndexBusyException exception) {
        return Response.status(Response.Status.CONFLICT)
                .type(MediaType.APPLICATION_JSON)
                .header("Retry-After", "1")
                .entity(new ErrorResponse(
                        "project_index_busy",
                        "Une mutation d'index est déjà en cours pour ce projet"))
                .build();
    }
}
