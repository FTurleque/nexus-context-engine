package com.nexus.application;

import com.nexus.config.NexusPaths;
import com.nexus.project.ProjectDescriptor;
import com.nexus.ranking.RankedCandidate;
import com.nexus.ranking.SemanticHybridContextRanker;
import com.nexus.search.candidate.SearchSignals;
import com.nexus.search.semantic.EmbeddingProvider;
import com.nexus.search.semantic.SemanticSearchConfiguration;
import com.nexus.search.semantic.SemanticSearchIndex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NexusApplicationSemanticConfigurationTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void defaultCompositionKeepsSemanticSearchDisabled() throws Exception {
        Path repository = repository("default-repository");
        Files.writeString(repository.resolve("docs/default.md"), "Cache coordination policy for local requests.");

        NexusApplication application = NexusApplication.create(new NexusPaths(temporaryDirectory.resolve("default-home")));
        ProjectDescriptor project = application.registerProject(repository, "default-semantic-disabled");
        application.index(project.id(), true, false);

        List<RankedCandidate> results = application.search(project.id(), "cache coordination", 5, true).results();

        assertFalse(results.isEmpty());
        assertTrue(results.stream().noneMatch(result -> result.components().containsKey(SearchSignals.SEMANTIC)));
        assertTrue(results.stream().noneMatch(result ->
                result.components().containsKey(SemanticHybridContextRanker.SEMANTIC_RRF_COMPONENT)));
    }

    @Test
    void enabledCompositionIndexesAndSearchesWithMeasuredSemanticRrfWeight() throws Exception {
        Path repository = repository("semantic-repository");
        Files.writeString(
                repository.resolve("docs/cache-control.md"),
                "Coalesce simultaneous misses behind one in-flight load to prevent duplicate backend work.");
        Files.writeString(
                repository.resolve("docs/rendering.md"),
                "Render interface widgets with a responsive layout and accessible labels.");

        CountingSemanticProvider provider = new CountingSemanticProvider();
        SemanticSearchConfiguration configuration = SemanticSearchConfiguration.enabled(provider);
        assertEquals(8.0d, configuration.semanticRrfWeight(), 0.000001d);

        NexusApplication application = NexusApplication.create(
                new NexusPaths(temporaryDirectory.resolve("semantic-home")),
                configuration);
        ProjectDescriptor project = application.registerProject(repository, "semantic-enabled");
        application.index(project.id(), true, false);

        List<RankedCandidate> results = application.search(project.id(), "thundering herd mitigation", 5, true).results();

        assertFalse(results.isEmpty());
        RankedCandidate first = results.getFirst();
        assertEquals(project.rootPath().resolve("docs/cache-control.md"), first.candidate().path());
        assertTrue(first.components().containsKey(SemanticHybridContextRanker.SEMANTIC_RRF_COMPONENT));
        assertTrue(first.components().get(SemanticHybridContextRanker.SEMANTIC_RRF_COMPONENT) > 0.0d);
        assertTrue(first.reasons().stream().anyMatch(reason -> reason.contains("fusion RRF sémantique")));
        assertTrue(first.reasons().stream().anyMatch(reason -> reason.contains("x8.00")));
        assertTrue(provider.calls() >= 3, "Deux documents et la requête doivent être vectorisés");
    }

    @Test
    void compositionWithoutSemanticSearchHasNoNullFieldAndClosesCleanly() throws Exception {
        NexusApplication application = NexusApplication.create(
                new NexusPaths(temporaryDirectory.resolve("disabled-home")),
                SemanticSearchConfiguration.disabled());
        boolean closed = false;
        try {
            assertFalse(application.readiness().semanticSearchEnabled());
            Field semanticIndex = NexusApplication.class.getDeclaredField("semanticSearchIndex");
            semanticIndex.setAccessible(true);
            assertSame(SemanticSearchIndex.disabled(), semanticIndex.get(application));
            application.close();
            closed = true;
        } finally {
            if (!closed) {
                application.close();
            }
        }
    }

    @Test
    void compositionWithSemanticSearchReportsItEnabled() throws Exception {
        try (NexusApplication application = NexusApplication.create(
                new NexusPaths(temporaryDirectory.resolve("enabled-home")),
                SemanticSearchConfiguration.enabled(new CountingSemanticProvider()))) {
            assertTrue(application.readiness().semanticSearchEnabled());
        }
    }

    private Path repository(String name) throws IOException {
        Path repository = temporaryDirectory.resolve(name);
        Files.createDirectories(repository.resolve("docs"));
        return repository;
    }

    private static final class CountingSemanticProvider implements EmbeddingProvider {

        private final AtomicInteger calls = new AtomicInteger();

        @Override
        public String modelId() {
            return "test/semantic-composition";
        }

        @Override
        public int dimensions() {
            return 2;
        }

        @Override
        public float[] embed(String text) {
            calls.incrementAndGet();
            String normalized = text.toLowerCase(Locale.ROOT);
            if (normalized.contains("thundering herd") || normalized.contains("coalesce simultaneous misses")) {
                return new float[]{1.0f, 0.0f};
            }
            return new float[]{0.0f, 1.0f};
        }

        int calls() {
            return calls.get();
        }
    }
}
