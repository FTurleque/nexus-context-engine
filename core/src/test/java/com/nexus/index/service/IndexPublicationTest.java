package com.nexus.index.service;

import com.nexus.index.IndexWriteSession;
import com.nexus.index.IndexedFileUpdate;
import com.nexus.index.IndexingDiagnostic;
import com.nexus.index.SearchDocument;
import com.nexus.index.SemanticIndexing;
import com.nexus.search.SearchIndexSession;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Fermeture sans publication : chaque session est fermée, la canonique en dernier, et aucun échec ne se perd. */
class IndexPublicationTest {

    private final List<String> closed = new ArrayList<>();

    @Test
    void closesEverySessionWhenNothingFails() throws IOException {
        publication(null, null).close();
        assertEquals(List.of("lexical", "semantic", "canonical"), closed);

        closed.clear();
        new IndexPublication(new LexicalSession(null), null, new CanonicalSession()).close();
        assertEquals(List.of("lexical", "canonical"), closed);
    }

    @Test
    void aLexicalFailureStillClosesTheOtherSessions() {
        IOException lexical = new IOException("lexical");

        assertSame(lexical, closeFailure(publication(lexical, null)));

        assertEquals(List.of("lexical", "semantic", "canonical"), closed);
        assertEquals(0, lexical.getSuppressed().length);
    }

    @Test
    void aLexicalFailureWithoutSemanticIndexStillClosesTheCanonicalSession() {
        IOException lexical = new IOException("lexical");

        assertSame(lexical, closeFailure(
                new IndexPublication(new LexicalSession(lexical), null, new CanonicalSession())));

        assertEquals(List.of("lexical", "canonical"), closed);
    }

    @Test
    void aSemanticFailureStillClosesTheCanonicalSession() {
        IOException semantic = new IOException("semantic");

        assertSame(semantic, closeFailure(publication(null, semantic)));

        assertEquals(List.of("lexical", "semantic", "canonical"), closed);
    }

    @Test
    void theSecondFailureIsAttachedToTheFirst() {
        IOException lexical = new IOException("lexical");
        IOException semantic = new IOException("semantic");

        assertSame(lexical, closeFailure(publication(lexical, semantic)));

        assertArrayEquals(new Throwable[] {semantic}, lexical.getSuppressed());
        assertEquals(List.of("lexical", "semantic", "canonical"), closed);
    }

    @Test
    void runtimeFailuresAreWrappedWithTheirCause() {
        RuntimeException lexical = new IllegalStateException("lexical");
        RuntimeException semantic = new IllegalStateException("semantic");

        IOException failure = closeFailure(publication(lexical, semantic));

        assertSame(lexical, failure.getCause());
        assertEquals(1, failure.getSuppressed().length);
        assertSame(semantic, assertInstanceOf(IOException.class, failure.getSuppressed()[0]).getCause());
        assertEquals(List.of("lexical", "semantic", "canonical"), closed);
    }

    private static IOException closeFailure(IndexPublication publication) {
        return assertThrows(IOException.class, publication::close);
    }

    private IndexPublication publication(Exception lexicalFailure, Exception semanticFailure) {
        return new IndexPublication(
                new LexicalSession(lexicalFailure), new SemanticSession(semanticFailure), new CanonicalSession());
    }

    private void close(String session, Exception failure) throws IOException {
        closed.add(session);
        if (failure instanceof IOException io) {
            throw io;
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
    }

    private final class LexicalSession implements SearchIndexSession {
        private final Exception failure;

        private LexicalSession(Exception failure) {
            this.failure = failure;
        }

        @Override
        public void applyChanges(List<SearchDocument> documents, Set<String> removedPaths) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void commit() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void close() throws IOException {
            IndexPublicationTest.this.close("lexical", failure);
        }
    }

    private final class SemanticSession implements SemanticIndexing.Session {
        private final Exception failure;

        private SemanticSession(Exception failure) {
            this.failure = failure;
        }

        @Override
        public List<IndexingDiagnostic> applyChanges(List<SearchDocument> documents, Set<String> removedPaths) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void commit() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void close() throws IOException {
            IndexPublicationTest.this.close("semantic", failure);
        }
    }

    private final class CanonicalSession implements IndexWriteSession {

        @Override
        public void stage(List<IndexedFileUpdate> updates) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void publish(Set<String> removedPaths) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void close() {
            closed.add("canonical");
        }
    }
}
