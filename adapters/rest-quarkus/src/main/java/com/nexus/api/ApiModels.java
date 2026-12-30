package com.nexus.api;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ApiModels {

    private ApiModels() {
    }

    public record CreateProjectRequest(String rootPath, String name) {
    }

    public record SearchRequest(String query, Integer limit, Boolean explain) {
    }

    public record SymbolsRequest(String query, Integer limit) {
    }

    public record UsagesRequest(String symbol, Integer limit) {
    }

    public record FederatedSearchRequest(
            List<UUID> projectIds,
            String query,
            Integer limit,
            Boolean explain) {
    }

    public record ContextRequestDto(
            String query,
            Integer tokenBudget,
            List<String> requestedSources,
            Map<String, String> constraints,
            Boolean explain) {
    }

    public record FederatedContextRequest(
            List<UUID> projectIds,
            String query,
            Integer tokenBudget,
            List<String> requestedSources,
            Map<String, String> constraints,
            Boolean explain) {
    }

    /** Deux sorties JSON de contexte ; leur structure est contrôlée par le cœur. */
    public record ContextComparisonRequest(Object before, Object after) {
    }

    /**
     * Corps d'erreur public. {@code correlationId} n'est renseigné que pour une erreur interne
     * journalisée côté serveur ; il est omis du JSON sinon.
     */
    public record ErrorResponse(
            String error,
            String message,
            @JsonInclude(JsonInclude.Include.NON_NULL) String correlationId) {

        public ErrorResponse(String error, String message) {
            this(error, message, null);
        }
    }
}
