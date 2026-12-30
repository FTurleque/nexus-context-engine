package com.nexus.index.jdt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Une installation incomplète est refusée avant tout démarrage, avec l'élément absent. */
class JdtProcessLauncherTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void namesTheMissingPartOfTheInstallation() throws Exception {
        Path installation = Files.createDirectory(temporaryDirectory.resolve("jdtls"));
        assertRefusal("Répertoire plugins JDT LS introuvable : " + installation.resolve("plugins"));

        Path plugins = Files.createDirectory(installation.resolve("plugins"));
        Files.createFile(plugins.resolve("org.eclipse.equinox.launcher.win32.jar"));
        assertRefusal("Launcher Equinox JDT LS introuvable dans " + plugins);

        Files.createFile(plugins.resolve("org.eclipse.equinox.launcher_1.7.0.jar"));
        assertRefusal("Configuration JDT LS introuvable : " + installation.resolve("config_"));

        for (String name : new String[]{"config_win", "config_mac", "config_linux"}) {
            Files.createDirectory(installation.resolve(name));
        }
        assertRefusal("Analyse JDT LS refusée pour le projet non approuvé");
    }

    private void assertRefusal(String message) {
        JdtConfiguration configuration = JdtProviders.configuration(
                temporaryDirectory.resolve("jdtls"), temporaryDirectory.resolve("home/workspaces"), "java",
                Duration.ofSeconds(1), 1);

        IOException refusal = assertThrows(
                IOException.class, () -> JdtProcessLauncher.start(configuration, temporaryDirectory));

        assertTrue(refusal.getMessage().startsWith(message), refusal.getMessage());
    }
}
