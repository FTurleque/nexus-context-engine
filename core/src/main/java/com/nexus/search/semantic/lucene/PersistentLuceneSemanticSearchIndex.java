package com.nexus.search.semantic.lucene;

import com.nexus.config.NexusPaths;
import com.nexus.search.lucene.PersistentLuceneReaderSupport;
import com.nexus.search.semantic.SemanticIndexProvenance;
import com.nexus.search.semantic.SemanticIndexSession;
import com.nexus.search.semantic.SemanticSearchHit;
import com.nexus.search.semantic.SemanticSearchIndex;
import com.nexus.search.semantic.SemanticVectorDocument;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Index sémantique de production conservant uniquement les readers/searchers chauds.
 *
 * <p>Les mutations et le recovery restent délégués à
 * {@link LuceneSemanticSearchIndex}. En particulier, un rebuild invalide d'abord
 * le reader persistant local ; les lecteurs indépendants suivent les nouveaux
 * commits, ou changent de répertoire après récupération d'un commit corrompu.</p>
 */
public final class PersistentLuceneSemanticSearchIndex implements SemanticSearchIndex {

    private static final String PROJECT_ID_ARGUMENT = "projectId";
    private static final String PROVENANCE_ARGUMENT = "provenance";

    static final int MAX_CACHED_PROJECTS = 100;

    private final int dimensions;
    private final LuceneSemanticSearchIndex operationScoped;
    private final PersistentLuceneReaderSupport readers;

    public PersistentLuceneSemanticSearchIndex(NexusPaths paths, int dimensions) {
        this(paths, dimensions, MAX_CACHED_PROJECTS);
    }

    PersistentLuceneSemanticSearchIndex(NexusPaths paths, int dimensions, int cacheCapacity) {
        this.operationScoped = new LuceneSemanticSearchIndex(paths, dimensions);
        this.dimensions = this.operationScoped.dimensions();
        this.readers = new PersistentLuceneReaderSupport(paths, cacheCapacity);
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    @Override
    public boolean isCompatible(UUID projectId, SemanticIndexProvenance provenance) throws IOException {
        Objects.requireNonNull(projectId, PROJECT_ID_ARGUMENT);
        Objects.requireNonNull(provenance, PROVENANCE_ARGUMENT);
        readers.ensureOpen();
        // Lecture sur le reader en cache (DATA-0074), sans DirectoryReader supplémentaire.
        return readers.readCommitMetadata(
                projectId, operationScoped.indexPath(projectId), provenance::matches, false);
    }

    @Override
    public String storedModelDigest(UUID projectId) throws IOException {
        Objects.requireNonNull(projectId, PROJECT_ID_ARGUMENT);
        readers.ensureOpen();
        return readers.readCommitMetadata(
                projectId, operationScoped.indexPath(projectId), SemanticIndexProvenance::modelDigestOf, "");
    }

    @Override
    public SemanticIndexSession openSession(
            UUID projectId,
            SemanticIndexProvenance provenance,
            boolean rebuild) throws IOException {
        Objects.requireNonNull(projectId, PROJECT_ID_ARGUMENT);
        Objects.requireNonNull(provenance, PROVENANCE_ARGUMENT);
        readers.ensureOpen();
        if (rebuild) {
            readers.invalidate(projectId);
        }
        SemanticIndexSession session = operationScoped.openSession(projectId, provenance, rebuild);
        return new SemanticIndexSession() {
            @Override
            public void applyChanges(List<SemanticVectorDocument> documents, Set<String> removedRelativePaths)
                    throws IOException {
                session.applyChanges(documents, removedRelativePaths);
            }

            @Override
            public void commit() throws IOException {
                session.commit();
                readers.refreshIfCached(projectId, operationScoped.indexPath(projectId));
            }

            @Override
            public void close() throws IOException {
                session.close();
            }
        };
    }

    @Override
    public List<SemanticSearchHit> search(UUID projectId, float[] queryVector, int limit) throws IOException {
        readers.ensureOpen();
        operationScoped.validateSearchRequest(projectId, queryVector, limit);
        Path indexPath = operationScoped.indexPath(projectId);
        return readers.search(
                projectId,
                indexPath,
                searcher -> operationScoped.search(searcher, queryVector, limit),
                () -> operationScoped.search(projectId, queryVector, limit));
    }

    @Override
    public void delete(UUID projectId) throws IOException {
        // Le reader est fermé d'abord : Windows refuse de supprimer un fichier encore mappé.
        readers.invalidate(projectId);
        operationScoped.delete(projectId);
    }

    @Override
    public void close() throws IOException {
        readers.close();
    }

    int cachedProjectCount() {
        return readers.cachedProjectCount();
    }

    long openedReaderCount() {
        return readers.openedReaderCount();
    }
}
