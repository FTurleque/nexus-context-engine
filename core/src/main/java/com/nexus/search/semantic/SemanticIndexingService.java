package com.nexus.search.semantic;

import com.nexus.index.CodeSymbol;
import com.nexus.index.SemanticIndexing;
import com.nexus.index.SearchDocument;
import com.nexus.security.OversizedSecretException;
import com.nexus.security.SensitiveContentRedactor;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Construit l'index vectoriel dérivé uniquement lorsqu'un provider d'embeddings
 * et un index sémantique ont été explicitement composés.
 */
public final class SemanticIndexingService implements SemanticIndexing {
    private static final System.Logger LOGGER = System.getLogger(SemanticIndexingService.class.getName());

    public static final int DEFAULT_MAX_EMBEDDING_CHARS = 12_000;
    public static final int DEFAULT_EXCERPT_CHARS = 320;
    public static final int DEFAULT_BATCH_SIZE = 32;
    private static final int CONTENT_PROFILE_VERSION = 11;

    private final EmbeddingProvider embeddingProvider;
    private final SemanticSearchIndex semanticSearchIndex;
    private final int maxEmbeddingChars;
    private final int batchSize;
    private final EmbeddingRetryPolicy retryPolicy;
    private final EmbeddingRetryPolicy.Pause pause;

    public SemanticIndexingService(
            EmbeddingProvider embeddingProvider,
            SemanticSearchIndex semanticSearchIndex) {
        this(embeddingProvider, semanticSearchIndex, DEFAULT_MAX_EMBEDDING_CHARS, DEFAULT_BATCH_SIZE);
    }

    public SemanticIndexingService(
            EmbeddingProvider embeddingProvider,
            SemanticSearchIndex semanticSearchIndex,
            int maxEmbeddingChars) {
        this(embeddingProvider, semanticSearchIndex, maxEmbeddingChars, DEFAULT_BATCH_SIZE);
    }

    public SemanticIndexingService(
            EmbeddingProvider embeddingProvider,
            SemanticSearchIndex semanticSearchIndex,
            int maxEmbeddingChars,
            int batchSize) {
        this(embeddingProvider, semanticSearchIndex, maxEmbeddingChars, batchSize,
                EmbeddingRetryPolicy.DEFAULT, EmbeddingRetryPolicy.Pause.sleeping());
    }

    /**
     * Variante pour les tests : politique de reprise et attente injectées, pour ne pas attendre
     * réellement.
     */
    SemanticIndexingService(
            EmbeddingProvider embeddingProvider,
            SemanticSearchIndex semanticSearchIndex,
            int maxEmbeddingChars,
            int batchSize,
            EmbeddingRetryPolicy retryPolicy,
            EmbeddingRetryPolicy.Pause pause) {
        this.embeddingProvider = Objects.requireNonNull(embeddingProvider, "embeddingProvider");
        this.semanticSearchIndex = Objects.requireNonNull(semanticSearchIndex, "semanticSearchIndex");
        if (embeddingProvider.dimensions() <= 0) {
            throw new IllegalArgumentException("La dimension du provider d'embeddings doit être strictement positive");
        }
        if (semanticSearchIndex.dimensions() != embeddingProvider.dimensions()) {
            throw new IllegalArgumentException(
                    "La dimension de l'index sémantique doit correspondre à celle du provider d'embeddings");
        }
        if (maxEmbeddingChars <= 0) {
            throw new IllegalArgumentException("maxEmbeddingChars must be greater than zero");
        }
        if (batchSize <= 0 || batchSize > 256) {
            throw new IllegalArgumentException("batchSize must be between 1 and 256");
        }
        this.maxEmbeddingChars = maxEmbeddingChars;
        this.batchSize = batchSize;
        this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy");
        this.pause = Objects.requireNonNull(pause, "pause");
    }

    public String modelId() {
        return embeddingProvider.modelId();
    }

    public String profileId() {
        return profileId(maxEmbeddingChars);
    }

    public static String defaultProfileId() {
        return profileId(DEFAULT_MAX_EMBEDDING_CHARS);
    }

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public boolean isCompatible(UUID projectId, String canonicalFingerprint) throws IOException {
        return semanticSearchIndex.isCompatible(projectId, provenance(canonicalFingerprint));
    }

    public void rebuild(UUID projectId, List<SearchDocument> documents) throws IOException {
        semanticSearchIndex.rebuild(projectId, vectorize(documents));
    }

    public void rebuild(
            UUID projectId,
            String canonicalFingerprint,
            List<SearchDocument> documents) throws IOException {
        semanticSearchIndex.rebuild(
                projectId,
                provenance(canonicalFingerprint),
                vectorize(documents));
    }

    public void applyChanges(
            UUID projectId,
            List<SearchDocument> documents,
            Set<String> removedRelativePaths) throws IOException {
        semanticSearchIndex.applyChanges(projectId, vectorize(documents), removedRelativePaths);
    }

    public void applyChanges(
            UUID projectId,
            String canonicalFingerprint,
            List<SearchDocument> documents,
            Set<String> removedRelativePaths) throws IOException {
        semanticSearchIndex.applyChanges(
                projectId,
                provenance(canonicalFingerprint),
                vectorize(documents),
                removedRelativePaths);
    }

    /**
     * Ouvre les écritures d'une indexation : les lots sont vectorisés puis accumulés sans commit,
     * la provenance n'est publiée qu'au {@link IndexingSession#commit()}.
     */
    @Override
    public IndexingSession openSession(UUID projectId, String canonicalFingerprint, boolean rebuild)
            throws IOException {
        return new IndexingSession(semanticSearchIndex.openSession(
                projectId, provenance(canonicalFingerprint), rebuild));
    }

    /** Écritures vectorisées d'une indexation ; voir {@link SemanticIndexSession}. */
    public final class IndexingSession implements SemanticIndexing.Session {
        private final SemanticIndexSession delegate;

        private IndexingSession(SemanticIndexSession delegate) {
            this.delegate = delegate;
        }

        @Override
        public void applyChanges(List<SearchDocument> documents, Set<String> removedRelativePaths)
                throws IOException {
            delegate.applyChanges(vectorize(documents), removedRelativePaths);
        }

        @Override
        public void commit() throws IOException {
            delegate.commit();
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }
    }

    private SemanticIndexProvenance provenance(String canonicalFingerprint) {
        return SemanticIndexProvenance.current(
                canonicalFingerprint,
                embeddingProvider,
                profileId());
    }

    private static String profileId(int maxEmbeddingChars) {
        return "content-v" + CONTENT_PROFILE_VERSION
                + ";redactionPolicy=" + SensitiveContentRedactor.POLICY_VERSION
                + ";maxEmbeddingChars=" + maxEmbeddingChars
                + ";excerptChars=" + DEFAULT_EXCERPT_CHARS;
    }

    private List<SemanticVectorDocument> vectorize(List<SearchDocument> documents) throws IOException {
        Objects.requireNonNull(documents, "documents");
        if (documents.isEmpty()) {
            return List.of();
        }

        List<String> redactedContents = new ArrayList<>(documents.size());
        documents = redactOnce(documents, redactedContents);

        List<SemanticVectorDocument> vectors = new ArrayList<>(documents.size());
        int documentIndex = 0;
        while (documentIndex < documents.size()) {
            int batchCapacity = Math.min(batchSize, documents.size() - documentIndex);
            List<SearchDocument> batch = new ArrayList<>(batchCapacity);
            List<String> texts = new ArrayList<>(batchCapacity);
            List<String> contents = new ArrayList<>(batchCapacity);
            int batchChars = 0;

            while (documentIndex < documents.size() && batch.size() < batchSize) {
                SearchDocument document = documents.get(documentIndex);
                String content = redactedContents.get(documentIndex);
                String text = embeddingText(document, content);
                if (!batch.isEmpty() && text.length() > maxEmbeddingChars - batchChars) {
                    break;
                }
                batch.add(document);
                texts.add(text);
                contents.add(content);
                batchChars += text.length();
                documentIndex++;
            }

            List<float[]> embedded = embedBatch(List.copyOf(texts));
            if (embedded.size() != batch.size()) {
                throw new IOException(
                        "Le provider d'embeddings " + embeddingProvider.modelId()
                                + " a produit " + embedded.size() + " vecteur(s) pour " + batch.size() + " document(s)");
            }
            for (int index = 0; index < batch.size(); index++) {
                SearchDocument document = batch.get(index);
                float[] vector = Objects.requireNonNull(embedded.get(index), "embedding vector");
                validateDimensions(vector);
                vectors.add(new SemanticVectorDocument(
                        document.relativePath(),
                        document.category(),
                        excerpt(document.relativePath(), contents.get(index)),
                        vector));
            }
        }
        return List.copyOf(vectors);
    }

    /**
     * Appelle le fournisseur pour un lot. Une indisponibilité transitoire ({@link
     * EmbeddingProviderUnavailableException} : HTTP 429 ou 5xx, délai dépassé, connexion impossible) est reprise
     * après une attente croissante et plafonnée, au plus {@code maxAttempts} appels au total, avec le même lot
     * déjà redigé (AUD-PRF-02). Toute autre erreur, de protocole ou de contrat, sort au premier appel. Après le
     * dernier appel, la dernière indisponibilité sort, les précédentes en exceptions supprimées.
     */
    private List<float[]> embedBatch(List<String> texts) throws IOException {
        List<EmbeddingProviderUnavailableException> previous = new ArrayList<>();
        for (int attempt = 1; ; attempt++) {
            try {
                return Objects.requireNonNull(embeddingProvider.embedAll(texts), "embedding vectors");
            } catch (EmbeddingProviderUnavailableException unavailable) {
                if (attempt >= retryPolicy.maxAttempts()) {
                    // Une même instance relancée à chaque appel ne peut pas se supprimer elle-même.
                    previous.stream().filter(earlier -> earlier != unavailable).forEach(unavailable::addSuppressed);
                    throw unavailable;
                }
                previous.add(unavailable);
                Duration delay = retryPolicy.delayBeforeRetry(attempt);
                LOGGER.log(System.Logger.Level.WARNING,
                        "code=embedding_provider_unavailable : fournisseur d'embeddings indisponible, tentative "
                                + attempt + "/" + retryPolicy.maxAttempts() + ", nouvel essai dans "
                                + delay.toMillis() + " ms");
                pauseBeforeRetry(delay, unavailable);
            }
        }
    }

    private void pauseBeforeRetry(Duration delay, EmbeddingProviderUnavailableException unavailable)
            throws InterruptedIOException {
        try {
            pause.pause(delay);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            InterruptedIOException stopped = new InterruptedIOException(
                    "Indexation sémantique interrompue pendant l'attente avant une nouvelle tentative du fournisseur d'embeddings");
            stopped.initCause(interrupted);
            stopped.addSuppressed(unavailable);
            throw stopped;
        }
    }

    /**
     * Redige chaque document une seule fois ; embedding et extrait partent de ce texte. Un document
     * que la redaction refuse est écarté seul. Renvoie les documents retenus, alignés sur
     * {@code redactedContents}.
     */
    private static List<SearchDocument> redactOnce(List<SearchDocument> documents, List<String> redactedContents) {
        List<SearchDocument> redactable = new ArrayList<>(documents.size());
        for (SearchDocument document : documents) {
            try {
                redactedContents.add(SensitiveContentRedactor.redact(document.content()));
                redactable.add(document);
            } catch (OversizedSecretException exception) {
                LOGGER.log(System.Logger.Level.WARNING, "Document exclu de l'index sémantique : "
                        + document.relativePath() + " (" + OversizedSecretException.PUBLIC_REASON + ")");
            }
        }
        return redactable;
    }

    private void validateDimensions(float[] vector) throws IOException {
        if (vector.length != embeddingProvider.dimensions()) {
            throw new IOException(
                    "Le provider d'embeddings " + embeddingProvider.modelId()
                            + " a produit un vecteur de dimension " + vector.length
                            + " au lieu de " + embeddingProvider.dimensions());
        }
    }

    private String embeddingText(SearchDocument document, String redactedContent) {
        StringBuilder text = new StringBuilder();
        text.append("path: ").append(document.relativePath()).append('\n');
        text.append("language: ").append(document.language()).append('\n');
        if (!document.symbols().isEmpty()) {
            text.append("symbols:");
            for (CodeSymbol symbol : document.symbols()) {
                text.append(' ').append(symbol.name());
            }
            text.append('\n');
        }
        int remaining = Math.max(0, maxEmbeddingChars - text.length());
        if (remaining > 0) {
            text.append(redactedContent, 0, safePrefixEnd(redactedContent, remaining));
        }
        String candidate = text.toString();
        return candidate.substring(0, safePrefixEnd(candidate, maxEmbeddingChars));
    }

    /**
     * Extrait d'un document : préfixe de {@link #DEFAULT_EXCERPT_CHARS} caractères du contenu redigé dont
     * chaque suite de {@code \s} (espace, tabulation, LF, VT, FF, CR) est réduite à une espace, rogné des
     * caractères inférieurs ou égaux à U+0020 en tête et en fin comme {@link String#trim()}, sans couper une
     * paire de substitution. Le chemin relatif tient lieu d'extrait quand rien ne reste (AUD-PRF-05).
     *
     * <p>Un seul balayage, sans {@code Matcher} ni copie du contenu : le tampon garde au plus
     * {@code DEFAULT_EXCERPT_CHARS + 1} caractères (le suivant sert au contrôle de la paire de substitution).
     * Une fois le tampon plein, le balayage s'arrête au premier caractère supérieur à U+0020 : la fin du
     * contenu ne peut plus rogner les premiers caractères. Il ne lit jusqu'à la fin que si tout ce qui suit
     * est formé de caractères inférieurs ou égaux à U+0020, et ne copie jamais plus que le tampon.</p>
     */
    static String excerpt(String relativePath, CharSequence redactedContent) {
        int bufferCapacity = DEFAULT_EXCERPT_CHARS + 1;
        int length = redactedContent.length();
        int position = skipLeadingBlanks(redactedContent);
        StringBuilder buffer = new StringBuilder(bufferCapacity);
        boolean inWhitespaceRun = false;
        boolean complete = true;
        for (; position < length; position++) {
            char current = redactedContent.charAt(position);
            if (buffer.length() >= bufferCapacity) {
                if (current > ' ') {
                    complete = false;
                    break;
                }
            } else if (isCollapsibleWhitespace(current)) {
                if (!inWhitespaceRun) {
                    buffer.append(' ');
                    inWhitespaceRun = true;
                }
            } else {
                buffer.append(current);
                inWhitespaceRun = false;
            }
        }
        if (complete) {
            buffer.setLength(trimmedEnd(buffer));
        }
        if (buffer.isEmpty()) {
            return relativePath;
        }
        return buffer.substring(0, safePrefixEnd(buffer, DEFAULT_EXCERPT_CHARS));
    }

    private static int skipLeadingBlanks(CharSequence value) {
        int position = 0;
        while (position < value.length() && value.charAt(position) <= ' ') {
            position++;
        }
        return position;
    }

    private static int trimmedEnd(CharSequence value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) <= ' ') {
            end--;
        }
        return end;
    }

    /** Les caractères que {@code \s} reconnaît sans l'option UNICODE_CHARACTER_CLASS. */
    private static boolean isCollapsibleWhitespace(char value) {
        return value == ' ' || value == '\t' || value == '\n' || value == '\u000B' || value == '\f' || value == '\r';
    }

    /**
     * Retourne une borne UTF-16 qui ne coupe jamais une paire surrogate. La limite
     * publique reste exprimée en chars pour compatibilité, mais le préfixe produit
     * reste toujours une chaîne Unicode valide.
     */
    private static int safePrefixEnd(CharSequence value, int maxChars) {
        int end = Math.clamp(maxChars, 0, value.length());
        if (end > 0
                && end < value.length()
                && Character.isHighSurrogate(value.charAt(end - 1))
                && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return end;
    }
}
