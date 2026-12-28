package com.nexus.index.scan;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Les deux règles se testent sur les deux systèmes : seule la composition dépend du système courant. */
class UnreadableEntryPolicyTest {

    private static final Path ENTRY = Path.of("projet", "data", "notes.txt").toAbsolutePath();
    private static final UnreadableEntryPolicy WINDOWS = new UnreadableEntryPolicy(true);
    private static final UnreadableEntryPolicy POSIX = new UnreadableEntryPolicy(false);

    @Test
    void aDeniedAccessIsARefusalOnBothSystems() {
        for (String refused : new String[] {ENTRY.toString(), "notes.txt"}) {
            assertTrue(WINDOWS.refusesAccess(ENTRY, new AccessDeniedException(refused)));
            assertTrue(WINDOWS.refusesOpening(ENTRY, new AccessDeniedException(refused)));
            assertTrue(POSIX.refusesAccess(ENTRY, new AccessDeniedException(refused)));
            assertTrue(POSIX.refusesOpening(ENTRY, new AccessDeniedException(refused)));
        }
    }

    @Test
    void aPlainFileSystemErrorIsARefusalOnlyWhenAFileIsOpenedOnWindows() {
        FileSystemException sharing = new FileSystemException(ENTRY.toString(), null, "fichier utilisé");

        assertTrue(WINDOWS.refusesOpening(ENTRY, sharing));
        assertFalse(POSIX.refusesOpening(ENTRY, sharing));
        assertFalse(WINDOWS.refusesAccess(ENTRY, sharing));
        assertFalse(POSIX.refusesAccess(ENTRY, sharing));
    }

    @Test
    void aReadErrorOrAMissingFileIsNeverARefusal() {
        for (IOException failure : new IOException[] {
                new IOException("Input/output error"), new NoSuchFileException(ENTRY.toString())}) {
            assertFalse(WINDOWS.refusesAccess(ENTRY, failure));
            assertFalse(WINDOWS.refusesOpening(ENTRY, failure));
            assertFalse(POSIX.refusesAccess(ENTRY, failure));
            assertFalse(POSIX.refusesOpening(ENTRY, failure));
        }
    }

    @Test
    void theRefusalOfAnotherPathIsNotTheOneOfTheEntry() {
        for (String refused : new String[] {null, "projet", ENTRY.getRoot().toString()}) {
            assertFalse(WINDOWS.refusesAccess(ENTRY, new AccessDeniedException(refused)));
            assertFalse(WINDOWS.refusesOpening(ENTRY, new AccessDeniedException(refused)));
            assertFalse(POSIX.refusesAccess(ENTRY, new AccessDeniedException(refused)));
            assertFalse(POSIX.refusesOpening(ENTRY, new AccessDeniedException(refused)));
        }
    }

    @Test
    void theRuleFollowsTheFileSystemOfTheProject() {
        assertEquals("\\".equals(ENTRY.getFileSystem().getSeparator()), UnreadableEntryPolicy.of(ENTRY).windows());
    }

    @Test
    void onlyADeniedAccessIsARefusalToTraverseADirectory() throws IOException {
        Path missing = ENTRY.resolveSibling("absent");

        assertThrows(NoSuchFileException.class, () -> POSIX.refusesTraversal(missing));
        assertFalse(WINDOWS.refusesTraversal(missing));
    }
}
