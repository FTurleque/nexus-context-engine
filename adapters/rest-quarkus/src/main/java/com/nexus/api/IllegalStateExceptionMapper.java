package com.nexus.api;

import com.nexus.api.ApiModels.ErrorResponse;
import com.nexus.application.InternalFailureTrace;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

/**
 * Répond {@code 500 internal_state_error} à toute {@link IllegalStateException} qu'aucun mapper plus
 * précis ne prend en charge.
 *
 * <p>Les conflits d'état attendus du cœur ont leur type ({@code ProjectNotReadyException},
 * {@code ProjectIndexBusyException}, {@code IndexingCapacityExceededException}) et leur mapper : ce
 * mapper ne lit jamais le texte d'un message. L'erreur est journalisée côté serveur avec un
 * identifiant de corrélation renvoyé au client ; le message public reste stable.</p>
 */
@Provider
public class IllegalStateExceptionMapper implements ExceptionMapper<IllegalStateException> {

    @Override
    public Response toResponse(IllegalStateException exception) {
        InternalFailureTrace.Trace trace = InternalFailureTrace.log(
                System.Logger.Level.ERROR, "internal_state_error", exception);
        return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                .type(MediaType.APPLICATION_JSON)
                .entity(new ErrorResponse(
                        "internal_state_error",
                        "Une erreur interne d'état s'est produite",
                        trace.correlationId()))
                .build();
    }
}
