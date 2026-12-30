package com.nexus.search.semantic;

import com.nexus.index.FileCategory;
import com.nexus.index.SearchDocument;
import com.nexus.index.IndexingDiagnostic;
import com.nexus.index.SemanticIndexing;
import com.nexus.search.candidate.LineRange;
import com.nexus.security.PublicDiagnosticPolicy;
import com.nexus.security.redaction.OversizedSecretException;
import com.nexus.security.redaction.RedactedTextFixtures;
import com.nexus.security.redaction.SensitiveContentRedactor;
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
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
        var service = SemanticIndexingServices.of(provider, index);
        rebuild(service, UUID.randomUUID(), List.of(document("fixture.md",
                "{\"password\": 123456789, \"api_key\": synthetic-unquoted-secret-123456}")));
        assertEquals(1, texts.size());
        for (String value : List.of(texts.getFirst(), index.rebuilt.getFirst().excerpt())) {
            assertFalse(value.contains("123456789"));
            assertFalse(value.contains("synthetic-unquoted-secret-123456"));
            assertTrue(value.contains("[REDACTED]"));
        }
        assertTrue(service.profileId().startsWith("content-v14;"));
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
        var service = SemanticIndexingServices.of(provider, index);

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
        SemanticIndexingService service = SemanticIndexingServices.of(provider, index);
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
        SemanticIndexingService service = SemanticIndexingServices.of(
                provider,
                index,
                maxEmbeddingChars,
                32);

        rebuild(service, UUID.randomUUID(), List.of(
                document("docs/a.md", "a".repeat(85)),
                document("docs/b.md", "b".repeat(85)),
                document("docs/c.md", "c".repeat(85))));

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
        SemanticIndexingService service = SemanticIndexingServices.of(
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
    void aSensitiveValueAcrossASegmentBoundaryIsMaskedBeforeTheCut() throws Exception {
        String secret = "embedded-secret-value-0123456789";
        CapturingSemanticIndex index = new CapturingSemanticIndex(3);
        List<String> embedded = new ArrayList<>();
        EmbeddingProvider provider = new CapturingBatchProvider() {
            @Override
            public List<float[]> embedAll(List<String> texts) {
                embedded.addAll(texts);
                return super.embedAll(texts);
            }
        };
        SemanticIndexingService service = SemanticIndexingServices.of(provider, index, 200, 32);

        for (int padding = 100; padding < 200; padding++) {
            rebuild(service, UUID.randomUUID(), List.of(document("docs/a.md",
                    "x".repeat(padding) + " password = \"" + secret + "\" " + "y".repeat(200))));
        }

        assertTrue(embedded.size() > 200);
        for (int start = 0; start + 8 <= secret.length(); start++) {
            String part = secret.substring(start, start + 8);
            assertTrue(embedded.stream().noneMatch(text -> text.contains(part)), part);
        }
    }

    @Test
    void theSegmentLimitIsReportedOnlyWhenItLeavesLinesOut() throws Exception {
        CapturingSemanticIndex index = new CapturingSemanticIndex(3);
        CapturingBatchProvider provider = new CapturingBatchProvider();
        String header = "path: docs/a.md\nlanguage: markdown\n";
        SemanticIndexingService service = new SemanticIndexingService(provider, index, 2 * header.length(), 32, 3);
        String line = "l".repeat(header.length() - 1) + "\n";

        try (SemanticIndexing.Session session = service.openSession(PROJECT_ID, "fp", true)) {
            assertEquals(List.of(), session.applyChanges(
                    List.of(document("docs/a.md", line.repeat(3))), Set.of()));
            assertEquals(List.of(new LineRange(1, 1), new LineRange(2, 2), new LineRange(3, 3)),
                    index.rebuilt.stream().map(vector -> new LineRange(vector.startLine(), vector.endLine())).toList());

            assertEquals(List.of(new IndexingDiagnostic("INDEX_SEMANTIC_SEGMENT_LIMIT", "index sémantique incomplet",
                            "docs/a.md", "borne de 3 segment(s) par fichier, 1 ligne(s) non couverte(s)")),
                    session.applyChanges(List.of(document("docs/a.md", line.repeat(4))), Set.of()));
            assertEquals(3, index.rebuilt.size());
        }
    }

    @Test
    void theSegmentLimitDiagnosticKeepsAnyRepositoryPath() throws Exception {
        String hostile = "password=" + "x".repeat(5_000) + "/a.md";
        PublicDiagnosticPolicy exposure = PublicDiagnosticPolicy.internal();
        assertThrows(OversizedSecretException.class, () -> exposure.text(hostile));
        String content = "l".repeat(99) + "\n";

        for (String path : List.of("app/[id]/page.md", "app/(groupe)/page.md", "C++/a.md", "50%/a.md", hostile)) {
            SemanticIndexingService service = new SemanticIndexingService(
                    new CapturingBatchProvider(), new CapturingSemanticIndex(3), 200, 32, 1);
            try (SemanticIndexing.Session session = service.openSession(PROJECT_ID, "fp", true)) {
                List<IndexingDiagnostic> diagnostics = session.applyChanges(
                        List.of(document(path, content.repeat(5))), Set.of());

                assertEquals(1, diagnostics.size());
                assertEquals("INDEX_SEMANTIC_SEGMENT_LIMIT", diagnostics.getFirst().code());
                assertEquals(path, diagnostics.getFirst().repositoryPath());
                assertTrue(diagnostics.getFirst().detail().startsWith("borne de 1 segment(s) par fichier, "),
                        diagnostics.getFirst().detail());
            }
        }
    }

    @Test
    void theSegmentLimitIsPartOfTheProfileAndIsBounded() {
        CapturingSemanticIndex index = new CapturingSemanticIndex(3);
        CapturingBatchProvider provider = new CapturingBatchProvider();

        assertNotEquals(new SemanticIndexingService(provider, index, 1_000, 32, 1).profileId(),
                new SemanticIndexingService(provider, index, 1_000, 32, 256).profileId());
        assertEquals(SemanticIndexingService.defaultProfileId(),
                SemanticIndexingServices.of(provider, index).profileId());
        assertThrows(IllegalArgumentException.class,
                () -> new SemanticIndexingService(provider, index, 1_000, 32, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new SemanticIndexingService(provider, index, 1_000, 32, 257));
    }

    @Test
    void stillBatchesSmallEmbeddingInputsUpToTheDocumentCountLimit() throws Exception {
        CapturingSemanticIndex index = new CapturingSemanticIndex(3);
        CapturingBatchProvider provider = new CapturingBatchProvider();
        SemanticIndexingService service = SemanticIndexingServices.of(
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
        List<String> embeddedTexts = new ArrayList<>();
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
                embeddedTexts.add(text);
                return new float[]{1.0f, 0.0f, 0.0f};
            }
        };

        String path = "docs/unicode.md";
        String header = "path: " + path + "\nlanguage: markdown\n";
        String prefix = "x".repeat(319);
        String content = prefix + "😀tail";
        SemanticIndexingService service = SemanticIndexingServices.of(
                provider,
                index,
                header.length() + 320,
                1);

        rebuild(service, UUID.randomUUID(), List.of(document(path, content)));

        assertEquals(List.of(header + prefix, header + "😀tail"), embeddedTexts);
        assertEquals(List.of(prefix, "😀tail"),
                index.rebuilt.stream().map(SemanticVectorDocument::excerpt).toList());
        assertTrue(embeddedTexts.stream().noneMatch(SemanticIndexingServiceTest::hasIsolatedSurrogate));
        assertTrue(index.rebuilt.stream().map(SemanticVectorDocument::excerpt)
                .noneMatch(SemanticIndexingServiceTest::hasIsolatedSurrogate));
    }

    @Test
    void excerptCollapsesExactlyTheCharactersTheRegexWhitespaceClassMatches() {
        Pattern whitespace = Pattern.compile("\\s");
        for (char value = 0; value < Character.MAX_VALUE; value++) {
            if (Character.isSurrogate(value)) {
                continue;
            }
            String expected = whitespace.matcher(String.valueOf(value)).matches()
                    ? "a b"
                    : "a" + value + value + "b";
            assertEquals(expected, SemanticIndexingService.excerpt("p.txt", "a" + value + value + "b"),
                    "U+" + Integer.toHexString(value));
        }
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
        var service = SemanticIndexingServices.of(provider, index);

        rebuild(service, UUID.randomUUID(), List.of(
                document("big.md", "password = \"" + "x".repeat(5_000) + "\""),
                document("small.md", "password = \"short-secret\" visible")));

        assertEquals(List.of("small.md"), index.rebuilt.stream().map(SemanticVectorDocument::relativePath).toList());
        assertEquals(1, texts.size());
        assertFalse(texts.getFirst().contains("short-secret"));
        assertFalse(index.rebuilt.getFirst().excerpt().contains("short-secret"));
        assertTrue(index.rebuilt.getFirst().excerpt().contains("visible"));
    }

    // --- AUD-PRF-02 : reprise bornée d'une indisponibilité transitoire --------------------------------

    @Test
    void retriesAnUnavailableProviderWithGrowingDelaysThenIndexesTheSameBatch() throws Exception {
        var index = new CapturingSemanticIndex(3);
        var provider = new ScriptedProvider(
                new EmbeddingProviderUnavailableException("HTTP 503"),
                new EmbeddingProviderUnavailableException("HTTP 503"),
                null);
        var pauses = new ArrayList<java.time.Duration>();
        var service = retryingService(provider, index, pauses::add);

        rebuild(service, UUID.randomUUID(), List.of(document("fixture.md", "contenu stable")));

        assertEquals(3, provider.calls.size());
        assertEquals(provider.calls.getFirst(), provider.calls.get(2), "le même lot est renvoyé à l'identique");
        assertEquals(List.of(java.time.Duration.ofSeconds(2), java.time.Duration.ofSeconds(4)), pauses);
        assertEquals(1, index.rebuilt.size());
    }

    @Test
    void persistentUnavailabilityStopsAtTheMaximumAttemptsAndKeepsEveryCause() {
        var index = new CapturingSemanticIndex(3);
        var provider = new ScriptedProvider(
                new EmbeddingProviderUnavailableException("premier échec"),
                new EmbeddingProviderUnavailableException("deuxième échec"),
                new EmbeddingProviderUnavailableException("dernier échec"),
                null);
        var pauses = new ArrayList<java.time.Duration>();
        var service = retryingService(provider, index, pauses::add);

        var failure = org.junit.jupiter.api.Assertions.assertThrows(EmbeddingProviderUnavailableException.class,
                () -> rebuild(service, PROJECT_ID, SINGLE_DOCUMENT));

        assertEquals("dernier échec", failure.getMessage());
        assertEquals(List.of("premier échec", "deuxième échec"),
                java.util.Arrays.stream(failure.getSuppressed()).map(Throwable::getMessage).toList());
        assertEquals(3, provider.calls.size(), "exactement le nombre maximal d'appels, le quatrième résultat n'est jamais lu");
        assertEquals(2, pauses.size());
        assertTrue(index.rebuilt.isEmpty());
    }

    @Test
    void theSameExceptionInstanceRethrownOnEveryCallIsNotSuppressedIntoItself() {
        var shared = new EmbeddingProviderUnavailableException("même instance");
        var provider = new ScriptedProvider(shared, shared, shared, null);
        var service = retryingService(provider, new CapturingSemanticIndex(3), ignored -> { });

        var failure = org.junit.jupiter.api.Assertions.assertThrows(EmbeddingProviderUnavailableException.class,
                () -> rebuild(service, PROJECT_ID, SINGLE_DOCUMENT));

        org.junit.jupiter.api.Assertions.assertSame(shared, failure);
        assertEquals(3, provider.calls.size());
        assertEquals(0, failure.getSuppressed().length);
    }

    @Test
    void aTimeoutIsNeverRetriedButStillDegradesAsAnUnavailableProvider() {
        var timeout = new EmbeddingProviderTimeoutException("délai dépassé", null);
        var provider = new ScriptedProvider(timeout, null);
        var pauses = new ArrayList<java.time.Duration>();
        var service = retryingService(provider, new CapturingSemanticIndex(3), pauses::add);

        var failure = org.junit.jupiter.api.Assertions.assertThrows(EmbeddingProviderUnavailableException.class,
                () -> rebuild(service, PROJECT_ID, SINGLE_DOCUMENT));

        org.junit.jupiter.api.Assertions.assertSame(timeout, failure);
        assertEquals(1, provider.calls.size());
        assertTrue(pauses.isEmpty());
    }

    @Test
    void aContractErrorIsNeverRetried() {
        var provider = new ScriptedProvider(new java.io.IOException("HTTP 400 : requête refusée"), null);
        var pauses = new ArrayList<java.time.Duration>();
        var service = retryingService(provider, new CapturingSemanticIndex(3), pauses::add);

        var failure = org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
                () -> rebuild(service, PROJECT_ID, SINGLE_DOCUMENT));

        assertEquals("HTTP 400 : requête refusée", failure.getMessage());
        assertEquals(1, provider.calls.size());
        assertTrue(pauses.isEmpty());
    }

    @Test
    void aRuntimeFailureIsNeverRetried() {
        var provider = new ScriptedProvider(new IllegalStateException("bug du modèle"), null);
        var service = retryingService(provider, new CapturingSemanticIndex(3), delay -> { });

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> rebuild(service, PROJECT_ID, SINGLE_DOCUMENT));

        assertEquals(1, provider.calls.size());
    }

    @Test
    void anInterruptionDuringTheWaitStopsWithoutAnotherCallAndKeepsTheInterruptFlag() {
        var provider = new ScriptedProvider(new EmbeddingProviderUnavailableException("HTTP 503"), null);
        var service = retryingService(provider, new CapturingSemanticIndex(3), delay -> {
            throw new InterruptedException("interruption injectée");
        });

        try {
            var failure = org.junit.jupiter.api.Assertions.assertThrows(java.io.InterruptedIOException.class,
                    () -> rebuild(service, PROJECT_ID, SINGLE_DOCUMENT));

            assertEquals(1, provider.calls.size(), "aucun nouvel appel après l'interruption");
            assertTrue(Thread.currentThread().isInterrupted(), "le fil reste marqué interrompu");
            assertTrue(failure.getCause() instanceof InterruptedException);
            assertEquals("HTTP 503", failure.getSuppressed()[0].getMessage());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void anAlreadyInterruptedThreadDoesNotCallTheProviderAgainWithTheDefaultPause() {
        var provider = new ScriptedProvider(new EmbeddingProviderUnavailableException("HTTP 503"), null);
        var service = SemanticIndexingServices.of(provider, new CapturingSemanticIndex(3));

        Thread.currentThread().interrupt();
        try {
            org.junit.jupiter.api.Assertions.assertThrows(java.io.InterruptedIOException.class,
                    () -> rebuild(service, PROJECT_ID, SINGLE_DOCUMENT));

            assertEquals(1, provider.calls.size());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    private static SemanticIndexingService retryingService(
            EmbeddingProvider provider, SemanticSearchIndex index, EmbeddingRetryPolicy.Pause pause) {
        return new SemanticIndexingService(provider, index, SemanticIndexingService.DEFAULT_MAX_EMBEDDING_CHARS,
                SemanticIndexingService.DEFAULT_BATCH_SIZE, SemanticSearchConfiguration.DEFAULT_MAX_SEGMENTS_PER_FILE,
                EmbeddingRetryPolicy.DEFAULT, pause);
    }

    /** Fournisseur dont chaque appel de lot suit le scénario : une exception à lever, ou {@code null} pour réussir. */
    private static final class ScriptedProvider implements EmbeddingProvider {
        private final java.util.ArrayDeque<Exception> script = new java.util.ArrayDeque<>();
        private final List<List<String>> calls = new ArrayList<>();

        private ScriptedProvider(Exception... outcomes) {
            for (Exception outcome : outcomes) {
                script.add(outcome == null ? new SuccessMarker() : outcome);
            }
        }

        @Override
        public String modelId() {
            return "local/scripted";
        }

        @Override
        public int dimensions() {
            return 3;
        }

        @Override
        public float[] embed(String text) {
            return new float[] {1, 0, 0};
        }

        @Override
        public List<float[]> embedAll(List<String> texts) throws java.io.IOException {
            calls.add(List.copyOf(texts));
            Exception outcome = script.isEmpty() ? new SuccessMarker() : script.poll();
            if (outcome instanceof java.io.IOException failure) {
                throw failure;
            }
            if (outcome instanceof RuntimeException failure) {
                throw failure;
            }
            return texts.stream().map(this::embed).toList();
        }
    }

    private static final class SuccessMarker extends Exception {
        private static final long serialVersionUID = 1L;
    }

    // --- AUD-PRF-05 : extrait borné ------------------------------------------------------------------

    private static final Pattern REFERENCE_WHITESPACE = Pattern.compile("\\s+");

    /** Normalisation du contenu entier d'avant AUD-PRF-05 : la sortie à reproduire exactement. */
    private static String referenceExcerpt(String path, String content) {
        String normalized = REFERENCE_WHITESPACE.matcher(content).replaceAll(" ").trim();
        if (normalized.isEmpty()) {
            return path;
        }
        int end = Math.min(SemanticIndexingService.DEFAULT_EXCERPT_CHARS, normalized.length());
        if (end > 0 && end < normalized.length()
                && Character.isHighSurrogate(normalized.charAt(end - 1))
                && Character.isLowSurrogate(normalized.charAt(end))) {
            end--;
        }
        return normalized.substring(0, end);
    }

    private static void assertSameExcerpt(String content) {
        assertEquals(referenceExcerpt("doc/path.md", content), SemanticIndexingService.excerpt("doc/path.md", content),
                () -> "contenu : " + content.chars().limit(40).boxed().toList() + " (" + content.length() + " chars)");
    }

    @Test
    void excerptEqualsTheFullNormalizationOnWhitespaceAndControlCharacterCases() {
        List<String> contents = List.of(
                "", " ", "\t\r\n \u000B\f", "\u0001\u0002", "\u0001 \u0001\u0002 ",
                "abc", "  \t\r\n  abc def\r\n\r\n", "\u0001\u0002  abc \u0001 \u0001 def\u0001 \u0002",
                "a \u0001 b", "a\u0001\u0001  \u0001b", "x\u000By\fz\u2003w", "\u2003abc\u2003", "abc\u0000");
        for (String content : contents) {
            assertSameExcerpt(content);
        }
    }

    @Test
    void excerptEqualsTheFullNormalizationAroundTheBoundAndASurrogatePair() {
        int bound = SemanticIndexingService.DEFAULT_EXCERPT_CHARS;
        List<String> heads = List.of("", "  \t\n", "\u0001\u0001 ");
        List<String> tails = List.of(
                "", " ", "   \n", "\u0001", " \u0001 ", " b", "\u0001b", "\n\n\n b ", "b  ", "\uD83D\uDE00x",
                "\uD83D\uDE00", " \uD83D\uDE00", "\u0001\u0001 \u0001");
        for (String head : heads) {
            for (int visible = bound - 4; visible <= bound + 3; visible++) {
                for (String tail : tails) {
                    assertSameExcerpt(head + "a".repeat(visible) + tail);
                    // Paire de substitution à cheval sur la 320e position.
                    assertSameExcerpt(head + "a".repeat(visible) + "\uD83D\uDE00" + tail);
                    // Suite de blancs à cheval sur la 320e position, puis du texte.
                    assertSameExcerpt(head + "a".repeat(visible) + " \t \n" + tail + "z");
                }
            }
        }
        // Blancs répétés dans le préfixe : chaque suite compte pour une espace.
        assertSameExcerpt(("ab \n\t  ").repeat(200));
        assertSameExcerpt(("ab\u0001 \u0001").repeat(200));
    }

    @Test
    void blankExcerptFallsBackToTheRelativePath() {
        assertEquals("doc/path.md", SemanticIndexingService.excerpt("doc/path.md", "  \t\r\n\f  "));
        assertEquals("doc/path.md", SemanticIndexingService.excerpt("doc/path.md", ""));
        assertEquals("doc/path.md", SemanticIndexingService.excerpt("doc/path.md", "\u0001 \u0002"));
    }

    @Test
    void excerptOfAnEightMebibyteContentStopsReadingAfterTheFirstThousandCharacters() {
        int size = 8 * 1024 * 1024;
        StringBuilder content = new StringBuilder(size);
        while (content.length() < size) {
            content.append("mot  \tsuivant\n");
        }
        content.setLength(size);
        String text = content.toString();
        AccessCountingSequence instrumented = new AccessCountingSequence(text);

        String excerpt = SemanticIndexingService.excerpt("big.md", instrumented);

        assertEquals(referenceExcerpt("big.md", text), excerpt);
        assertEquals(SemanticIndexingService.DEFAULT_EXCERPT_CHARS, excerpt.length());
        assertTrue(instrumented.highestIndexRead < 1_000,
                "lecture arrêtée avant 1 000 caractères, dernier index lu : " + instrumented.highestIndexRead);
    }

    @Test
    void excerptOfALongTrailingBlankRunReadsToTheEndButKeepsTheSameResult() {
        String content = "début" + " ".repeat(200_000);
        AccessCountingSequence instrumented = new AccessCountingSequence(content);

        assertEquals("début", SemanticIndexingService.excerpt("x.md", instrumented));
        assertEquals(content.length() - 1, instrumented.highestIndexRead);
    }

    /** Séquence qui retient le plus grand index lu ; le contenu reste celui de la chaîne fournie. */
    private static final class AccessCountingSequence implements CharSequence {
        private final String content;
        private int highestIndexRead = -1;

        private AccessCountingSequence(String content) {
            this.content = content;
        }

        @Override
        public int length() {
            return content.length();
        }

        @Override
        public char charAt(int index) {
            highestIndexRead = Math.max(highestIndexRead, index);
            return content.charAt(index);
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            throw new UnsupportedOperationException("L'extrait ne copie pas le contenu");
        }

        @Override
        public String toString() {
            throw new UnsupportedOperationException("L'extrait ne copie pas le contenu");
        }
    }

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final List<SearchDocument> SINGLE_DOCUMENT = List.of(document("fixture.md", "contenu"));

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

    private static class CapturingBatchProvider implements EmbeddingProvider {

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
        public void delete(UUID projectId) {
            throw new UnsupportedOperationException("Suppression non attendue dans ce test");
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
