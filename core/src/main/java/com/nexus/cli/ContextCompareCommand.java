package com.nexus.cli;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexus.application.NexusApplication;
import com.nexus.application.NexusConfiguration;
import com.nexus.exposure.PublicOutput;
import com.nexus.security.ProjectTextDecoder;
import com.nexus.security.ProjectTextDecoder.TextKind;
import com.nexus.security.PublicDiagnosticPolicy;
import com.nexus.security.SafeFileIO;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

/**
 * Lecture des deux fichiers de {@code context-compare}. Aucun projet, index ni {@code NEXUS_HOME} n'est ouvert.
 * Les fichiers sont nommés par l'utilisateur, hors de tout projet : lecture bornée, sans suivre de lien symbolique.
 */
final class ContextCompareCommand {

    /** Borne cumulée des deux fichiers : celle d'un corps REST et d'une trame MCP. */
    static final int MAX_DOCUMENT_BYTES = 1_048_576;

    private static final ObjectMapper JSON =
            new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private ContextCompareCommand() {
    }

    static PublicOutput.ContextComparison run(String beforeFile, String afterFile) throws IOException {
        NexusConfiguration.installSecurityPostureFromEnvironment();
        byte[] before = read("before", beforeFile, MAX_DOCUMENT_BYTES);
        byte[] after = read("after", afterFile, MAX_DOCUMENT_BYTES - before.length);
        return NexusApplication.compareContexts(parse("before", before), parse("after", after));
    }

    private static byte[] read(String name, String file, int remaining) throws IOException {
        Path document = path(name, file);
        try (InputStream input = openRegularFile(document)) {
            byte[] content = input.readNBytes(remaining + 1);
            if (content.length > remaining) {
                throw new IllegalArgumentException(
                        "before et after dépassent ensemble " + MAX_DOCUMENT_BYTES + " octets");
            }
            return content;
        } catch (NoSuchFileException missing) {
            throw new IOException("Document " + name + " introuvable", missing);
        } catch (IOException unreadable) {
            throw new IOException("Document " + name + " illisible (fichier ordinaire attendu, sans lien symbolique) : "
                    + PublicDiagnosticPolicy.internal().text(PublicDiagnosticPolicy.causeMessage(unreadable)), unreadable);
        }
    }

    /** Un tube se bloquerait dès l'ouverture : le type est vérifié avant, sans suivre de lien. */
    private static InputStream openRegularFile(Path file) throws IOException {
        if (!Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isRegularFile()) {
            throw new IOException("type de fichier refusé");
        }
        return SafeFileIO.newInputStreamNoFollow(file, MAX_DOCUMENT_BYTES + 1L);
    }

    private static Path path(String name, String file) {
        try {
            return Path.of(file);
        } catch (InvalidPathException invalid) {
            throw new IllegalArgumentException("Chemin du document " + name + " invalide", invalid);
        }
    }

    /** Le message de Jackson cite le document : il n'est pas repris. */
    private static Object parse(String name, byte[] content) {
        TextKind kind = ProjectTextDecoder.classify(content);
        if (kind != TextKind.UTF_8 && kind != TextKind.UTF_16_BOM) {
            throw new IllegalArgumentException(name + " doit être en UTF-8, ou en UTF-16 avec une marque d'ordre");
        }
        try {
            return JSON.readValue(ProjectTextDecoder.decode(content, kind), Object.class);
        } catch (JsonProcessingException invalid) {
            throw new IllegalArgumentException(name + " n'est pas un document JSON valide", invalid);
        }
    }
}
