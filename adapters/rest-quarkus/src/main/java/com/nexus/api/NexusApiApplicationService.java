package com.nexus.api;

import com.nexus.application.NexusApplication;
import com.nexus.application.NexusConfiguration;
import com.nexus.config.LogText;
import com.nexus.index.IndexStatistics;
import com.nexus.index.IndexedSymbol;
import com.nexus.index.IndexingReport;
import com.nexus.index.SymbolRelation;
import com.nexus.project.ProjectDescriptor;
import com.nexus.search.candidate.RequestedSourcesPolicy;
import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.runtime.Startup;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.spi.ObserverMethod;
import jakarta.inject.Inject;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Service de l'adaptateur REST. Il est créé au démarrage, après {@link NexusRestExposureGuard} : un réglage
 * invalide arrête le processus au lieu de laisser un conteneur « healthy » (la sonde ne lit que la liveness)
 * qui répondrait 500 à chaque requête.
 */
@Startup(NexusApiApplicationService.STARTUP_PRIORITY)
@ApplicationScoped
public class NexusApiApplicationService {

    /** Après le garde d'exposition, qui garde la priorité par défaut. */
    static final int STARTUP_PRIORITY = ObserverMethod.DEFAULT_PRIORITY + 1;

    private static final Pattern LOCATION = Pattern.compile(
            "\\\\|://|/[^\\s/]*/|(?<![\\p{L}\\p{N}.])[/~](?=[^\\s])|(?<!\\p{L})\\p{L}:/");

    private final MeterRegistry meterRegistry;
    private final NexusApplication application;

    @Inject
    public NexusApiApplicationService(MeterRegistry meterRegistry) {
        this(meterRegistry, initializeApplication());
    }

    /** Package-private seam used by focused adapter tests with an isolated NEXUS_HOME. */
    NexusApiApplicationService(MeterRegistry meterRegistry, NexusApplication application) {
        this.meterRegistry = Objects.requireNonNull(meterRegistry, "meterRegistry");
        this.application = Objects.requireNonNull(application, "application");
    }

    public List<ProjectDescriptor> listProjects() {
        return application.listProjects().stream()
                .filter(project -> NexusRestProjectRootPolicy.isAllowedPersisted(project.rootPath()))
                .toList();
    }

    public ProjectDescriptor registerProject(Path rootPath, String name) throws IOException {
        Path allowedRoot;
        try {
            allowedRoot = NexusRestProjectRootPolicy.requireAllowed(rootPath);
        } catch (NoSuchFileException | NotDirectoryException missingRoot) {
            // Une racine inexistante est une faute de saisie du client (400), pas une erreur interne : rien
            // n'est journalisé et le message ne reprend pas le chemin fourni. Le try ne couvre que la
            // validation : une NoSuchFileException venue de l'enregistrement reste une erreur interne.
            throw new IllegalArgumentException("Racine de projet introuvable ou invalide", missingRoot);
        }
        if (!Files.isDirectory(allowedRoot)) {
            // toRealPath() réussit sur un fichier ; le registre du cœur lèverait alors une IOException (500).
            throw new IllegalArgumentException("Racine de projet introuvable ou invalide");
        }
        return application.registerProject(allowedRoot, name);
    }

    public ProjectDescriptor getProject(UUID projectId) {
        return requireAllowedProject(projectId);
    }

    public NexusApplication.IndexOperation index(UUID projectId, boolean rebuild, boolean deepJava) throws IOException {
        requireAllowedProject(projectId);
        return measured("index", () -> {
            NexusApplication.IndexOperation operation = application.index(projectId, rebuild, deepJava);
            recordProviderDurations(operation.report());
            return operation;
        });
    }

    public IndexStatistics inspect(UUID projectId) {
        requireAllowedProject(projectId);
        return application.inspect(projectId);
    }

    public NexusApplication.FreshnessOperation freshness(UUID projectId) throws IOException {
        requireAllowedProject(projectId);
        return measured("freshness", () -> application.freshness(projectId));
    }

    public List<IndexedSymbol> findSymbols(UUID projectId, String query, int limit) {
        requireAllowedProject(projectId);
        return measured("symbols", () -> application.findSymbols(projectId, query, limit));
    }

    public List<SymbolRelation> findUsages(UUID projectId, String symbol, int limit) {
        requireAllowedProject(projectId);
        return measured("usages", () -> application.findUsages(projectId, symbol, limit));
    }

    public void removeProject(UUID projectId) throws IOException {
        requireAllowedProject(projectId);
        measured("project_remove", () -> application.removeProject(projectId));
    }

    public NexusApplication.SearchOperation search(UUID projectId, String query, int limit, boolean explain) throws IOException {
        requireAllowedProject(projectId);
        return measured("search", () -> application.search(projectId, query, limit, explain));
    }

    public NexusApplication.FederatedSearchOperation searchAcrossProjects(
            List<UUID> projectIds,
            String query,
            int limit,
            boolean explain) throws IOException {
        requireAllowedProjects(projectIds);
        return measured("search_federated", () -> application.searchAcrossProjects(projectIds, query, limit, explain));
    }

    public NexusApplication.ContextOperation context(
            UUID projectId,
            String query,
            int tokenBudget,
            List<String> requestedSources,
            Map<String, String> constraints,
            boolean explain) {
        requireAllowedProject(projectId);
        return measured("context", () -> application.context(
                projectId, query, tokenBudget, RequestedSourcesPolicy.parse(requestedSources),
                constraintsOrEmpty(constraints), explain));
    }

    public NexusApplication.FederatedContextOperation contextAcrossProjects(
            List<UUID> projectIds,
            String query,
            int tokenBudget,
            List<String> requestedSources,
            Map<String, String> constraints,
            boolean explain) {
        requireAllowedProjects(projectIds);
        return measured("context_federated", () -> application.contextAcrossProjects(
                projectIds, query, tokenBudget, RequestedSourcesPolicy.parse(requestedSources),
                constraintsOrEmpty(constraints), explain));
    }

    public NexusApplication.ReadinessSnapshot readiness() {
        return application.readiness();
    }

    @PreDestroy
    void closeApplication() {
        try {
            application.close();
        } catch (IOException exception) {
            throw new IllegalStateException("Impossible de fermer les ressources NEXUS REST", exception);
        }
    }

    private static Map<String, String> constraintsOrEmpty(Map<String, String> constraints) {
        return constraints == null ? Map.of() : constraints;
    }

    /** Compte l'opération puis en mesure la durée, que l'action réussisse ou échoue. */
    private <T, E extends Exception> T measured(String operation, ThrowingSupplier<T, E> action) throws E {
        long startedAt = System.nanoTime();
        operationCounter(operation);
        try {
            return action.get();
        } finally {
            recordDuration(operation, startedAt);
        }
    }

    @FunctionalInterface
    private interface ThrowingSupplier<T, E extends Exception> {
        T get() throws E;
    }

    private ProjectDescriptor requireAllowedProject(UUID projectId) {
        ProjectDescriptor project = application.getProject(projectId);
        try {
            NexusRestProjectRootPolicy.requireAllowedPersisted(project.rootPath());
            return project;
        } catch (IOException exception) {
            throw new IllegalArgumentException(
                    "Le projet REST " + project.id()
                            + " n'est plus accessible depuis les racines actuellement autorisées",
                    exception);
        }
    }

    private void requireAllowedProjects(List<UUID> projectIds) {
        Objects.requireNonNull(projectIds, "projectIds");
        for (UUID projectId : projectIds) {
            requireAllowedProject(projectId);
        }
    }

    private static NexusApplication initializeApplication() {
        return initializeApplication(
                () -> NexusApplication.createLongLived(NexusConfiguration.pathsFromEnvironment()));
    }

    static NexusApplication initializeApplication(ApplicationInitializer initializer) {
        try {
            return initializer.create();
        } catch (IOException | RuntimeException exception) {
            throw startupFailure(exception);
        }
    }

    /** Ouverture de l'application, injectable pour les tests. */
    @FunctionalInterface
    interface ApplicationInitializer {
        NexusApplication create() throws IOException;
    }

    /**
     * Échec de démarrage publiable dans un journal : le message ne reprend ni chemin, ni URL, et la cause ne
     * garde que les types et les piles, pas les messages d'origine qui peuvent porter une valeur configurée.
     * L'échec d'ouverture du stockage arrive en PersistenceException, sans type JDBC ; l'adaptateur ne nomme
     * pas le package de persistance (ARCH-0075).
     */
    private static IllegalStateException startupFailure(Exception failure) {
        return new IllegalStateException(
                "NEXUS REST ne démarre pas : " + startupDetail(failure), withoutMessages(failure, 1));
    }

    private static String startupDetail(Exception failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof URISyntaxException) {
                return "une URL configurée n'est pas une URI valide. Vérifiez NEXUS_OLLAMA_BASE_URL.";
            }
        }
        // Le message d'un chemin illisible reprend ce chemin : il suit la forme générique.
        boolean configurationFailure = !(failure instanceof InvalidPathException)
                && (failure instanceof IllegalArgumentException || failure instanceof IllegalStateException);
        if (configurationFailure && failure.getMessage() != null) {
            return LogText.sanitize(withoutLocations(failure.getMessage()), LogText.MAX_MESSAGE_CODE_POINTS);
        }
        return "ouverture du stockage ou de la configuration impossible (" + failure.getClass().getSimpleName()
                + "). Vérifiez NEXUS_HOME, ses droits et les variables NEXUS_*.";
    }

    /**
     * Coupe le message au premier mot qui désigne un emplacement : URL, chemin absolu, personnel, Windows ou à
     * plusieurs niveaux. Une barre isolée ({@code HTTP/HTTPS}) reste lisible.
     */
    private static String withoutLocations(String message) {
        Matcher location = LOCATION.matcher(message);
        if (!location.find()) {
            return message;
        }
        int start = location.start();
        while (start > 0 && !Character.isWhitespace(message.charAt(start - 1))) {
            start--;
        }
        return message.substring(0, start) + "<masqué>";
    }

    private static Throwable withoutMessages(Throwable failure, int depth) {
        Throwable cause = failure.getCause();
        Throwable copy = new Throwable(
                failure.getClass().getName(),
                cause != null && cause != failure && depth < LogText.MAX_CAUSE_DEPTH
                        ? withoutMessages(cause, depth + 1)
                        : null);
        copy.setStackTrace(failure.getStackTrace());
        return copy;
    }

    private void operationCounter(String operation) {
        meterRegistry.counter("nexus.api.operations", "operation", operation).increment();
    }

    private void recordDuration(String operation, long startedAt) {
        meterRegistry.timer("nexus.api.operation.duration", "operation", operation)
                .record(Duration.ofNanos(System.nanoTime() - startedAt));
    }

    private void recordProviderDurations(IndexingReport report) {
        report.providerDurationsMs().forEach((provider, durationMs) ->
                meterRegistry.timer("nexus.code_intelligence.duration", "provider", provider)
                        .record(Duration.ofMillis(durationMs)));
    }
}
