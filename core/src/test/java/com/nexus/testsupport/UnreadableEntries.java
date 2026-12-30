package com.nexus.testsupport;

import org.junit.jupiter.api.Assumptions;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Retire l'accès en lecture à un fichier ou à un répertoire : refus par ACL sous Windows, aucun droit sous
 * POSIX. {@link #close()} rend les droits d'origine.
 *
 * <p>Un compte privilégié lit malgré le refus : le test est alors ignoré sur un poste de développement, et
 * échoue quand {@code CI} est défini, comme {@link SymbolicLinks}.</p>
 */
public final class UnreadableEntries implements AutoCloseable {

    private final Path entry;
    private final List<AclEntry> originalAcl;
    private final Set<PosixFilePermission> originalPermissions;

    private UnreadableEntries(Path entry) throws IOException {
        this.entry = entry;
        PosixFileAttributeView posix = Files.getFileAttributeView(
                entry, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        originalPermissions = posix == null ? null : posix.readAttributes().permissions();
        originalAcl = posix == null ? acl(entry).getAcl() : null;
    }

    public static UnreadableEntries deny(Path entry) throws IOException {
        UnreadableEntries denied = new UnreadableEntries(entry);
        denied.apply(AclEntryPermission.READ_DATA);
        return denied.requireDenied(isReadable(entry));
    }

    /** Refuse aussi les attributs ; Windows les rend encore si le répertoire parent se laisse lister. */
    public static UnreadableEntries denyAttributes(Path entry) throws IOException {
        UnreadableEntries denied = new UnreadableEntries(entry);
        denied.apply(AclEntryPermission.READ_DATA, AclEntryPermission.READ_ATTRIBUTES);
        return denied.requireDenied(isReadable(entry));
    }

    /** Laisse lister un répertoire sans laisser atteindre ses entrées ; POSIX seulement. */
    public static UnreadableEntries denyTraversal(Path directory) throws IOException {
        UnreadableEntries denied = new UnreadableEntries(directory);
        Files.setPosixFilePermissions(directory, Set.of(PosixFilePermission.OWNER_READ));
        return denied.requireDenied(Files.isExecutable(directory));
    }

    /** Un compte privilégié passe outre : le test est ignoré, ou échoue quand la CI exige le refus. */
    private UnreadableEntries requireDenied(boolean stillAllowed) throws IOException {
        if (stillAllowed) {
            close();
            String message = "Le compte de test lit une entrée dont l'accès est refusé : " + entry.getFileName();
            if (SymbolicLinks.required(System.getenv(), null)) {
                fail(message + " (refus exigé en CI)");
            }
            Assumptions.abort(message);
        }
        return this;
    }

    private void apply(AclEntryPermission... permissions) throws IOException {
        if (originalPermissions != null) {
            Files.setPosixFilePermissions(entry, Set.of());
            return;
        }
        List<AclEntry> acl = new ArrayList<>(originalAcl);
        acl.addFirst(AclEntry.newBuilder()
                .setType(AclEntryType.DENY)
                .setPrincipal(entry.getFileSystem().getUserPrincipalLookupService()
                        .lookupPrincipalByName(System.getProperty("user.name")))
                .setPermissions(permissions)
                .build());
        acl(entry).setAcl(acl);
    }

    @Override
    public void close() throws IOException {
        if (originalPermissions != null) {
            Files.setPosixFilePermissions(entry, originalPermissions);
        } else {
            acl(entry).setAcl(originalAcl);
        }
    }

    private static AclFileAttributeView acl(Path entry) {
        return Files.getFileAttributeView(entry, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
    }

    private static boolean isReadable(Path entry) throws IOException {
        if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
            try (DirectoryStream<Path> ignored = Files.newDirectoryStream(entry)) {
                return true;
            } catch (AccessDeniedException denied) {
                return false;
            }
        }
        try (var ignored = Files.newInputStream(entry)) {
            return true;
        } catch (AccessDeniedException denied) {
            return false;
        }
    }
}
