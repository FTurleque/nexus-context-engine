package com.nexus.index.jdt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.index.jdt.JdtLanguageServerCodeIntelligenceProvider.Configuration;
import com.nexus.index.jdt.JdtLanguageServerCodeIntelligenceProvider.SessionFactory;
import com.nexus.index.jdt.JdtLanguageServerCodeIntelligenceProvider.SnapshotLimits;
import com.nexus.index.scan.ProjectScanners;

/** Fabrique de test du fournisseur JDT LS : scanner et bornes de snapshot par défaut. */
final class JdtProviders {

    private JdtProviders() {
    }

    static JdtLanguageServerCodeIntelligenceProvider of(
            Configuration configuration, SessionFactory sessionFactory, ObjectMapper objectMapper) {
        return of(configuration, sessionFactory, objectMapper, SnapshotLimits.defaults());
    }

    static JdtLanguageServerCodeIntelligenceProvider of(
            Configuration configuration,
            SessionFactory sessionFactory,
            ObjectMapper objectMapper,
            SnapshotLimits snapshotLimits) {
        return new JdtLanguageServerCodeIntelligenceProvider(
                configuration, sessionFactory, objectMapper, snapshotLimits, ProjectScanners.withDefaults());
    }
}
