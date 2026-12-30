package com.nexus.search.semantic.lucene;

import com.nexus.security.PrivateStorageDeletion;
import com.nexus.security.PrivateStoragePolicy;

import com.nexus.config.NexusPaths;
import com.nexus.config.ResultLimitPolicy;
import com.nexus.index.FileCategory;
import com.nexus.search.semantic.SemanticIndexProvenance;
import com.nexus.search.semantic.SemanticIndexSession;
import com.nexus.search.semantic.SemanticSearchHit;
import com.nexus.search.semantic.SemanticSearchIndex;
import com.nexus.search.semantic.SemanticVectorDocument;
import com.nexus.security.SafeFileIO;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.KnnFloatVectorField;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.StringField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.CorruptIndexException;
import org.apache.lucene.index.IndexFormatTooOldException;
import org.apache.lucene.index.IndexFormatTooNewException;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.Term;
import org.apache.lucene.index.VectorSimilarityFunction;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.KnnFloatVectorQuery;
import org.apache.lucene.search.MatchAllDocsQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TermInSetQuery;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.apache.lucene.util.BytesRef;

import java.io.IOException;
import java.io.EOFException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Index vectoriel local dérivé basé sur les capacités kNN natives de Lucene : un document par segment de
 * fichier, un résultat par fichier.
 */
public final class LuceneSemanticSearchIndex implements SemanticSearchIndex {

    private static final String DOCUMENTS_ARGUMENT = "documents";

    private static final System.Logger LOGGER = System.getLogger(LuceneSemanticSearchIndex.class.getName());
    private static final String PROVENANCE_ARGUMENT = "provenance";
    private static final String PATH_FIELD = "path";
    private static final String CATEGORY_FIELD = "category";
    private static final String EXCERPT_FIELD = "excerpt";
    private static final String VECTOR_FIELD = "embedding";
    private static final String SEGMENT_FIELD = "segment";
    private static final String START_LINE_FIELD = "startLine";
    private static final String END_LINE_FIELD = "endLine";
    /** Borne du travail d'une recherche dont quelques fichiers très découpés occupent les premiers rangs. */
    static final int MAX_RETRIEVAL_ROUNDS = 16;
    private static final String RECOVERY_GENERATION_PREFIX = "recovery-";
    private static final Pattern RECOVERY_GENERATION_PATTERN = Pattern.compile(
            "recovery-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final Duration RECOVERY_GENERATION_RETENTION = Duration.ofDays(1);

    private final NexusPaths paths;
    private final int dimensions;
    private final int maxRetrievalRounds;

    public LuceneSemanticSearchIndex(NexusPaths paths, int dimensions) {
        this(paths, dimensions, MAX_RETRIEVAL_ROUNDS);
    }

    LuceneSemanticSearchIndex(NexusPaths paths, int dimensions, int maxRetrievalRounds) {
        this.paths = Objects.requireNonNull(paths, "paths");
        if (dimensions <= 0 || dimensions > 1024) {
            throw new IllegalArgumentException("La dimension de l'index sémantique doit être comprise entre 1 et 1024");
        }
        this.dimensions = dimensions;
        this.maxRetrievalRounds = maxRetrievalRounds;
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    @Override
    public boolean isCompatible(UUID projectId, SemanticIndexProvenance provenance) throws IOException {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(provenance, PROVENANCE_ARGUMENT);
        return readCommitData(projectId, provenance::matches, false);
    }

    @Override
    public String storedModelDigest(UUID projectId) throws IOException {
        Objects.requireNonNull(projectId, "projectId");
        return readCommitData(projectId, SemanticIndexProvenance::modelDigestOf, "");
    }

    private <T> T readCommitData(UUID projectId, Function<Map<String, String>, T> reading, T absent)
            throws IOException {
        Path indexPath = indexPath(projectId);
        if (!Files.exists(indexPath, LinkOption.NOFOLLOW_LINKS)) {
            return absent;
        }
        PrivateStoragePolicy.ensurePrivateDirectory(paths, indexPath);
        try (Directory directory = FSDirectory.open(indexPath)) {
            if (!DirectoryReader.indexExists(directory)) {
                return absent;
            }
            try (DirectoryReader reader = DirectoryReader.open(directory)) {
                return reading.apply(reader.getIndexCommit().getUserData());
            }
        }
    }

    /**
     * Un seul writer pour toute l'indexation (DATA-0074, design D4) : les lots sont accumulés sans
     * commit, la provenance et le contenu deviennent visibles au commit unique, et un échec annule
     * les écritures, de sorte que l'index garde le contenu et la provenance précédents.
     */
    @Override
    public SemanticIndexSession openSession(
            UUID projectId,
            SemanticIndexProvenance provenance,
            boolean rebuild) throws IOException {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(provenance, PROVENANCE_ARGUMENT);
        SemanticSession session = new SemanticSession(projectId, provenance, rebuild);
        if (rebuild) {
            try {
                session.openForRebuild();
            } catch (IOException | RuntimeException failure) {
                try {
                    session.close();
                } catch (IOException | RuntimeException closeFailure) {
                    failure.addSuppressed(closeFailure);
                }
                throw failure;
            }
        }
        return session;
    }

    /**
     * Écritures d'une indexation. Un rebuild ouvre le writer en {@code CREATE} (le commit précédent
     * reste intact jusqu'au commit de la session) et se replie sur une génération de récupération si
     * le commit existant est illisible ; sans rebuild, le writer s'ouvre à la première écriture, de
     * sorte qu'une indexation sans changement ne committe rien.
     */
    private final class SemanticSession implements SemanticIndexSession {
        private final UUID projectId;
        private final SemanticIndexProvenance provenance;
        private final boolean rebuild;
        private final Path root;
        private Path target;
        private Path recovery;
        private Directory directory;
        private IndexWriter writer;
        private boolean dirty;
        private boolean closed;

        private SemanticSession(UUID projectId, SemanticIndexProvenance provenance, boolean rebuild)
                throws IOException {
            this.projectId = projectId;
            this.provenance = provenance;
            this.rebuild = rebuild;
            this.root = paths.projectSemanticLuceneIndex(projectId);
        }

        private void openForRebuild() throws IOException {
            target = indexPath(projectId);
            PrivateStoragePolicy.ensurePrivateDirectory(paths, target);
            try {
                openWriter(target, IndexWriterConfig.OpenMode.CREATE);
            } catch (CorruptIndexException | IndexFormatTooOldException | IndexFormatTooNewException
                    | EOFException failure) {
                // CREATE préserve les commits sains mais ne sait pas lire un commit corrompu :
                // la récupération s'écrit ailleurs, sans supprimer de fichiers encore mappés.
                recovery = root.resolve(RECOVERY_GENERATION_PREFIX + UUID.randomUUID());
                PrivateStoragePolicy.ensurePrivateDirectory(paths, recovery);
                openWriter(recovery, IndexWriterConfig.OpenMode.CREATE);
            }
            dirty = true;
        }

        private IndexWriter writer() throws IOException {
            if (closed) {
                throw new IllegalStateException("La session d'index sémantique est fermée");
            }
            if (writer == null) {
                target = indexPath(projectId);
                PrivateStoragePolicy.ensurePrivateDirectory(paths, target);
                openWriter(target, IndexWriterConfig.OpenMode.CREATE_OR_APPEND);
            }
            return writer;
        }

        private void openWriter(Path path, IndexWriterConfig.OpenMode mode) throws IOException {
            Directory opened = FSDirectory.open(path);
            try {
                writer = new IndexWriter(opened, new IndexWriterConfig()
                        .setOpenMode(mode)
                        .setCommitOnClose(false));
                directory = opened;
            } catch (IOException | RuntimeException failure) {
                opened.close();
                throw failure;
            }
        }

        @Override
        public void applyChanges(List<SemanticVectorDocument> documents, Set<String> removedRelativePaths)
                throws IOException {
            Objects.requireNonNull(documents, DOCUMENTS_ARGUMENT);
            Objects.requireNonNull(removedRelativePaths, "removedRelativePaths");
            if (documents.isEmpty() && removedRelativePaths.isEmpty()) {
                return;
            }
            IndexWriter current = writer();
            dirty = true;
            for (String removedPath : removedRelativePaths) {
                if (removedPath != null && !removedPath.isBlank()) {
                    current.deleteDocuments(new Term(PATH_FIELD, removedPath));
                }
            }
            Map<String, Integer> segments = new HashMap<>();
            for (SemanticVectorDocument document : documents) {
                int segment = segments.merge(document.relativePath(), 1, Integer::sum) - 1;
                if (!rebuild && segment == 0) {
                    current.deleteDocuments(new Term(PATH_FIELD, document.relativePath()));
                }
                current.addDocument(toLuceneDocument(document, segment));
            }
        }

        @Override
        public void commit() throws IOException {
            if (!dirty) {
                return;
            }
            IndexWriter current = writer();
            applyProvenance(current, provenance);
            current.commit();
            dirty = false;
            releaseWriter();
            if (recovery != null) {
                publishRecovery(root, recovery);
                cleanupStaleRecoveryGenerations(root, recovery);
            } else if (rebuild) {
                cleanupStaleRecoveryGenerations(root, target);
            }
        }

        @Override
        public void close() throws IOException {
            if (closed) {
                return;
            }
            closed = true;
            boolean uncommittedRecovery = recovery != null && dirty;
            // commitOnClose faux : les écritures non committées sont annulées.
            releaseWriter();
            if (uncommittedRecovery) {
                try {
                    deleteRecoveryGeneration(recovery);
                } catch (IOException cleanupFailure) {
                    LOGGER.log(System.Logger.Level.DEBUG,
                            "Impossible de supprimer la génération de récupération sémantique abandonnée",
                            cleanupFailure);
                }
            }
        }

        private void releaseWriter() throws IOException {
            IOException failure = null;
            if (writer != null) {
                try {
                    writer.close();
                } catch (IOException closeFailure) {
                    failure = closeFailure;
                }
                writer = null;
            }
            if (directory != null) {
                try {
                    directory.close();
                } catch (IOException closeFailure) {
                    if (failure == null) {
                        failure = closeFailure;
                    } else {
                        failure.addSuppressed(closeFailure);
                    }
                }
                directory = null;
            }
            if (failure != null) {
                throw failure;
            }
        }

        private void publishRecovery(Path indexRoot, Path recoveryGeneration) throws IOException {
            Path temporaryPointer = indexRoot.resolve("current-generation-" + UUID.randomUUID() + ".tmp");
            PrivateStoragePolicy.ensurePrivateFile(paths, temporaryPointer);
            try {
                Files.writeString(temporaryPointer, recoveryGeneration.getFileName().toString(), StandardCharsets.UTF_8,
                        StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS);
                Files.move(temporaryPointer, indexRoot.resolve("current-generation"),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporaryPointer);
            }
        }

        private void cleanupStaleRecoveryGenerations(Path indexRoot, Path activeGeneration) {
            FileTime cutoff = FileTime.from(Instant.now().minus(RECOVERY_GENERATION_RETENTION));
            try {
                cleanupRecoveryGenerations(indexRoot, activeGeneration, cutoff);
            } catch (IOException cleanupFailure) {
                LOGGER.log(
                        System.Logger.Level.DEBUG,
                        "Impossible de nettoyer immédiatement les anciennes générations Lucene sémantiques",
                        cleanupFailure);
            }
        }

        private Document toLuceneDocument(SemanticVectorDocument semanticDocument, int segment) {
            Objects.requireNonNull(semanticDocument, "semanticDocument");
            float[] vector = semanticDocument.vector();
            validateVector(vector);

            Document document = new Document();
            document.add(new StringField(PATH_FIELD, semanticDocument.relativePath(), Field.Store.YES));
            document.add(new StringField(CATEGORY_FIELD, semanticDocument.category().name(), Field.Store.YES));
            document.add(new StoredField(EXCERPT_FIELD, semanticDocument.excerpt()));
            document.add(new StoredField(SEGMENT_FIELD, segment));
            document.add(new StoredField(START_LINE_FIELD, semanticDocument.startLine()));
            document.add(new StoredField(END_LINE_FIELD, semanticDocument.endLine()));
            document.add(new KnnFloatVectorField(VECTOR_FIELD, vector, VectorSimilarityFunction.COSINE));
            return document;
        }
    }

    @Override
    public void delete(UUID projectId) throws IOException {
        PrivateStorageDeletion.deleteDirectory(paths, paths.projectSemanticLuceneIndex(projectId));
    }

    @Override
    public List<SemanticSearchHit> search(UUID projectId, float[] queryVector, int limit) throws IOException {
        validateSearchRequest(projectId, queryVector, limit);

        Path indexPath = indexPath(projectId);
        if (!Files.exists(indexPath, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        PrivateStoragePolicy.ensurePrivateDirectory(paths, indexPath);

        try (Directory directory = FSDirectory.open(indexPath)) {
            if (!DirectoryReader.indexExists(directory)) {
                return List.of();
            }
            try (DirectoryReader reader = DirectoryReader.open(directory)) {
                return search(new IndexSearcher(reader), queryVector, limit);
            }
        }
    }

    void validateSearchRequest(UUID projectId, float[] queryVector, int limit) {
        Objects.requireNonNull(projectId, "projectId");
        validateVector(queryVector);
        if (limit <= 0) {
            throw new IllegalArgumentException("limit doit être strictement positif");
        }
    }

    /**
     * Rend jusqu'à {@code limit} fichiers, chacun par son meilleur segment. Tant qu'il en manque, une nouvelle
     * requête exclut les fichiers trouvés et double le nombre de segments demandés : un fichier très découpé
     * n'occupe qu'une requête. Le travail est borné à {@link #MAX_RETRIEVAL_ROUNDS} requêtes par défaut, chacune d'au plus
     * {@link ResultLimitPolicy#MAX_INTERNAL_RETRIEVAL_LIMIT} segments (ou {@code limit}, s'il est plus grand).
     */
    List<SemanticSearchHit> search(IndexSearcher searcher, float[] queryVector, int limit) throws IOException {
        int documents = searcher.getIndexReader().numDocs();
        if (documents == 0) {
            return List.of();
        }
        int maxRequested = Math.min(documents, Math.max(limit, ResultLimitPolicy.MAX_INTERNAL_RETRIEVAL_LIMIT));
        int requested = Math.min(limit, documents);
        Map<String, SegmentHit> bestByPath = new HashMap<>();
        boolean exhausted = false;
        for (int round = 0; round < maxRetrievalRounds && !exhausted && bestByPath.size() < limit; round++) {
            Query query = new KnnFloatVectorQuery(
                    VECTOR_FIELD, queryVector, requested, excluding(bestByPath.keySet()));
            ScoreDoc[] nearest = searcher.search(query, requested).scoreDocs;
            for (ScoreDoc scoreDoc : nearest) {
                SegmentHit segment = segmentHit(searcher.storedFields().document(scoreDoc.doc), scoreDoc.score);
                bestByPath.merge(segment.hit().relativePath(), segment, SegmentHit::best);
            }
            exhausted = nearest.length < requested;
            requested = (int) Math.min(maxRequested, 2L * requested);
        }
        if (!exhausted && bestByPath.size() < limit) {
            LOGGER.log(System.Logger.Level.WARNING,
                    "Recherche sémantique arrêtée à sa borne de travail : {0} fichier(s) trouvé(s) sur {1} demandé(s)",
                    bestByPath.size(), limit);
        }
        return bestByPath.values().stream()
                .map(SegmentHit::hit)
                .sorted(Comparator.comparingDouble(SemanticSearchHit::score).reversed()
                        .thenComparing(SemanticSearchHit::relativePath))
                .limit(limit)
                .toList();
    }

    /** Filtre qui écarte les chemins déjà trouvés ; aucun filtre pour la première requête. */
    private static Query excluding(Set<String> paths) {
        if (paths.isEmpty()) {
            return null;
        }
        return new BooleanQuery.Builder()
                .add(new MatchAllDocsQuery(), BooleanClause.Occur.MUST)
                .add(new TermInSetQuery(PATH_FIELD, paths.stream().map(BytesRef::new).toList()),
                        BooleanClause.Occur.MUST_NOT)
                .build();
    }

    private static SegmentHit segmentHit(Document document, float score) {
        return new SegmentHit(
                new SemanticSearchHit(
                        document.get(PATH_FIELD),
                        FileCategory.valueOf(document.get(CATEGORY_FIELD)),
                        document.get(EXCERPT_FIELD),
                        clamp(score),
                        storedInt(document, START_LINE_FIELD),
                        storedInt(document, END_LINE_FIELD)),
                storedInt(document, SEGMENT_FIELD));
    }

    private static int storedInt(Document document, String field) {
        return document.getField(field).numericValue().intValue();
    }

    /** Segment trouvé et son rang dans le fichier, qui départage deux segments de même note. */
    private record SegmentHit(SemanticSearchHit hit, int segment) {

        private static SegmentHit best(SegmentHit left, SegmentHit right) {
            int byScore = Double.compare(left.hit().score(), right.hit().score());
            if (byScore != 0) {
                return byScore > 0 ? left : right;
            }
            return left.segment() <= right.segment() ? left : right;
        }
    }

    Path indexPath(UUID projectId) throws IOException {
        Path root = paths.projectSemanticLuceneIndex(projectId);
        Path pointer = root.resolve("current-generation");
        if (!Files.exists(pointer, LinkOption.NOFOLLOW_LINKS)) {
            return root;
        }
        PrivateStoragePolicy.ensurePrivateDirectory(paths, root);
        String generation;
        try (var reader = SafeFileIO.newBufferedReaderNoFollow(pointer, StandardCharsets.UTF_8, 128)) {
            generation = reader.readLine();
            String extraLine = reader.readLine();
            if (generation == null || !isRecoveryGenerationName(generation) || extraLine != null) {
                throw new IOException("Pointeur de récupération sémantique invalide");
            }
        }
        Path selected = root.resolve(generation);
        if (!Files.isDirectory(selected, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Génération sémantique absente : " + selected);
        }
        PrivateStoragePolicy.ensurePrivateDirectory(paths, selected);
        return selected;
    }

    static void cleanupRecoveryGenerations(Path root, Path activeGeneration, FileTime cutoff) throws IOException {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(activeGeneration, "activeGeneration");
        Objects.requireNonNull(cutoff, "cutoff");
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }

        Path normalizedActive = activeGeneration.toAbsolutePath().normalize();
        List<Path> candidates;
        try (var children = Files.list(root)) {
            candidates = children
                    .filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> isRecoveryGenerationName(path.getFileName().toString()))
                    .filter(path -> !path.toAbsolutePath().normalize().equals(normalizedActive))
                    .toList();
        }

        for (Path candidate : candidates) {
            FileTime lastModified = Files.getLastModifiedTime(candidate, LinkOption.NOFOLLOW_LINKS);
            if (lastModified.compareTo(cutoff) < 0) {
                deleteRecoveryGeneration(candidate);
            }
        }
    }

    private static boolean isRecoveryGenerationName(String generation) {
        return RECOVERY_GENERATION_PATTERN.matcher(generation).matches();
    }

    private static void deleteRecoveryGeneration(Path recovery) throws IOException {
        Files.walkFileTree(recovery, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.deleteIfExists(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, IOException failure) throws IOException {
                if (failure != null) {
                    throw failure;
                }
                Files.deleteIfExists(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void applyProvenance(IndexWriter writer, SemanticIndexProvenance provenance) {
        writer.setLiveCommitData(provenance.asCommitData().entrySet());
    }

    private void validateVector(float[] vector) {
        Objects.requireNonNull(vector, "vector");
        if (vector.length != dimensions) {
            throw new IllegalArgumentException(
                    "vector dimension " + vector.length + " does not match index dimension " + dimensions);
        }
        boolean nonZero = false;
        for (float value : vector) {
            if (!Float.isFinite(value)) {
                throw new IllegalArgumentException("vector values must be finite");
            }
            nonZero |= value != 0.0f;
        }
        if (!nonZero) {
            throw new IllegalArgumentException("vector must contain at least one non-zero value");
        }
    }

    private static double clamp(double value) {
        return Math.clamp(value, 0.0d, 1.0d);
    }
}
