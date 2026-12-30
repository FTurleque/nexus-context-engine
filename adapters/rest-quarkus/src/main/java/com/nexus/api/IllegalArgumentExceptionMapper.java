package com.nexus.api;

import com.nexus.api.ApiModels.ErrorResponse;
import com.nexus.context.ContextRequest;
import com.nexus.search.OversizedQueryException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

@Provider
public class IllegalArgumentExceptionMapper implements ExceptionMapper<IllegalArgumentException> {

    private static final String UNSUPPORTED_CONSTRAINTS = ContextRequest.UNSUPPORTED_CONSTRAINTS_MESSAGE;

    @Override
    public Response toResponse(IllegalArgumentException exception) {
        return Response.status(Response.Status.BAD_REQUEST)
                .type(MediaType.APPLICATION_JSON)
                .entity(new ErrorResponse("bad_request", publicMessage(exception)))
                .build();
    }

    private static String publicMessage(IllegalArgumentException exception) {
        if (UNSUPPORTED_CONSTRAINTS.equals(exception.getMessage())) {
            return UNSUPPORTED_CONSTRAINTS;
        }
        if (exception instanceof OversizedQueryException) {
            return exception.getMessage();
        }
        return "Requête invalide";
    }
}
