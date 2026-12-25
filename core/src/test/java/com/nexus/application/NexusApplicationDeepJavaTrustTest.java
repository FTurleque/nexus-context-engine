package com.nexus.application;

import com.nexus.config.NexusPaths;
import com.nexus.index.jdt.JdtLanguageServerCodeIntelligenceProvider;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.search.semantic.SemanticSearchConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Capacité OpenSpec {@code project-lifecycle-operations} : analyse profonde d'une racine non approuvée. */
class NexusApplicationDeepJavaTrustTest {

    private static final String TRUSTED_ROOTS = "NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS";

    @TempDir
    Path temporaryDirectory;

    @Test
    void anUntrustedRootIsRefusedBeforeTheProjectLeavesReady() throws Exception {
        for (String trustedRoots : new String[] {"", otherRoot().toString()}) {
            NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("home-" + trustedRoots.length()));
            try (NexusApplication application = NexusApplicationFactory.create(
                    paths, SemanticSearchConfiguration.disabled(), configuration(paths, trustedRoots), false)) {
                UUID id = application.registerProject(sources(), "untrusted").id();
                application.index(id, false, false);
                ProjectDescriptor indexed = application.getProject(id);

                for (boolean rebuild : new boolean[] {false, true}) {
                    IllegalArgumentException refusal = assertThrows(
                            IllegalArgumentException.class, () -> application.index(id, rebuild, true));

                    assertTrue(refusal.getMessage().contains(TRUSTED_ROOTS), refusal.getMessage());
                    assertFalse(refusal.getMessage().contains(temporaryDirectory.getFileName().toString()),
                            refusal.getMessage());
                }

                assertEquals(IndexStatus.READY, indexed.indexStatus());
                assertEquals(indexed, application.getProject(id));
                assertFalse(application.search(id, "CacheLoader", 5, false).results().isEmpty());
            }
        }
    }

    private NexusConfiguration configuration(NexusPaths paths, String trustedRoots) {
        return NexusApplicationFactory.configuration(paths, Map.of(
                JdtLanguageServerCodeIntelligenceProvider.HOME_ENVIRONMENT_VARIABLE,
                temporaryDirectory.resolve("jdtls").toString(),
                TRUSTED_ROOTS, trustedRoots));
    }

    private Path otherRoot() throws Exception {
        return Files.createDirectories(temporaryDirectory.resolve("other"));
    }

    private Path sources() throws Exception {
        Path root = Files.createDirectories(temporaryDirectory.resolve("project"));
        Files.writeString(root.resolve("CacheLoader.java"), "class CacheLoader { }\n");
        return root;
    }
}
