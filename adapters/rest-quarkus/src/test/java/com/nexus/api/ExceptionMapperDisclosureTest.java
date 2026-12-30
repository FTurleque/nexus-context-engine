package com.nexus.api;

import com.nexus.context.ContextRequest;
import com.nexus.index.IndexingCapacityExceededException;
import com.nexus.search.QueryPolicy;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExceptionMapperDisclosureTest {

    private static final String UNSUPPORTED_CONSTRAINTS = ContextRequest.UNSUPPORTED_CONSTRAINTS_MESSAGE;

    @Test
    void ioMapperDoesNotExposeInternalExceptionMessage() {
        String internal = "C:\\private\\workspace\\secret.txt";

        try (Response response = new IOExceptionMapper().toResponse(new IOException(internal))) {
            ApiModels.ErrorResponse entity = (ApiModels.ErrorResponse) response.getEntity();
            assertEquals(500, response.getStatus());
            assertEquals("io_error", entity.error());
            assertFalse(entity.message().contains(internal));
        }
    }

    @Test
    void internalErrorBodiesOnlyGainAnOpaqueCorrelationId() throws Exception {
        String internal = "C:\\private\\workspace\\secret.txt";
        // Jackson 3 ne lève plus sur un bean vide : FAIL_ON_EMPTY_BEANS évite une assertion d'absence vide.
        tools.jackson.databind.ObjectMapper mapper = tools.jackson.databind.json.JsonMapper.builder()
                .enable(tools.jackson.databind.SerializationFeature.FAIL_ON_EMPTY_BEANS).build();

        try (Response io = new IOExceptionMapper().toResponse(new IOException(internal));
                Response state = new IllegalStateExceptionMapper().toResponse(new IllegalStateException(internal))) {
            for (Response response : java.util.List.of(io, state)) {
                String body = mapper.writeValueAsString(response.getEntity());
                assertEquals(500, response.getStatus());
                assertFalse(body.contains("secret.txt"), body);
                assertFalse(body.contains("stackTrace"), body);
                assertFalse(body.contains("IOException"), body);
                assertFalse(body.contains("IllegalStateException"), body);
                String correlationId = mapper.readTree(body).path("correlationId").asText();
                assertEquals(correlationId, java.util.UUID.fromString(correlationId).toString());
            }
        }
    }

    @Test
    void invalidArgumentMapperDoesNotExposeInternalValidationMessage() {
        String internal = "/srv/internal/project/path";

        try (Response response = new IllegalArgumentExceptionMapper()
                .toResponse(new IllegalArgumentException(internal))) {
            ApiModels.ErrorResponse entity = (ApiModels.ErrorResponse) response.getEntity();
            assertEquals(400, response.getStatus());
            assertEquals("bad_request", entity.error());
            assertFalse(entity.message().contains(internal));
        }
    }

    @Test
    void invalidArgumentMapperPreservesAllowlistedPublicValidationMessage() {
        try (Response response = new IllegalArgumentExceptionMapper()
                .toResponse(new IllegalArgumentException(UNSUPPORTED_CONSTRAINTS))) {
            ApiModels.ErrorResponse entity = (ApiModels.ErrorResponse) response.getEntity();
            assertEquals(400, response.getStatus());
            assertEquals("bad_request", entity.error());
            assertEquals(UNSUPPORTED_CONSTRAINTS, entity.message());
        }
    }

    @Test
    void invalidArgumentMapperGivesTheMessageOfAnOversizedQuery() {
        String query = "a".repeat(QueryPolicy.MAX_QUERY_UTF8_BYTES + 1);
        IllegalArgumentException oversized = assertThrows(IllegalArgumentException.class,
                () -> QueryPolicy.normalize(query));

        try (Response response = new IllegalArgumentExceptionMapper().toResponse(oversized)) {
            ApiModels.ErrorResponse entity = (ApiModels.ErrorResponse) response.getEntity();
            assertEquals(400, response.getStatus());
            assertEquals("bad_request", entity.error());
            assertEquals("La requête dépasse la limite de 16384 octets UTF-8"
                    + " (taille mesurée ou minimale 16385 octets)", entity.message());
        }
    }

    @Test
    void anOrdinaryArgumentErrorImitatingTheOversizedQueryMessageStaysGeneric() {
        String forged = "La requête dépasse la limite de " + QueryPolicy.MAX_QUERY_UTF8_BYTES
                + " octets UTF-8 (taille mesurée ou minimale 16386 octets)";

        try (Response response = new IllegalArgumentExceptionMapper()
                .toResponse(new IllegalArgumentException(forged))) {
            ApiModels.ErrorResponse entity = (ApiModels.ErrorResponse) response.getEntity();
            assertEquals(400, response.getStatus());
            assertEquals("Requête invalide", entity.message());
        }
    }

    @Test
    void indexingCapacityMapsToRetryableServiceUnavailable() {
        try (Response response = new IndexingCapacityExceededExceptionMapper()
                .toResponse(new IndexingCapacityExceededException(2))) {
            ApiModels.ErrorResponse entity = (ApiModels.ErrorResponse) response.getEntity();
            assertEquals(503, response.getStatus());
            assertEquals("1", response.getHeaderString("Retry-After"));
            assertEquals("indexing_busy", entity.error());
        }
    }
}
