package com.nexus.index.jdt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.index.CodeIntelligenceSnapshot;
import com.nexus.index.scan.ProjectScanners;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Fabrique de test du fournisseur JDT LS : scanner et bornes de snapshot par défaut. */
final class JdtProviders {

    private JdtProviders() {
    }

    static JdtLanguageServerCodeIntelligenceProvider of(
            JdtConfiguration configuration, JdtSessionFactory sessionFactory, ObjectMapper objectMapper) {
        return of(configuration, sessionFactory, objectMapper, JdtSnapshotLimits.defaults());
    }

    static JdtLanguageServerCodeIntelligenceProvider of(
            JdtConfiguration configuration,
            JdtSessionFactory sessionFactory,
            ObjectMapper objectMapper,
            JdtSnapshotLimits snapshotLimits) {
        return new JdtLanguageServerCodeIntelligenceProvider(
                configuration, sessionFactory, objectMapper, snapshotLimits, ProjectScanners.withDefaults());
    }

    /**
     * Analyse {@code project} avec une {@link RecordingJdtSession}. Le journal commence par l'ouverture de la
     * session, avec la racine reçue ; il reste vide si aucune session n'est ouverte.
     */
    static CodeIntelligenceSnapshot analyzeRecorded(
            Path project,
            Map<String, String> responses,
            List<String> journal,
            int maxQueriedSymbols,
            int maxSnapshotSymbols) throws IOException {
        String rootUri = project.toRealPath().toUri().toString();
        Path storage = project.resolveSibling("storage");
        JdtConfiguration configuration = new JdtConfiguration(
                storage.resolve("jdtls"), storage.resolve("workspaces"), "java",
                Duration.ofSeconds(5), maxQueriedSymbols);
        return of(configuration, (received, root) -> {
            journal.add("open " + root.toUri().toString().replace(rootUri, RecordingJdtSession.ROOT)
                    + (received == configuration ? "" : " (autre configuration)"));
            return new RecordingJdtSession(rootUri, responses, journal);
        }, new ObjectMapper(), new JdtSnapshotLimits(maxSnapshotSymbols, 100)).analyze(project);
    }
}
