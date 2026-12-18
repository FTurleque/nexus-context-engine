package com.nexus.mcp;

import com.nexus.index.lock.ProjectIndexBusyException;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectNotReadyException;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class NexusMcpErrorSanitizationTest {

    @Test
    void preservesActionableValidationMessages() {
        assertEquals(
                "limit doit être inférieur ou égal à 500",
                NexusMcpTools.publicErrorMessage(new IllegalArgumentException(
                        "limit doit être inférieur ou égal à 500")));
    }

    @Test
    void hidesInternalIoDetailsFromClient() {
        String message = NexusMcpTools.publicErrorMessage(new IOException(
                "sqlite failure at /home/user/.nexus/index.db token=secret"));

        assertEquals("Erreur interne NEXUS", message);
        assertFalse(message.contains("/home/user"));
        assertFalse(message.contains("secret"));
    }

    @Test
    void hidesInternalStateDetailsFromClient() {
        String message = NexusMcpTools.publicErrorMessage(new IllegalStateException(
                "project demo is not READY because internal provider x failed"));

        assertEquals("Opération NEXUS indisponible dans l'état courant", message);
        assertFalse(message.contains("provider"));
    }

    @Test
    void projectNotReadyHasItsOwnCodeAndAPublicMessageWithoutIdentifierNorState() {
        UUID projectId = UUID.randomUUID();
        Exception notReady = new ProjectNotReadyException(projectId, IndexStatus.NOT_INDEXED);

        assertEquals("project_not_ready", NexusMcpTools.errorCode(notReady));
        String message = NexusMcpTools.publicErrorMessage(notReady);
        assertEquals("Le projet n'est pas prêt pour cette opération", message);
        assertFalse(message.contains(projectId.toString()));
        assertFalse(message.contains("NOT_INDEXED"));
    }

    @Test
    void concurrentIndexMutationHasItsOwnCodeAndAPublicMessageWithoutIdentifier() {
        UUID projectId = UUID.randomUUID();
        Exception busy = new ProjectIndexBusyException(projectId);

        assertEquals("project_index_busy", NexusMcpTools.errorCode(busy));
        String message = NexusMcpTools.publicErrorMessage(busy);
        assertEquals("Une mutation d'index est déjà en cours pour ce projet", message);
        assertFalse(message.contains(projectId.toString()));
    }

    @Test
    void theIntraProcessIndexingRefusalHasTheSameCodeAndPublicMessage() {
        UUID projectId = UUID.randomUUID();
        // Message interne du refus d'indexation concurrente de ProjectIndexingService : il ne sort jamais.
        Exception refusal = new ProjectIndexBusyException(
                projectId, "Une indexation est déjà en cours pour le projet " + projectId);

        assertEquals("project_index_busy", NexusMcpTools.errorCode(refusal));
        String message = NexusMcpTools.publicErrorMessage(refusal);
        assertEquals("Une mutation d'index est déjà en cours pour ce projet", message);
        assertFalse(message.contains(projectId.toString()));
    }

    @Test
    void otherStateErrorsKeepTheGenericCodeWhateverTheirText() {
        Exception imitation = new IllegalStateException(
                "Une mutation d'index est déjà en cours pour le projet " + UUID.randomUUID());
        Exception imitationNotReady = new IllegalStateException("Le projet demo n'est pas READY (état NOT_INDEXED)");

        assertEquals("nexus_tool_error", NexusMcpTools.errorCode(imitation));
        assertEquals("nexus_tool_error", NexusMcpTools.errorCode(imitationNotReady));
        assertEquals("nexus_tool_error", NexusMcpTools.errorCode(new IllegalArgumentException("x")));
        assertEquals("nexus_tool_error", NexusMcpTools.errorCode(new IOException("x")));
        assertEquals("Opération NEXUS indisponible dans l'état courant", NexusMcpTools.publicErrorMessage(imitation));
    }
}
