package com.nexus.api;

import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Le mapper générique ne rend que le {@code 500} : il ne lit jamais le texte d'un message. Les
 * conflits d'état ont leurs mappers par type ({@code ProjectNotReadyExceptionMapperTest},
 * {@code ProjectIndexBusyExceptionMapperTest}).
 */
class IllegalStateExceptionMapperTest {

    @Test
    void unknownIllegalStateRemainsSanitizedInternalFailure() {
        String internal = "C:\\private\\state\\secret.txt";

        try (Response response = new IllegalStateExceptionMapper().toResponse(
                new IllegalStateException(internal))) {
            ApiModels.ErrorResponse entity = (ApiModels.ErrorResponse) response.getEntity();
            assertEquals(500, response.getStatus());
            assertEquals("internal_state_error", entity.error());
            assertFalse(entity.message().contains(internal));
            assertNotNull(entity.correlationId());
        }
    }

    @Test
    void anErrorThatImitatesAProjectNotReadyMessageStaysAnInternalFailure() {
        try (Response response = new IllegalStateExceptionMapper().toResponse(
                new IllegalStateException("Le projet demo n'est pas READY (état NOT_INDEXED)"))) {
            ApiModels.ErrorResponse entity = (ApiModels.ErrorResponse) response.getEntity();
            assertEquals(500, response.getStatus());
            assertEquals("internal_state_error", entity.error());
        }
    }

    @Test
    void anErrorThatImitatesAnIndexBusyMessageStaysAnInternalFailure() {
        try (Response response = new IllegalStateExceptionMapper().toResponse(new IllegalStateException(
                "Une mutation d'index est déjà en cours pour le projet " + UUID.randomUUID()))) {
            ApiModels.ErrorResponse entity = (ApiModels.ErrorResponse) response.getEntity();
            assertEquals(500, response.getStatus());
            assertEquals("internal_state_error", entity.error());
            assertEquals(null, response.getHeaderString("Retry-After"));
        }
    }
}
