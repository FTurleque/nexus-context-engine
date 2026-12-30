package com.nexus.index.jdt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.index.CodeIntelligenceProvider;
import com.nexus.index.CodeIntelligenceSnapshot;
import com.nexus.index.IndexedRelation;
import com.nexus.index.ScannedFile;
import com.nexus.index.jdt.JdtSymbolCollector.CollectedSymbols;
import com.nexus.index.jdt.JdtSymbolMapper.ProviderSymbol;
import com.nexus.index.scan.ProjectScanner;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import static com.nexus.index.jdt.JdtSymbolMapper.SOURCE_PROVIDER;

/**
 * Provider Java profond basé sur un processus Eclipse JDT Language Server externe.
 *
 * <p>Le provider reste volontairement opt-in. Sa présence dépend de
 * {@code NEXUS_JDTLS_HOME} et son exécution n'est déclenchée que par une
 * indexation profonde explicite.</p>
 */
public final class JdtLanguageServerCodeIntelligenceProvider implements CodeIntelligenceProvider {

    private final JdtConfiguration configuration;
    private final JdtSessionFactory sessionFactory;
    private final JdtSymbolCollector symbolCollector;
    private final JdtRelationCollector relationCollector;
    private final ProjectScanner scanner;

    /** Le scanner porte les bornes de scan résolues par la composition root. */
    public JdtLanguageServerCodeIntelligenceProvider(JdtConfiguration configuration, ProjectScanner scanner) {
        this(configuration, JdtStdioSession::open, new ObjectMapper(), JdtSnapshotLimits.defaults(), scanner);
    }

    /** Variante pour les tests : session, lecture JSON et bornes de snapshot injectées. */
    JdtLanguageServerCodeIntelligenceProvider(
            JdtConfiguration configuration,
            JdtSessionFactory sessionFactory,
            ObjectMapper objectMapper,
            JdtSnapshotLimits snapshotLimits,
            ProjectScanner scanner) {
        this.scanner = Objects.requireNonNull(scanner, "scanner");
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.sessionFactory = Objects.requireNonNull(sessionFactory, "sessionFactory");
        Objects.requireNonNull(objectMapper, "objectMapper");
        Objects.requireNonNull(snapshotLimits, "snapshotLimits");
        this.symbolCollector = new JdtSymbolCollector(objectMapper, snapshotLimits);
        this.relationCollector = new JdtRelationCollector(objectMapper, snapshotLimits);
    }

    @Override
    public String sourceProvider() {
        return SOURCE_PROVIDER;
    }

    @Override
    public void requireAuthorized(Path projectRoot) {
        BoundedJdtProcessBuilder.requireAuthorized(projectRoot, configuration.trustedProjectRoots());
    }

    @Override
    public CodeIntelligenceSnapshot analyze(Path projectRoot) throws IOException {
        Path root = canonicalRoot(projectRoot);
        List<ScannedFile> javaFiles = javaFiles(root);
        if (javaFiles.isEmpty()) {
            return CodeIntelligenceSnapshot.empty(SOURCE_PROVIDER);
        }

        CollectedSymbols symbols;
        List<IndexedRelation> relations;
        try (JdtSession session = sessionFactory.open(configuration, root)) {
            session.initialize();
            symbols = symbolCollector.collect(session, javaFiles);
            relations = relationCollector.collect(session, root, symbols.byPath(), queriedSymbols(symbols));
            symbolCollector.closeDocuments(session, symbols);
        }
        return new CodeIntelligenceSnapshot(SOURCE_PROVIDER, symbols.indexed(), relations);
    }

    private static Path canonicalRoot(Path projectRoot) {
        Path root = Objects.requireNonNull(projectRoot, "projectRoot").toAbsolutePath().normalize();
        // Le scanner et la session partagent la même base d'URI, noms courts 8.3 de Windows compris.
        try {
            return root.toRealPath();
        } catch (IOException ignored) {
            // Racine absente : le scan la signale.
            return root;
        }
    }

    private List<ScannedFile> javaFiles(Path root) throws IOException {
        return scanner.scan(root).stream()
                .filter(file -> "java".equalsIgnoreCase(file.language()))
                .filter(file -> file.relativePath().toLowerCase(Locale.ROOT).endsWith(".java"))
                .sorted(Comparator.comparing(ScannedFile::relativePath))
                .toList();
    }

    /** Premiers symboles par chemin, ligne et nom qualifié, dans la limite de la configuration. */
    private List<ProviderSymbol> queriedSymbols(CollectedSymbols symbols) {
        return symbols.byPath().values().stream()
                .flatMap(List::stream)
                .sorted(Comparator.comparing(ProviderSymbol::relativePath)
                        .thenComparingInt(ProviderSymbol::startLineZeroBased)
                        .thenComparing(symbol -> symbol.symbol().qualifiedName()))
                .limit(configuration.maxSymbols())
                .toList();
    }
}
