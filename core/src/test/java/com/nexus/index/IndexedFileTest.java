package com.nexus.index;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexedFileTest {

    private static final IndexedFile INDEXED = new IndexedFile(1L, UUID.randomUUID(), "a.txt", "text", 10L, "hash",
            Instant.EPOCH, 3, FileCategory.DOCUMENTATION);

    @Test
    void sizeDateAndTokenEstimateAreNotADifference() {
        assertFalse(INDEXED.differsFrom(new ScannedFile(Path.of("a.txt"), "a.txt", "text", 11L, "hash",
                Instant.EPOCH.plusSeconds(1), 4, FileCategory.DOCUMENTATION)));
    }

    @Test
    void anotherContentIsADifference() {
        assertTrue(INDEXED.differsFrom(scanned("text", "other", FileCategory.DOCUMENTATION)));
    }

    @Test
    void anotherLanguageIsADifference() {
        assertTrue(INDEXED.differsFrom(scanned("yaml", "hash", FileCategory.DOCUMENTATION)));
    }

    @Test
    void anotherCategoryIsADifference() {
        assertTrue(INDEXED.differsFrom(scanned("text", "hash", FileCategory.OTHER)));
    }

    private static ScannedFile scanned(String language, String hash, FileCategory category) {
        return new ScannedFile(Path.of("a.txt"), "a.txt", language, 10L, hash, Instant.EPOCH, 3, category);
    }
}
