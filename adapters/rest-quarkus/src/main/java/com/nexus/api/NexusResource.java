package com.nexus.api;

import com.nexus.api.ApiModels.ContextRequestDto;
import com.nexus.api.ApiModels.CreateProjectRequest;
import com.nexus.api.ApiModels.SearchRequest;
import com.nexus.api.ApiModels.SymbolsRequest;
import com.nexus.api.ApiModels.UsagesRequest;
import com.nexus.context.ContextBudgetPolicy;
import com.nexus.exposure.PublicOutput;
import com.nexus.project.ProjectDescriptor;
import com.nexus.search.QueryPolicy;
import com.nexus.config.ResultLimitPolicy;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.io.IOException;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Path("/api/v1/projects")
@Produces(MediaType.APPLICATION_JSON)
public class NexusResource {

    private static final int DEFAULT_SEARCH_LIMIT = ResultLimitPolicy.DEFAULT_RESULT_LIMIT;
    private static final int DEFAULT_TOKEN_BUDGET = ContextBudgetPolicy.DEFAULT_CONTEXT_TOKEN_BUDGET;

    private final NexusApiApplicationService service;

    @Inject
    public NexusResource(NexusApiApplicationService service) {
        this.service = service;
    }

    @GET
    public List<PublicOutput.Project> listProjects() {
        return ApiMapper.projectList(service.listProjects());
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public Response createProject(CreateProjectRequest request) throws IOException {
        requireRequest(request, "Le corps de la requête projet est obligatoire");
        String rootPath = requireNonBlank(request.rootPath(), "rootPath est obligatoire");
        PublicOutput.Project project = ApiMapper.project(service.registerProject(Paths.get(rootPath), request.name()));
        return Response.status(Response.Status.CREATED).entity(project).build();
    }

    @GET
    @Path("/{projectId}")
    public PublicOutput.Project getProject(@PathParam("projectId") UUID projectId) {
        return ApiMapper.project(service.getProject(projectId));
    }

    /** Retire le projet du registre et supprime ses index ; aucun fichier du dépôt n'est touché. Répond 204. */
    @DELETE
    @Path("/{projectId}")
    public void removeProject(@PathParam("projectId") UUID projectId) throws IOException {
        service.removeProject(projectId);
    }

    @POST
    @Path("/{projectId}/index")
    public PublicOutput.Index index(
            @PathParam("projectId") UUID projectId,
            @QueryParam("rebuild") @DefaultValue("false") boolean rebuild,
            @QueryParam("deepJava") @DefaultValue("false") boolean deepJava) throws IOException {
        return ApiMapper.index(service.index(projectId, rebuild, deepJava));
    }

    @GET
    @Path("/{projectId}/index")
    public PublicOutput.IndexStatistics inspect(@PathParam("projectId") UUID projectId) {
        return ApiMapper.statistics(service.inspect(projectId));
    }

    @GET
    @Path("/{projectId}/freshness")
    public PublicOutput.Freshness freshness(@PathParam("projectId") UUID projectId) throws IOException {
        return ApiMapper.freshness(service.freshness(projectId));
    }

    @POST
    @Path("/{projectId}/symbols")
    @Consumes(MediaType.APPLICATION_JSON)
    public PublicOutput.SymbolSearch symbols(@PathParam("projectId") UUID projectId, SymbolsRequest request) {
        requireRequest(request, "Le corps de la requête de symboles est obligatoire");
        String query = QueryPolicy.normalize(request.query());
        int limit = resultLimit(request.limit());
        ProjectDescriptor project = service.getProject(projectId);
        return ApiMapper.symbols(project, query, service.findSymbols(projectId, query, limit));
    }

    @POST
    @Path("/{projectId}/usages")
    @Consumes(MediaType.APPLICATION_JSON)
    public PublicOutput.Usages usages(@PathParam("projectId") UUID projectId, UsagesRequest request) {
        requireRequest(request, "Le corps de la requête d'usages est obligatoire");
        String symbol = QueryPolicy.normalize(request.symbol());
        int limit = resultLimit(request.limit());
        ProjectDescriptor project = service.getProject(projectId);
        return ApiMapper.usages(project, symbol, service.findUsages(projectId, symbol, limit));
    }

    @POST
    @Path("/{projectId}/search")
    @Consumes(MediaType.APPLICATION_JSON)
    public PublicOutput.Search search(@PathParam("projectId") UUID projectId, SearchRequest request) throws IOException {
        return search(projectId, request, null);
    }

    @POST
    @Path("/{projectId}/explain/search")
    @Consumes(MediaType.APPLICATION_JSON)
    public PublicOutput.Search explainSearch(@PathParam("projectId") UUID projectId, SearchRequest request) throws IOException {
        return search(projectId, request, true);
    }

    @POST
    @Path("/{projectId}/context")
    @Consumes(MediaType.APPLICATION_JSON)
    public PublicOutput.Context context(@PathParam("projectId") UUID projectId, ContextRequestDto request) {
        return context(projectId, request, null);
    }

    @POST
    @Path("/{projectId}/explain/context")
    @Consumes(MediaType.APPLICATION_JSON)
    public PublicOutput.Context explainContext(@PathParam("projectId") UUID projectId, ContextRequestDto request) {
        return context(projectId, request, true);
    }

    private PublicOutput.Search search(UUID projectId, SearchRequest request, Boolean forceExplain) throws IOException {
        requireRequest(request, "Le corps de la requête de recherche est obligatoire");
        String query = QueryPolicy.normalize(request.query());
        int limit = resultLimit(request.limit());
        boolean explain = forceExplain != null ? forceExplain : Boolean.TRUE.equals(request.explain());
        return ApiMapper.search(service.search(projectId, query, limit, explain));
    }

    private PublicOutput.Context context(UUID projectId, ContextRequestDto request, Boolean forceExplain) {
        requireRequest(request, "Le corps de la requête de contexte est obligatoire");
        String query = QueryPolicy.normalize(request.query());
        int tokenBudget = request.tokenBudget() == null
                ? DEFAULT_TOKEN_BUDGET
                : ContextBudgetPolicy.validate(request.tokenBudget());
        boolean explain = forceExplain != null ? forceExplain : Boolean.TRUE.equals(request.explain());
        List<String> requestedSources = request.requestedSources() == null ? List.of() : request.requestedSources();
        Map<String, String> constraints = request.constraints() == null ? Map.of() : request.constraints();
        return ApiMapper.context(service.context(
                projectId,
                query,
                tokenBudget,
                requestedSources,
                constraints,
                explain));
    }

    private static int resultLimit(Integer requested) {
        return requested == null ? DEFAULT_SEARCH_LIMIT : ResultLimitPolicy.validate(requested);
    }

    private static <T> T requireRequest(T request, String message) {
        if (request == null) {
            throw new IllegalArgumentException(message);
        }
        return request;
    }

    private static String requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
        return value.trim();
    }
}
