package com.nexus.search.semantic;

import com.nexus.paths.RepositoryPath;

import com.nexus.index.CanonicalIndexFingerprint;
import com.nexus.index.IndexRepository;
import com.nexus.project.ProjectDescriptor;
import com.nexus.search.candidate.CandidateType;
import com.nexus.search.candidate.SearchCandidate;
import com.nexus.search.candidate.SearchExplanations;
import com.nexus.search.SearchQueryContext;
import com.nexus.search.candidate.SearchSignals;
import com.nexus.search.SearchStrategy;
import com.nexus.security.redaction.SensitiveContentRedactor;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BiConsumer;

/**
 * Stratégie sémantique optionnelle branchée sur les mêmes candidats que les
 * stratégies lexicales et symboliques.
 */
public final class SemanticSearchStrategy implements SearchStrategy {

    private static final System.Logger LOGGER = System.getLogger(SemanticSearchStrategy.class.getName());

    static final String INDEX_INCOMPATIBLE_REASON =
            "signal sémantique absent : index sémantique absent ou incompatible, réindexez le projet";
    static final String INDEX_UNREADABLE_REASON =
            "signal sémantique absent : index sémantique illisible, reconstruisez l'index du projet";
    static final String PROVIDER_UNAVAILABLE_REASON =
            "signal sémantique absent : fournisseur d'embeddings indisponible";
    static final String MODEL_LIST_INVALID_REASON =
            "signal sémantique absent : liste des modèles du fournisseur d'embeddings inexploitable";

    private final EmbeddingProvider embeddingProvider;
    private final SemanticSearchIndex semanticSearchIndex;
    private final IndexRepository indexRepository;
    private final String contentProfile;
    private final BiConsumer<String, Throwable> degradationReporter;
    private final ConcurrentMap<UUID, CanonicalState> fingerprints = new ConcurrentHashMap<>();
    /** Dernière génération de chaque projet dont l'index incompatible est journalisé. */
    private final ConcurrentMap<UUID, Long> reportedGenerations = new ConcurrentHashMap<>();

    public SemanticSearchStrategy(
            EmbeddingProvider embeddingProvider,
            SemanticSearchIndex semanticSearchIndex,
            IndexRepository indexRepository,
            String contentProfile) {
        this(
                embeddingProvider,
                semanticSearchIndex,
                indexRepository,
                contentProfile,
                (message, failure) -> LOGGER.log(System.Logger.Level.WARNING, message, failure));
    }

    SemanticSearchStrategy(
            EmbeddingProvider embeddingProvider,
            SemanticSearchIndex semanticSearchIndex,
            IndexRepository indexRepository,
            String contentProfile,
            BiConsumer<String, Throwable> degradationReporter) {
        this.embeddingProvider = Objects.requireNonNull(embeddingProvider, "embeddingProvider");
        this.semanticSearchIndex = Objects.requireNonNull(semanticSearchIndex, "semanticSearchIndex");
        this.indexRepository = Objects.requireNonNull(indexRepository, "indexRepository");
        this.contentProfile = requireText(contentProfile, "contentProfile");
        this.degradationReporter = Objects.requireNonNull(degradationReporter, "degradationReporter");
        if (embeddingProvider.dimensions() <= 0) {
            throw new IllegalArgumentException("La dimension du provider d'embeddings doit être strictement positive");
        }
        if (semanticSearchIndex.dimensions() != embeddingProvider.dimensions()) {
            throw new IllegalArgumentException(
                    "La dimension de l'index sémantique doit correspondre à celle du provider d'embeddings");
        }
    }

    @Override
    public List<SearchCandidate> search(ProjectDescriptor project, String query, int limit) throws IOException {
        return search(project, query, limit, SearchQueryContext.create(), SearchExplanations.none());
    }

    /**
     * Le vecteur de requête est demandé au provider une seule fois par contexte de
     * requête (donc une fois pour tous les projets d'une requête fédérée), sur la
     * requête redactée ; une indisponibilité du provider est mémorisée de la même
     * façon et dégrade chaque projet avec le même diagnostic.
     */
    @Override
    public List<SearchCandidate> search(
            ProjectDescriptor project,
            String query,
            int limit,
            SearchQueryContext queryContext,
            SearchExplanations explanations) throws IOException {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(queryContext, "queryContext");
        Objects.requireNonNull(explanations, "explanations");
        if (query.isBlank()) {
            throw new IllegalArgumentException("La requête ne peut pas être vide");
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("limit doit être strictement positif");
        }

        CanonicalState canonical = canonicalState(project);
        // L'index local est vérifié d'abord : sans index utilisable, le fournisseur n'est pas attendu.
        final String indexedModel;
        final boolean compatible;
        try {
            indexedModel = semanticSearchIndex.storedModelDigest(project.id());
            compatible = semanticSearchIndex.isCompatible(project.id(), SemanticIndexProvenance.current(
                    canonical.fingerprint(), embeddingProvider, contentProfile, indexedModel));
        } catch (IOException exception) {
            return degradedIndex(project, exception, explanations);
        }
        if (!compatible) {
            return incompatibleIndex(project, canonical.generation(), explanations);
        }
        ServedModel model = queryContext.shared(
                "semantic-model|" + embeddingProvider.providerId() + "|" + embeddingProvider.modelId(),
                ServedModel.class, () -> servedModel(queryContext));
        if (model.failure() instanceof EmbeddingProviderUnavailableException unavailable) {
            return degradedProvider(project, unavailable, explanations);
        }
        if (model.failure() != null) {
            return degradedModelList(project, model.failure(), explanations);
        }
        if (!model.digest().equals(indexedModel)) {
            return incompatibleIndex(project, canonical.generation(), explanations);
        }

        String embeddingQuery = SensitiveContentRedactor.redact(query);
        QueryVector shared = queryContext.shared(
                queryVectorKey(embeddingQuery), QueryVector.class, () -> embedQuery(embeddingQuery, queryContext));
        if (shared.unavailable() != null) {
            return degradedProvider(project, shared.unavailable(), explanations);
        }
        final float[] queryVector = shared.vector();
        if (queryVector.length != embeddingProvider.dimensions()) {
            throw new IOException(
                    "Le provider d'embeddings " + embeddingProvider.modelId()
                            + " a produit un vecteur de dimension " + queryVector.length
                            + " au lieu de " + embeddingProvider.dimensions());
        }

        final List<SemanticSearchHit> hits;
        try {
            hits = semanticSearchIndex.search(project.id(), queryVector, limit);
        } catch (IOException exception) {
            return degradedIndex(project, exception, explanations);
        }
        return toCandidates(project, hits, limit);
    }

    /** Candidats éligibles au score positif, dans l'ordre de l'index, bornés à {@code limit}. */
    private static List<SearchCandidate> toCandidates(
            ProjectDescriptor project, List<SemanticSearchHit> hits, int limit) {
        List<SearchCandidate> candidates = new ArrayList<>(hits.size());
        for (SemanticSearchHit hit : hits) {
            if (!hit.category().genericSearchEligible() || hit.score() <= 0.0d) {
                continue;
            }
            Map<String, Double> signals = new LinkedHashMap<>();
            signals.put(SearchSignals.SEMANTIC, hit.score());
            candidates.add(new SearchCandidate(
                    "file:" + hit.relativePath(),
                    CandidateType.of(hit.category()),
                    new RepositoryPath(hit.relativePath()).resolve(project.rootPath()),
                    null,
                    hit.excerpt(),
                    signals,
                    hit.lines()).inCategory(hit.category()));
            if (candidates.size() >= limit) {
                break;
            }
        }
        return List.copyOf(candidates);
    }

    /**
     * Clé du vecteur dans le contexte de la requête : fournisseur, modèle et texte redacté, dont dépend
     * le vecteur (AUD-QUA-23). Le texte redacté est celui transmis au fournisseur ; la clé vit le temps de
     * la requête.
     */
    String queryVectorKey(String embeddingQuery) {
        return "semantic-query-vector|" + embeddingProvider.providerId() + "|" + embeddingProvider.modelId()
                + "|" + embeddingQuery;
    }

    /** Empreinte du modèle servi, demandée une fois par requête comme son vecteur. */
    private ServedModel servedModel(SearchQueryContext queryContext) throws IOException {
        try {
            Optional<Duration> remaining = queryContext.remainingTime();
            Optional<String> digest = remaining.isPresent()
                    ? embeddingProvider.modelDigest(remaining.get())
                    : embeddingProvider.modelDigest();
            return new ServedModel(digest.orElse(""), null);
        } catch (IOException exception) {
            // La vérification du modèle ne fait jamais échouer la recherche : seul le signal sémantique tombe.
            return new ServedModel("", exception);
        }
    }

    /** Embedding du texte déjà redacté de la requête. */
    private QueryVector embedQuery(String embeddingQuery, SearchQueryContext queryContext) throws IOException {
        try {
            // Le temps restant de l'échéance globale plafonne le délai de l'appel (BE-0081).
            Optional<Duration> remaining = queryContext.remainingTime();
            float[] vector = remaining.isPresent()
                    ? embeddingProvider.embedQuery(embeddingQuery, remaining.get())
                    : embeddingProvider.embedQuery(embeddingQuery);
            return new QueryVector(Objects.requireNonNull(vector, "embedding vector"), null);
        } catch (EmbeddingProviderUnavailableException exception) {
            return new QueryVector(null, exception);
        }
    }

    private List<SearchCandidate> degradedProvider(
            ProjectDescriptor project,
            EmbeddingProviderUnavailableException failure,
            SearchExplanations explanations) {
        explanations.result(PROVIDER_UNAVAILABLE_REASON);
        degradationReporter.accept(
                "semantic-search degraded: code=embedding_provider_unavailable project=" + project.id()
                        + " provider=" + embeddingProvider.modelId()
                        + "; fallback=lexical-symbolic; retry=automatic",
                failure);
        return List.of();
    }

    private List<SearchCandidate> degradedModelList(
            ProjectDescriptor project, IOException failure, SearchExplanations explanations) {
        explanations.result(MODEL_LIST_INVALID_REASON);
        degradationReporter.accept(
                "semantic-search degraded: code=embedding_model_unverified project=" + project.id()
                        + " provider=" + embeddingProvider.modelId() + "; fallback=lexical-symbolic",
                failure);
        return List.of();
    }

    private List<SearchCandidate> degradedIndex(
            ProjectDescriptor project, IOException failure, SearchExplanations explanations) {
        explanations.result(INDEX_UNREADABLE_REASON);
        degradationReporter.accept(
                "semantic-search degraded: code=semantic_index_unavailable project=" + project.id()
                        + "; fallback=lexical-symbolic; recovery=\"nexus index "
                        + project.id() + " --rebuild\"",
                failure);
        return List.of();
    }

    /** Un index absent ou incompatible le reste jusqu'à la réindexation : un avertissement par génération suffit. */
    private List<SearchCandidate> incompatibleIndex(
            ProjectDescriptor project, long generation, SearchExplanations explanations) {
        explanations.result(INDEX_INCOMPATIBLE_REASON);
        Long reported = reportedGenerations.put(project.id(), generation);
        if (reported == null || reported != generation) {
            degradationReporter.accept(
                    "semantic-search degraded: code=semantic_index_incompatible project=" + project.id()
                            + "; fallback=lexical-symbolic; recovery=\"nexus index " + project.id() + "\"",
                    null);
        }
        return List.of();
    }

    private CanonicalState canonicalState(ProjectDescriptor project) {
        long generation = indexRepository.generation(project.id());
        CanonicalState cached = fingerprints.get(project.id());
        if (generation > 0L && cached != null && cached.generation() == generation) {
            return cached;
        }
        CanonicalState current = new CanonicalState(generation,
                CanonicalIndexFingerprint.fromIndexedFiles(indexRepository.findFiles(project.id())));
        if (generation > 0L) {
            fingerprints.put(project.id(), current);
        }
        return current;
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        String normalized = value.trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }

    /**
     * Résultat mémorisé par requête : un vecteur, ou l'indisponibilité du provider. Classe plutôt que
     * record : le tableau est partagé tel quel entre projets, sans égalité structurelle.
     */
    private static final class QueryVector {
        private final float[] vector;
        private final EmbeddingProviderUnavailableException unavailable;

        private QueryVector(float[] vector, EmbeddingProviderUnavailableException unavailable) {
            this.vector = vector;
            this.unavailable = unavailable;
        }

        float[] vector() {
            return vector;
        }

        EmbeddingProviderUnavailableException unavailable() {
            return unavailable;
        }
    }

    private record ServedModel(String digest, IOException failure) {
    }

    private record CanonicalState(long generation, String fingerprint) {
    }
}
