package com.nexus.search.semantic;

import com.nexus.index.FileCategory;
import com.nexus.index.SearchDocument;
import com.nexus.index.SemanticIndexing;
import com.nexus.security.RedactedTextFixtures;
import com.nexus.security.SensitiveContentRedactor;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SemanticIndexingServiceTest {

    @Test
    void neverSendsQuotedKeyScalarsToTheEmbeddingProvider() throws Exception {
        var index = new CapturingSemanticIndex(3);
        var texts = new ArrayList<String>();
        EmbeddingProvider provider = new EmbeddingProvider() {
            public String modelId() { return "local/privacy-fixture"; }
            public int dimensions() { return 3; }
            public float[] embed(String text) { texts.add(text); return new float[]{1, 0, 0}; }
        };
        var service = new SemanticIndexingService(provider, index);
        rebuild(service, UUID.randomUUID(), List.of(document("fixture.md",
                "{\"password\": 123456789, \"api_key\": synthetic-unquoted-secret-123456}")));
        assertEquals(1, texts.size());
        for (String value : List.of(texts.getFirst(), index.rebuilt.getFirst().excerpt())) {
            assertFalse(value.contains("123456789"));
            assertFalse(value.contains("synthetic-unquoted-secret-123456"));
            assertTrue(value.contains("[REDACTED]"));
        }
        assertTrue(service.profileId().startsWith("content-v11;"));
    }

    @Test
    void embedsAndExcerptsRedactedTextForEveryMarkKind() throws Exception {
        String text = "password = \"embedded-secret-value-0123\"; visible";
        var embedded = new ArrayList<String>();
        EmbeddingProvider provider = new EmbeddingProvider() {
            public String modelId() { return "local/mark-fixture"; }
            public int dimensions() { return 3; }
            public float[] embed(String value) { embedded.add(value); return new float[]{1, 0, 0}; }
        };
        var index = new CapturingSemanticIndex(3);
        var service = new SemanticIndexingService(provider, index);

        rebuild(service, UUID.randomUUID(), List.of(
                SearchDocument.redacted("trusted.md", "markdown", FileCategory.DOCUMENTATION,
                        RedactedTextFixtures.forged(text, SensitiveContentRedactor.POLICY_VERSION), List.of()),
                SearchDocument.redacted("stale.md", "markdown", FileCategory.DOCUMENTATION,
                        RedactedTextFixtures.forged(text, "secret-redaction-v0"), List.of()),
                document("raw.md", text),
                SearchDocument.redacted("pipeline.md", "markdown", FileCategory.DOCUMENTATION,
                        SensitiveContentRedactor.redactMarked(text), List.of())));

        assertEquals(4, embedded.size());
        // Le contenu marqué à la version courante n'est pas redigé de nouveau (texte forgé laissé tel quel) ;
        // tout autre contenu, brut ou marqué sous une autre version, l'est avant l'embedding.
        assertTrue(embedded.get(0).contains("embedded-secret-value-0123"));
        for (int position = 1; position < 4; position++) {
            assertFalse(embedded.get(position).contains("embedded-secret-value-0123"), embedded.get(position));
            assertTrue(embedded.get(position).contains("[REDACTED]"));
            assertFalse(index.rebuilt.get(position).excerpt().contains("embedded-secret-value-0123"));
        }
    }

    @Test
    void vectorizesDocumentsForRebuildAndIncrementalUpdates() throws Exception {
        CapturingSemanticIndex index = new CapturingSemanticIndex(3);
        EmbeddingProvider provider = new EmbeddingProvider() {
            @Override
            public String modelId() {
                return "test/semantic-model";
            }

            @Override
            public int dimensions() {
                return 3;
            }

            @Override
            public float[] embed(String text) {
                return text.contains("boundary")
                        ? new float[]{1.0f, 0.0f, 0.0f}
                        : new float[]{0.0f, 1.0f, 0.0f};
            }
        };
        SemanticIndexingService service = new SemanticIndexingService(provider, index);
        UUID projectId = UUID.randomUUID();

        rebuild(service, projectId, List.of(document("docs/architecture.md", "domain boundary architecture")));

        assertEquals("test/semantic-model", service.modelId());
        assertEquals(1, index.rebuilt.size());
        assertEquals("docs/architecture.md", index.rebuilt.getFirst().relativePath());
        assertEquals(1.0f, index.rebuilt.getFirst().vector()[0]);

        applyChanges(
                service,
                projectId,
                List.of(document("docs/database.md", "database migration")),
                Set.of("docs/architecture.md"));

        assertEquals(1, index.updated.size());
        assertEquals("docs/database.md", index.updated.getFirst().relativePath());
        assertEquals(Set.of("docs/architecture.md"), index.removed);
        assertTrue(index.updated.getFirst().excerpt().contains("database migration"));
    }

    @Test
    void boundsEachProviderBatchByAggregateEmbeddingCharacters() throws Exception {
        CapturingSemanticIndex index = new CapturingSemanticIndex(3);
        CapturingBatchProvider provider = new CapturingBatchProvider();
        int maxEmbeddingChars = 120;
        SemanticIndexingService service = new SemanticIndexingService(
                provider,
                index,
                maxEmbeddingChars,
                32);

        rebuild(service, UUID.randomUUID(), List.of(
                document("docs/a.md", "a".repeat(100)),
                document("docs/b.md", "b".repeat(100)),
                document("docs/c.md", "c".repeat(100))));

        assertEquals(List.of(1, 1, 1), provider.batchSizes());
        assertTrue(provider.batchCharacterCounts().stream()
                .allMatch(characterCount -> characterCount <= maxEmbeddingChars));
        assertEquals(3, index.rebuilt.size());
    }

    @Test
    void capsTheCompleteEmbeddingTextEvenWhenMetadataExceedsTheLimit() throws Exception {
        CapturingSemanticIndex index = new CapturingSemanticIndex(3);
        CapturingBatchProvider provider = new CapturingBatchProvider();
        int maxEmbeddingChars = 64;
        SemanticIndexingService service = new SemanticIndexingService(
                provider,
                index,
                maxEmbeddingChars,
                32);

        rebuild(service, UUID.randomUUID(), List.of(
                document("docs/" + "very-long-path-".repeat(10) + ".md", "content")));

        assertEquals(List.of(1), provider.batchSizes());
        assertEquals(List.of(maxEmbeddingChars), provider.batchCharacterCounts());
        assertEquals(1, index.rebuilt.size());
    }

    @Test
    void stillBatchesSmallEmbeddingInputsUpToTheDocumentCountLimit() throws Exception {
        CapturingSemanticIndex index = new CapturingSemanticIndex(3);
        CapturingBatchProvider provider = new CapturingBatchProvider();
        SemanticIndexingService service = new SemanticIndexingService(
                provider,
                index,
                1_000,
                2);

        rebuild(service, UUID.randomUUID(), List.of(
                document("a.md", "a"),
                document("b.md", "b"),
                document("c.md", "c")));

        assertEquals(List.of(2, 1), provider.batchSizes());
        assertEquals(3, index.rebuilt.size());
    }

    @Test
    void doesNotSplitSurrogatePairsAtEmbeddingOrExcerptBoundaries() throws Exception {
        CapturingSemanticIndex index = new CapturingSemanticIndex(3);
        String[] embeddedText = {null};
        EmbeddingProvider provider = new EmbeddingProvider() {
            @Override
            public String modelId() {
                return "test/unicode-model";
            }

            @Override
            public int dimensions() {
                return 3;
            }

            @Override
            public float[] embed(String text) {
                embeddedText[0] = text;
                return new float[]{1.0f, 0.0f, 0.0f};
            }
        };

        String path = "docs/unicode.md";
        String header = "path: " + path + "\nlanguage: markdown\n";
        String prefix = "x".repeat(319);
        String content = prefix + "😀tail";
        SemanticIndexingService service = new SemanticIndexingService(
                provider,
                index,
                header.length() + 320,
                1);

        rebuild(service, UUID.randomUUID(), List.of(document(path, content)));

        assertEquals(header + prefix, embeddedText[0]);
        assertEquals(prefix, index.rebuilt.getFirst().excerpt());
        assertFalse(hasIsolatedSurrogate(embeddedText[0]));
        assertFalse(hasIsolatedSurrogate(index.rebuilt.getFirst().excerpt()));
    }

    private static boolean hasIsolatedSurrogate(String value) {
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (Character.isHighSurrogate(current)) {
                if (index + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(index + 1))) {
                    return true;
                }
                index++;
            } else if (Character.isLowSurrogate(current)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void excludesOnlyTheDocumentWhoseSecretExceedsTheRedactionBound() throws Exception {
        var index = new CapturingSemanticIndex(3);
        var texts = new ArrayList<String>();
        EmbeddingProvider provider = new EmbeddingProvider() {
            public String modelId() { return "local/oversized-fixture"; }
            public int dimensions() { return 3; }
            public float[] embed(String text) { texts.add(text); return new float[]{1, 0, 0}; }
        };
        var service = new SemanticIndexingService(provider, index);

        rebuild(service, UUID.randomUUID(), List.of(
                document("big.md", "password = \"" + "x".repeat(5_000) + "\""),
                document("small.md", "password = \"short-secret\" visible")));

        assertEquals(List.of("small.md"), index.rebuilt.stream().map(SemanticVectorDocument::relativePath).toList());
        assertEquals(1, texts.size());
        assertFalse(texts.getFirst().contains("short-secret"));
        assertFalse(index.rebuilt.getFirst().excerpt().contains("short-secret"));
        assertTrue(index.rebuilt.getFirst().excerpt().contains("visible"));
    }

    @Test
    void exposesNoPublicWriteMethodAbsentFromItsPort() {
        Set<String> portMethods = Arrays.stream(SemanticIndexing.class.getMethods())
                .map(Method::getName)
                .collect(Collectors.toSet());
        Set<String> serviceOnly = Arrays.stream(SemanticIndexingService.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .map(Method::getName)
                .filter(name -> !portMethods.contains(name))
                .collect(Collectors.toCollection(TreeSet::new));

        assertEquals(Set.of("defaultProfileId", "modelId", "profileId"), serviceOnly);
    }

    private static void rebuild(SemanticIndexingService service, UUID projectId, List<SearchDocument> documents)
            throws IOException {
        try (SemanticIndexing.Session session = service.openSession(projectId, "test-fingerprint", true)) {
            session.applyChanges(documents, Set.of());
            session.commit();
        }
    }

    private static void applyChanges(
            SemanticIndexingService service,
            UUID projectId,
            List<SearchDocument> documents,
            Set<String> removedRelativePaths) throws IOException {
        try (SemanticIndexing.Session session = service.openSession(projectId, "test-fingerprint", false)) {
            session.applyChanges(documents, removedRelativePaths);
            session.commit();
        }
    }

    private static SearchDocument document(String path, String content) {
        return new SearchDocument(path, "markdown", FileCategory.DOCUMENTATION, content, List.of());
    }

    private static final class CapturingBatchProvider implements EmbeddingProvider {

        private final List<Integer> batchSizes = new ArrayList<>();
        private final List<Integer> batchCharacterCounts = new ArrayList<>();

        @Override
        public String modelId() {
            return "test/batch-model";
        }

        @Override
        public int dimensions() {
            return 3;
        }

        @Override
        public float[] embed(String text) {
            return new float[]{1.0f, 0.0f, 0.0f};
        }

        @Override
        public List<float[]> embedAll(List<String> texts) {
            batchSizes.add(texts.size());
            batchCharacterCounts.add(texts.stream().mapToInt(String::length).sum());
            return texts.stream()
                    .map(text -> new float[]{1.0f, 0.0f, 0.0f})
                    .toList();
        }

        private List<Integer> batchSizes() {
            return List.copyOf(batchSizes);
        }

        private List<Integer> batchCharacterCounts() {
            return List.copyOf(batchCharacterCounts);
        }
    }

    private static final class CapturingSemanticIndex implements SemanticSearchIndex {

        private final int dimensions;
        private List<SemanticVectorDocument> rebuilt = new ArrayList<>();
        private List<SemanticVectorDocument> updated = new ArrayList<>();
        private Set<String> removed = Set.of();

        private CapturingSemanticIndex(int dimensions) {
            this.dimensions = dimensions;
        }

        @Override
        public int dimensions() {
            return dimensions;
        }

        @Override
        public SemanticIndexSession openSession(
                UUID projectId,
                SemanticIndexProvenance provenance,
                boolean rebuild) {
            Objects.requireNonNull(provenance, "provenance");
            return new SemanticIndexSession() {
                @Override
                public void applyChanges(List<SemanticVectorDocument> documents, Set<String> removedRelativePaths) {
                    if (rebuild) {
                        rebuilt = List.copyOf(documents);
                    } else {
                        updated = List.copyOf(documents);
                        removed = Set.copyOf(removedRelativePaths);
                    }
                }

                @Override
                public void commit() {
                    // Capture seulement : rien à publier.
                }

                @Override
                public void close() {
                    // Aucune ressource ouverte.
                }
            };
        }

        @Override
        public List<SemanticSearchHit> search(UUID projectId, float[] queryVector, int limit) {
            return List.of();
        }
    }
}
