package com.nexus.security;

import com.nexus.config.NexusPaths;
import com.nexus.testsupport.SymbolicLinks;
import com.nexus.testsupport.WindowsJunctions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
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

    /** Le parent de NEXUS_HOME n'appartient pas à NEXUS : il n'est ni ouvert ni listé. */
    @Test
    void opensNoDirectoryOutsideTheHome() throws Exception {
        NexusPaths paths = paths();
        Path tree = Files.createDirectories(paths.indexesDirectory().resolve("tree/lucene")).getParent();
        List<Path> opened = new ArrayList<>();

        PrivateStorageDeletion.deleteDirectory(paths, tree, directory -> {
            opened.add(directory);
            return Files.newDirectoryStream(directory);
        });

        assertFalse(Files.exists(tree, LinkOption.NOFOLLOW_LINKS));
        assertFalse(opened.isEmpty());
        assertTrue(opened.stream().allMatch(directory -> directory.startsWith(paths.home())), opened.toString());
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void deletesUnderAParentThatCannotBeListed() throws Exception {
        Path parent = Files.createDirectories(temporaryDirectory.resolve("unlistable"));
        NexusPaths paths = new NexusPaths(parent.resolve("nexus-home"));
        PrivateStoragePolicy.ensurePrivateStorage(paths);
        Path tree = Files.createDirectories(paths.indexesDirectory().resolve("tree"));
        Files.setPosixFilePermissions(parent, PosixFilePermissions.fromString("--x--x--x"));
        try {
            Assumptions.assumeFalse(Files.isReadable(parent), "root lit tout répertoire");

            PrivateStorageDeletion.deleteDirectory(paths, tree);

            assertFalse(Files.exists(tree, LinkOption.NOFOLLOW_LINKS));
        } finally {
            Files.setPosixFilePermissions(parent, PosixFilePermissions.fromString("rwx------"));
        }
    }

    @Test
    void refusesAHomeReplacedByALinkBetweenTheCheckAndItsOpening() throws Exception {
        NexusPaths paths = paths();
        Path tree = Files.createDirectories(paths.indexesDirectory().resolve("tree"));
        Path outside = Files.createDirectories(temporaryDirectory.resolve("outside"));
        Path precious = Files.createDirectories(outside.resolve("indexes/tree")).resolve("precious.txt");
        Files.writeString(precious, "precious");

        assertThrows(IOException.class, () -> PrivateStorageDeletion.deleteDirectory(paths, tree, directory -> {
            if (directory.equals(paths.home())) {
                Files.move(directory, temporaryDirectory.resolve("saved-home"));
                SymbolicLinks.createOrSkip(directory, outside);
            }
            return Files.newDirectoryStream(directory);
        }));

        assertEquals("precious", Files.readString(precious));
    }

    /** Une jonction ancêtre ou un NEXUS_HOME redirigé reste admis, comme par la politique de stockage. */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void deletesUnderAHomeThatIsAnUnchangedJunction() throws Exception {
        Path real = Files.createDirectories(temporaryDirectory.resolve("real-home/indexes/tree"));
        Path home = temporaryDirectory.resolve("junction-home");
        WindowsJunctions.create(home, temporaryDirectory.resolve("real-home"));
        NexusPaths paths = new NexusPaths(home);

        PrivateStorageDeletion.deleteDirectory(paths, paths.indexesDirectory().resolve("tree"));

        assertFalse(Files.exists(real, LinkOption.NOFOLLOW_LINKS));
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
