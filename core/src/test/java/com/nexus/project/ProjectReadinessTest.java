package com.nexus.project;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProjectReadinessTest {

    @Test
    void aReadyProjectIsReturnedUnchanged() {
        ProjectDescriptor ready = project(IndexStatus.READY);

        assertSame(ready, ProjectReadiness.requireReady(ready));
    }

    @Test
    void everyOtherStatusRaisesTheTypedErrorWithTheProjectAndItsStatus() {
        for (IndexStatus status : IndexStatus.values()) {
            if (status == IndexStatus.READY) {
                continue;
            }
            ProjectDescriptor project = project(status);

            ProjectNotReadyException failure = assertThrows(
                    ProjectNotReadyException.class, () -> ProjectReadiness.requireReady(project));

            assertEquals(project.id(), failure.projectId());
            assertEquals(status, failure.status());
            assertEquals("Le projet " + project.id() + " n'est pas READY (état " + status + ")", failure.getMessage());
        }
    }

    @Test
    void theTypedErrorStaysAnIllegalStateExceptionForExistingCallers() {
        ProjectDescriptor project = project(IndexStatus.NOT_INDEXED);

        IllegalStateException caught = null;
        try {
            ProjectReadiness.requireReady(project);
        } catch (IllegalStateException failure) {
            caught = failure;
        }

        assertTrue(caught instanceof ProjectNotReadyException);
    }

    private static ProjectDescriptor project(IndexStatus status) {
        return new ProjectDescriptor(UUID.randomUUID(), "demo", Path.of("demo"), ProjectSourceType.LOCAL,
                Set.of(), Set.of(), null, status);
    }
}
