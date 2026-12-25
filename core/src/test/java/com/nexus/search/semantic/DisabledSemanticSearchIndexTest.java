package com.nexus.search.semantic;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Implémentation sans effet du port sémantique : recherche désactivée, jamais {@code null}. */
class DisabledSemanticSearchIndexTest {

    private static final SemanticIndexProvenance PROVENANCE =
            new SemanticIndexProvenance("fingerprint", "provider", "model", 3, "profile", 1);

    @Test
    void reportsItselfDisabledWithoutDimensionsNorCompatibility() throws Exception {
        SemanticSearchIndex disabled = SemanticSearchIndex.disabled();

        assertFalse(disabled.enabled());
        assertEquals(0, disabled.dimensions());
        assertFalse(disabled.isCompatible(UUID.randomUUID(), PROVENANCE));
        assertSame(disabled, SemanticSearchIndex.disabled());
    }

    @Test
    void searchesNothingAndClosesWithoutEffect() throws Exception {
        SemanticSearchIndex disabled = SemanticSearchIndex.disabled();

        assertTrue(disabled.search(UUID.randomUUID(), new float[] {1, 0, 0}, 5).isEmpty());
        assertDoesNotThrow(disabled::close);
        assertDoesNotThrow(disabled::close);
    }

    @Test
    void refusesToOpenASessionAsACompositionDefect() {
        SemanticSearchIndex disabled = SemanticSearchIndex.disabled();
        UUID projectId = UUID.randomUUID();

        assertThrows(IllegalStateException.class, () -> disabled.openSession(projectId, PROVENANCE, true));
        NullPointerException missingProvenance = assertThrows(NullPointerException.class,
                () -> disabled.openSession(projectId, null, false));
        assertTrue(missingProvenance.getMessage().contains("provenance"));
    }

    @Test
    void enabledImplementationsDefaultToEnabled() {
        SemanticSearchIndex custom = new SemanticSearchIndex() {
            @Override
            public int dimensions() {
                return 3;
            }

            @Override
            public void delete(UUID projectId) {
                throw new UnsupportedOperationException("Suppression non attendue dans ce test");
            }

            @Override
            public SemanticIndexSession openSession(UUID projectId, SemanticIndexProvenance provenance, boolean rebuild) {
                throw new UnsupportedOperationException();
            }

            @Override
            public java.util.List<SemanticSearchHit> search(UUID projectId, float[] queryVector, int limit) {
                return java.util.List.of();
            }
        };

        assertTrue(custom.enabled());
    }
}
