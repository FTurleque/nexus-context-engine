package com.nexus.security;

import com.nexus.config.NexusPaths;
import com.nexus.testsupport.SymbolicLinks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrivateStorageDeletionTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void deletesTheDirectoryAndLeavesItsSiblings() throws Exception {
        NexusPaths paths = paths();
        Path removed = paths.projectIndexDirectory(UUID.randomUUID());
        Path sibling = paths.projectIndexDirectory(UUID.randomUUID());
        for (Path directory : new Path[] {removed, sibling}) {
            Files.createDirectories(directory.resolve("lucene/nested"));
            Files.writeString(directory.resolve("lucene/segments_1"), "segment");
        }

        PrivateStorageDeletion.deleteDirectory(paths, removed);

        assertFalse(Files.exists(removed, LinkOption.NOFOLLOW_LINKS));
        assertEquals("segment", Files.readString(sibling.resolve("lucene/segments_1")));
        assertDoesNotThrow(() -> PrivateStorageDeletion.deleteDirectory(paths, removed));
    }

    @Test
    void refusesHomeItselfAnythingOutsideItAndARegularFile() throws Exception {
        NexusPaths paths = paths();
        Path outside = Files.createDirectories(temporaryDirectory.resolve("outside"));
        Path file = Files.writeString(paths.home().resolve("nexus.db"), "database");

        for (Path refused : new Path[] {paths.home(), outside, paths.home().resolve("../outside"), file}) {
            assertThrows(IOException.class, () -> PrivateStorageDeletion.deleteDirectory(paths, refused));
        }

        assertTrue(Files.isDirectory(outside));
        assertEquals("database", Files.readString(file));
    }

    @Test
    void refusesASymbolicComponentAndNeverFollowsALinkInsideTheTree() throws Exception {
        NexusPaths paths = paths();
        Path outside = Files.createDirectories(temporaryDirectory.resolve("outside"));
        Files.writeString(outside.resolve("precious.txt"), "precious");
        Path linked = paths.indexesDirectory().resolve("linked");
        SymbolicLinks.createOrSkip(linked, outside);
        Path tree = Files.createDirectories(paths.indexesDirectory().resolve("tree"));
        SymbolicLinks.createOrSkip(tree.resolve("inner"), outside);

        assertThrows(IOException.class, () -> PrivateStorageDeletion.deleteDirectory(paths, linked));
        assertThrows(IOException.class,
                () -> PrivateStorageDeletion.deleteDirectory(paths, linked.resolve("child")));
        PrivateStorageDeletion.deleteDirectory(paths, tree);

        assertTrue(Files.isSymbolicLink(linked));
        assertFalse(Files.exists(tree, LinkOption.NOFOLLOW_LINKS));
        assertEquals("precious", Files.readString(outside.resolve("precious.txt")));
    }

    private NexusPaths paths() throws IOException {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        PrivateStoragePolicy.ensurePrivateStorage(paths);
        return paths;
    }
}
