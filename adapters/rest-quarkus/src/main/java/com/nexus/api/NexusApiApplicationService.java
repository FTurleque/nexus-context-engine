package com.nexus.api;

import com.nexus.application.NexusApplication;
import com.nexus.application.NexusConfiguration;
import com.nexus.index.IndexStatistics;
import com.nexus.index.IndexedSymbol;
import com.nexus.index.IndexingReport;
import com.nexus.index.SymbolRelation;
import com.nexus.project.ProjectDescriptor;
import com.nexus.search.candidate.RequestedSourcesPolicy;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@ApplicationScoped
public class NexusApiApplicationService {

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
        try {
            return NexusApplication.createLongLived(NexusConfiguration.pathsFromEnvironment());
        } catch (IOException | RuntimeException exception) {
            // L'échec d'ouverture du stockage arrive en PersistenceException, sans type JDBC ;
            // l'adaptateur ne nomme pas le package de persistance (ARCH-0075).
            throw new IllegalStateException("Impossible d'initialiser NEXUS pour l'adaptateur REST", exception);
        }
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
