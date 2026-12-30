package com.nexus.api;

import com.nexus.api.ApiModels.ContextComparisonRequest;
import com.nexus.application.NexusApplication;
import com.nexus.exposure.PublicOutput;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

/** Comparaison sans état de deux sorties de contexte : ni service, ni projet, ni index. */
@Path("/api/v1/context")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class ContextComparisonResource {

    @POST
    @Path("/compare")
    public PublicOutput.ContextComparison compare(ContextComparisonRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Le corps de la requête est obligatoire");
        }
        return NexusApplication.compareContexts(request.before(), request.after());
    }
}
