package com.nexus.index.scan;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Suffixes de fichiers de clés ou de coffres que le scan exclut toujours, quelle que soit leur casse. */
class ProjectIgnoreMatcherSensitiveSuffixTest {

    private static final List<String> SENSITIVE_SUFFIXES = List.of(".pem", ".key", ".p12", ".pfx", ".jks",
            ".keystore", ".kdbx", ".ppk");

    @TempDir
    Path temporaryDirectory;

    @Test
    void excludesEverySensitiveSuffixIncludingPuttyKeys() throws Exception {
        Path root = Files.createDirectory(temporaryDirectory.resolve("project")).toRealPath();
        ProjectIgnoreMatcher matcher = new ProjectIgnoreMatcher(root);

        assertTrue(matcher.isIgnored(root.resolve("keys/deploy.ppk"), false));
        assertTrue(matcher.isIgnored(root.resolve("KEYS/Deploy.PPK"), false));
        for (String suffix : SENSITIVE_SUFFIXES) {
            assertTrue(matcher.isIgnored(root.resolve("secrets/store" + suffix), false), suffix);
            assertTrue(matcher.isIgnored(root.resolve("store" + suffix.toUpperCase(java.util.Locale.ROOT)), false), suffix);
        }
    }

    @Test
    void keepsNeighbouringNamesAndDirectoriesNamedLikeAKeyFile() throws Exception {
        Path root = Files.createDirectory(temporaryDirectory.resolve("project")).toRealPath();
        ProjectIgnoreMatcher matcher = new ProjectIgnoreMatcher(root);

        assertFalse(matcher.isIgnored(root.resolve("keys/deploy.ppk.md"), false));
        assertFalse(matcher.isIgnored(root.resolve("keys/deploy.ppkx"), false));
        assertFalse(matcher.isIgnored(root.resolve("docs/ppk-format.md"), false));
        assertFalse(matcher.isIgnored(root.resolve("keys.ppk"), true));
    }
}
