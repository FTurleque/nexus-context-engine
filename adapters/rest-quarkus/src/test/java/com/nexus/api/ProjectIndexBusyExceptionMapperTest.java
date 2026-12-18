package com.nexus.api;

import com.nexus.index.lock.ProjectIndexBusyException;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ProjectIndexBusyExceptionMapperTest {

    @Test
    void mapsTheTypedErrorToARetryableConflictWithoutTheProjectId() {
        UUID projectId = UUID.randomUUID();

        try (Response response = new ProjectIndexBusyExceptionMapper().toResponse(
                new ProjectIndexBusyException(projectId))) {
            ApiModels.ErrorResponse entity = (ApiModels.ErrorResponse) response.getEntity();
            assertEquals(409, response.getStatus());
            assertEquals("1", response.getHeaderString("Retry-After"));
            assertEquals("project_index_busy", entity.error());
            assertFalse(entity.message().contains(projectId.toString()));
        }
    }
}
