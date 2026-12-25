package com.nexus.security;

import com.nexus.config.NexusPaths;
import com.nexus.testsupport.SymbolicLinks;
import com.nexus.testsupport.WindowsJunctions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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

    @Test
    void theFallbackDeletesTheTreeAndNeverFollowsALinkInsideIt() throws Exception {
        NexusPaths paths = paths();
        Path outside = Files.createDirectories(temporaryDirectory.resolve("outside"));
        Files.writeString(outside.resolve("precious.txt"), "precious");
        Path tree = Files.createDirectories(paths.indexesDirectory().resolve("tree/lucene")).getParent();
        Files.writeString(tree.resolve("lucene/segments_1"), "segment");
        SymbolicLinks.createOrSkip(tree.resolve("inner"), outside);

        assertNull(PrivateStorageDeletion.deleteTree(tree, Files::newDirectoryStream));

        assertFalse(Files.exists(tree, LinkOption.NOFOLLOW_LINKS));
        assertEquals("precious", Files.readString(outside.resolve("precious.txt")));
    }

    /** Le répertoire contrôlé devient un lien juste avant son ouverture : rien n'est supprimé hors de NEXUS. */
    @Test
    void theFallbackRefusesADirectoryReplacedByALinkBetweenTheCheckAndItsOpening() throws Exception {
        assertSubstitutionRefused(SymbolicLinks::createOrSkip);
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void theFallbackRefusesADirectoryReplacedByAJunctionBetweenTheCheckAndItsOpening() throws Exception {
        assertSubstitutionRefused(WindowsJunctions::create);
    }

    private void assertSubstitutionRefused(LinkCreator link) throws Exception {
        NexusPaths paths = paths();
        Path outside = Files.createDirectories(temporaryDirectory.resolve("outside"));
        Files.writeString(outside.resolve("precious.txt"), "precious");
        Path index = Files.createDirectories(paths.indexesDirectory().resolve("index"));
        Files.writeString(index.resolve("segments_1"), "segment");
        Path saved = temporaryDirectory.resolve("saved");

        IOException refusal = PrivateStorageDeletion.deleteTree(index, directory -> {
            Files.move(directory, saved);
            link.create(directory, outside);
            return Files.newDirectoryStream(directory);
        });

        assertNotNull(refusal);
        assertTrue(refusal.getMessage().contains("remplacé"), refusal.getMessage());
        assertEquals("precious", Files.readString(outside.resolve("precious.txt")));
        assertEquals("segment", Files.readString(saved.resolve("segments_1")));
    }

    @FunctionalInterface
    private interface LinkCreator {
        void create(Path link, Path target) throws IOException;
    }

    @Test
    void refusalsNameTheDirectoryRelativelyToTheHome() throws Exception {
        NexusPaths paths = paths();
        Files.writeString(Files.createDirectories(paths.indexesDirectory()).resolve("file"), "x");

        IOException refusal = assertThrows(IOException.class,
                () -> PrivateStorageDeletion.requireDeletable(paths, paths.indexesDirectory().resolve("file/child")));

        assertEquals("Répertoire NEXUS attendu : NEXUS_HOME/indexes/file", refusal.getMessage());
    }

    private NexusPaths paths() throws IOException {
        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        PrivateStoragePolicy.ensurePrivateStorage(paths);
        return paths;
    }
}
