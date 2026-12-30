package com.nexus.search.semantic;

import com.nexus.index.IndexingDiagnostic;
import com.nexus.index.SemanticIndexing;
import com.nexus.index.SearchDocument;
import com.nexus.search.semantic.DocumentSegmenter.DocumentSegment;
import com.nexus.search.semantic.DocumentSegmenter.Segmentation;
import com.nexus.security.redaction.OversizedSecretException;
import com.nexus.security.redaction.SensitiveContentRedactor;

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
    /**
     * Version du texte vectorisé. Tout changement de ce texte l'incrémente : décodage du fichier, redaction, symboles
     * extraits, en-tête, découpage. Une indexation incrémentale garde les vecteurs des fichiers inchangés : sans
     * incrément, l'index mêlerait deux préparations.
     */
    private static final int CONTENT_PROFILE_VERSION = 14;

    private final EmbeddingProvider embeddingProvider;
    private final SemanticSearchIndex semanticSearchIndex;
    private final int maxEmbeddingChars;
    private final int batchSize;
    private final int maxSegmentsPerFile;
    private final DocumentSegmenter segmenter;
    private final EmbeddingRetryPolicy retryPolicy;
    private final EmbeddingRetryPolicy.Pause pause;

    /** Les caractères que {@code \s} reconnaît sans l'option UNICODE_CHARACTER_CLASS : espace, \t, \n, VT, \f, \r. */
    private static final String COLLAPSIBLE_WHITESPACE = " \t\n\u000B\f\r";

    public SemanticIndexingService(
            EmbeddingProvider embeddingProvider,
            SemanticSearchIndex semanticSearchIndex,
            int maxEmbeddingChars,
            int batchSize,
            int maxSegmentsPerFile) {
        this(embeddingProvider, semanticSearchIndex, maxEmbeddingChars, batchSize, maxSegmentsPerFile,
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
            int maxSegmentsPerFile,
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
        SemanticSearchConfiguration.requireMaxSegmentsPerFile(maxSegmentsPerFile);
        this.maxEmbeddingChars = maxEmbeddingChars;
        this.batchSize = batchSize;
        this.maxSegmentsPerFile = maxSegmentsPerFile;
        this.segmenter = new DocumentSegmenter(maxEmbeddingChars, maxSegmentsPerFile);
        this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy");
        this.pause = Objects.requireNonNull(pause, "pause");
    }

    public String modelId() {
        return embeddingProvider.modelId();
    }

    public String profileId() {
        return profileId(maxEmbeddingChars, maxSegmentsPerFile);
    }

    public static String defaultProfileId() {
        return profileId(DEFAULT_MAX_EMBEDDING_CHARS, SemanticSearchConfiguration.DEFAULT_MAX_SEGMENTS_PER_FILE);
    }

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public boolean isCompatible(UUID projectId, String canonicalFingerprint) throws IOException {
        return semanticSearchIndex.isCompatible(
                projectId, provenance(canonicalFingerprint, comparedModelDigest(projectId)));
    }

    /**
     * Ouvre les écritures d'une indexation : les lots sont vectorisés puis accumulés sans commit,
     * la provenance n'est publiée qu'au {@link IndexingSession#commit()}. Une reconstruction publie
     * l'empreinte servie ; une mise à jour garde celle de l'index, et le modèle servi doit l'égaler avant
     * le premier vecteur, quel qu'ait été le résultat de {@link #isCompatible}.
     */
    @Override
    public IndexingSession openSession(UUID projectId, String canonicalFingerprint, boolean rebuild)
            throws IOException {
        String modelDigest = rebuild ? servedModelDigest() : semanticSearchIndex.storedModelDigest(projectId);
        return new IndexingSession(semanticSearchIndex.openSession(
                projectId, provenance(canonicalFingerprint, modelDigest), rebuild), modelDigest, rebuild);
    }

    /**
     * Empreinte à comparer : celle que le fournisseur sert, ou à défaut de réponse exploitable celle de l'index.
     * Une mise à jour qui ne vectorise rien garde ainsi l'index ; toute vectorisation revérifie le modèle.
     */
    private String comparedModelDigest(UUID projectId) throws IOException {
        try {
            return embeddingProvider.modelDigest().orElse("");
        } catch (IOException unusable) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "code=embedding_model_unverified : empreinte du modèle illisible, vérifiée avant tout vecteur");
            return semanticSearchIndex.storedModelDigest(projectId);
        }
    }

    private String servedModelDigest() throws IOException {
        return retrying(() -> embeddingProvider.modelDigest().orElse(""));
    }

    /** Appel au fournisseur que {@link #retrying} peut reprendre. */
    @FunctionalInterface
    private interface ProviderCall<T> {
        T call() throws IOException;
    }

    /** Écritures vectorisées d'une indexation ; voir {@link SemanticIndexSession}. */
    public final class IndexingSession implements SemanticIndexing.Session {
        private final SemanticIndexSession delegate;

        private final String modelDigest;
        private boolean modelServed;
        private boolean vectorized;

        private IndexingSession(SemanticIndexSession delegate, String modelDigest, boolean modelServed) {
            this.delegate = delegate;
            this.modelDigest = modelDigest;
            this.modelServed = modelServed;
        }

        @Override
        public List<IndexingDiagnostic> applyChanges(List<SearchDocument> documents, Set<String> removedRelativePaths)
                throws IOException {
            List<IndexingDiagnostic> diagnostics = new ArrayList<>();
            delegate.applyChanges(vectorize(documents, diagnostics), removedRelativePaths);
            return List.copyOf(diagnostics);
        }

        @Override
        public void commit() throws IOException {
            if (vectorized) {
                // Un modèle remplacé entre deux lots mêlerait deux espaces vectoriels.
                requireSameModel();
            }
            delegate.commit();
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }

        /**
         * Redige chaque document une seule fois, avant son découpage : aucune valeur sensible n'est coupée en
         * deux segments avant d'être masquée, et embedding et extrait partent de ce texte. Un document que la
         * redaction refuse est écarté seul.
         */
        private List<SemanticVectorDocument> vectorize(List<SearchDocument> documents, List<IndexingDiagnostic> diagnostics)
                throws IOException {
            Objects.requireNonNull(documents, "documents");
            List<SemanticVectorDocument> vectors = new ArrayList<>(documents.size());
            SegmentBatch batch = new SegmentBatch();
            for (SearchDocument document : documents) {
                String content;
                try {
                    content = document.safeContent();
                } catch (OversizedSecretException exception) {
                    LOGGER.log(System.Logger.Level.WARNING, "Document exclu de l'index sémantique : "
                            + document.relativePath() + " (" + OversizedSecretException.PUBLIC_REASON + ")");
                    continue;
                }
                Segmentation segmentation = segmenter.segment(document, content);
                if (segmentation.uncoveredLines() > 0) {
                    diagnostics.add(segmentLimitDiagnostic(document, segmentation.uncoveredLines()));
                }
                for (DocumentSegment segment : segmentation.segments()) {
                    if (!batch.accepts(segment)) {
                        embedInto(vectors, batch);
                        batch = new SegmentBatch();
                    }
                    batch.add(document, segment);
                }
            }
            embedInto(vectors, batch);
            return List.copyOf(vectors);
        }

        /** Diagnostic interne : la projection publique du rapport le filtre en sortie (CLI, REST, MCP). */
        private IndexingDiagnostic segmentLimitDiagnostic(SearchDocument document, long uncoveredLines) {
            return new IndexingDiagnostic("INDEX_SEMANTIC_SEGMENT_LIMIT", "index sémantique incomplet",
                    document.relativePath(), "borne de " + maxSegmentsPerFile + " segment(s) par fichier, "
                    + uncoveredLines + " ligne(s) non couverte(s)");
        }

        /** Segments d'une requête au fournisseur : au plus {@code batchSize}, et une fenêtre de texte cumulé. */
        private final class SegmentBatch {
            private final List<SearchDocument> documents = new ArrayList<>();
            private final List<DocumentSegment> segments = new ArrayList<>();
            private final List<String> texts = new ArrayList<>();
            private int chars;

            private boolean accepts(DocumentSegment segment) {
                return texts.isEmpty()
                        || (texts.size() < batchSize && segment.length() <= maxEmbeddingChars - chars);
            }

            private void add(SearchDocument document, DocumentSegment segment) {
                documents.add(document);
                segments.add(segment);
                texts.add(segment.text());
                chars += segment.length();
            }
        }

        private void embedInto(List<SemanticVectorDocument> vectors, SegmentBatch batch) throws IOException {
            if (batch.texts.isEmpty()) {
                return;
            }
            if (!modelServed) {
                requireSameModel();
                modelServed = true;
            }
            this.vectorized = true;
            List<float[]> embedded = retrying(() -> Objects.requireNonNull(
                    embeddingProvider.embedAll(List.copyOf(batch.texts)), "embedding vectors"));
            if (embedded.size() != batch.texts.size()) {
                throw new IOException(
                        "Le provider d'embeddings " + embeddingProvider.modelId()
                                + " a produit " + embedded.size() + " vecteur(s) pour " + batch.texts.size()
                                + " segment(s)");
            }
            for (int index = 0; index < embedded.size(); index++) {
                SearchDocument document = batch.documents.get(index);
                DocumentSegment segment = batch.segments.get(index);
                float[] vector = Objects.requireNonNull(embedded.get(index), "embedding vector");
                validateDimensions(vector);
                vectors.add(new SemanticVectorDocument(
                        document.relativePath(),
                        document.category(),
                        excerpt(document.relativePath(), segment.content()),
                        segment.lines().startLine(),
                        segment.lines().endLine(),
                        vector));
            }
        }

        private void validateDimensions(float[] vector) throws IOException {
            if (vector.length != embeddingProvider.dimensions()) {
                throw new IOException(
                        "Le provider d'embeddings " + embeddingProvider.modelId()
                                + " a produit un vecteur de dimension " + vector.length
                                + " au lieu de " + embeddingProvider.dimensions());
            }
        }

        private void requireSameModel() throws IOException {
            if (!servedModelDigest().equals(modelDigest)) {
                throw new IOException("Le modèle d'embeddings " + embeddingProvider.modelId()
                        + " a changé de contenu pendant l'indexation ou depuis la précédente : relancez l'indexation");
            }
        }
    }

    /**
     * Appelle le fournisseur (AUD-PRF-02) : une {@link EmbeddingProviderUnavailableException} est
     * reprise, au plus {@code maxAttempts} appels au total ; un {@link EmbeddingProviderTimeoutException}
     * ou toute autre erreur sort au premier appel (une reprise après délai le multiplierait). Après
     * le dernier appel, la dernière indisponibilité sort, les précédentes en exceptions supprimées.
     */
    private <T> T retrying(ProviderCall<T> call) throws IOException {
        List<EmbeddingProviderUnavailableException> previous = new ArrayList<>();
        for (int attempt = 1; ; attempt++) {
            try {
                return call.call();
            } catch (EmbeddingProviderTimeoutException timeout) {
                throw timeout;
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

    private SemanticIndexProvenance provenance(String canonicalFingerprint, String modelDigest) {
        return SemanticIndexProvenance.current(
                canonicalFingerprint,
                embeddingProvider,
                profileId(),
                modelDigest);
    }

    /** La borne de segments entre dans le profil : la changer change ce que l'index couvre. */
    private static String profileId(int maxEmbeddingChars, int maxSegmentsPerFile) {
        return "content-v" + CONTENT_PROFILE_VERSION
                + ";redactionPolicy=" + SensitiveContentRedactor.POLICY_VERSION
                + ";maxEmbeddingChars=" + maxEmbeddingChars
                + ";maxSegmentsPerFile=" + maxSegmentsPerFile
                + ";excerptChars=" + DEFAULT_EXCERPT_CHARS;
    }

    /**
     * Extrait d'un segment (AUD-PRF-05) : les {@link #DEFAULT_EXCERPT_CHARS} premiers caractères du contenu
     * redigé, suites de {@code \s} réduites à une espace, rogné comme {@link String#trim()}, sans couper une
     * paire de substitution ; le chemin relatif quand rien ne reste. Un seul balayage, tampon de
     * {@code DEFAULT_EXCERPT_CHARS + 1} caractères : une fois plein, il s'arrête au premier caractère
     * supérieur à U+0020, sauf si tout le reste est blanc.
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
        return COLLAPSIBLE_WHITESPACE.indexOf(value) >= 0;
    }

    /**
     * Retourne une borne UTF-16 qui ne coupe jamais une paire surrogate. La limite
     * publique reste exprimée en chars pour compatibilité, mais le préfixe produit
     * reste toujours une chaîne Unicode valide.
     */
    static int safePrefixEnd(CharSequence value, int maxChars) {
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
