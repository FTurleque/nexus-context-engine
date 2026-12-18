package com.nexus.api;

import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectNotReadyException;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class ProjectNotReadyExceptionMapperTest {

    @Test
    void mapsTheTypedErrorToAConflictWithoutRetryAfterNorInternalState() {
        UUID projectId = UUID.randomUUID();

        try (Response response = new ProjectNotReadyExceptionMapper().toResponse(
                new ProjectNotReadyException(projectId, IndexStatus.NOT_INDEXED))) {
            ApiModels.ErrorResponse entity = (ApiModels.ErrorResponse) response.getEntity();
            assertEquals(409, response.getStatus());
            assertNull(response.getHeaderString("Retry-After"));
            assertEquals("project_not_ready", entity.error());
            assertEquals("Le projet n'est pas prêt pour cette opération", entity.message());
            assertFalse(entity.message().contains(projectId.toString()));
            assertFalse(entity.message().contains("NOT_INDEXED"));
        }
    }
}
