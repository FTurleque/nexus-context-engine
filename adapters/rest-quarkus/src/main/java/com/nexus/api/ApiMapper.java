package com.nexus.api;

import com.nexus.application.NexusApplication;
import com.nexus.exposure.PublicOutput;
import com.nexus.exposure.PublicOutputProjection;
import com.nexus.index.IndexStatistics;
import com.nexus.index.IndexedSymbol;
import com.nexus.index.SymbolRelation;
import com.nexus.project.ProjectDescriptor;

import java.util.List;

/**
 * Passe les opérations de {@link NexusApplication} à la projection publique du cœur ; REST
 * sérialise ses structures sans les recomposer.
 */
final class ApiMapper {

    private ApiMapper() {
    }

    static PublicOutput.Project project(ProjectDescriptor project) {
        return PublicOutputProjection.project(project);
    }

    static List<PublicOutput.Project> projectList(List<ProjectDescriptor> projects) {
        return PublicOutputProjection.projectList(projects);
    }

    static PublicOutput.IndexStatistics statistics(IndexStatistics statistics) {
        return PublicOutputProjection.statistics(statistics);
    }

    static PublicOutput.Index index(NexusApplication.IndexOperation operation) {
        return PublicOutputProjection.index(operation.project(), operation.report());
    }

    static PublicOutput.Freshness freshness(NexusApplication.FreshnessOperation operation) {
        return PublicOutputProjection.freshness(operation.project(), operation.freshness(), operation.durationMs());
    }

    static PublicOutput.SymbolSearch symbols(ProjectDescriptor project, String query, List<IndexedSymbol> symbols) {
        return PublicOutputProjection.symbolSearch(project, query, symbols);
    }

    static PublicOutput.Usages usages(ProjectDescriptor project, String symbol, List<SymbolRelation> relations) {
        return PublicOutputProjection.usages(project, symbol, relations);
    }

    static PublicOutput.Search search(NexusApplication.SearchOperation operation) {
        return PublicOutputProjection.search(operation.project(), operation.query(), operation.limit(),
                operation.explain(), operation.durationMs(), operation.results());
    }

    static PublicOutput.FederatedSearch federatedSearch(NexusApplication.FederatedSearchOperation operation) {
        return PublicOutputProjection.federatedSearch(operation.projects(), operation.query(), operation.limit(),
                operation.explain(), operation.durationMs(), operation.results(), operation.unservedProjects());
    }

    static PublicOutput.Context context(NexusApplication.ContextOperation operation) {
        return PublicOutputProjection.context(operation.project(), operation.query(), operation.explain(),
                operation.durationMs(), operation.bundle());
    }

    static PublicOutput.FederatedContext federatedContext(NexusApplication.FederatedContextOperation operation) {
        return PublicOutputProjection.federatedContext(operation.projects(), operation.query(), operation.explain(),
                operation.durationMs(), operation.bundle());
    }
}
