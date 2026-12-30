package com.nexus.index.jdt;

import com.nexus.config.NexusPaths;
import com.nexus.security.PrivateStoragePolicy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Composant interne du provider JDT LS. */
final class JdtProcessLauncher {
    static Process start(JdtConfiguration configuration, Path projectRoot) throws IOException {
        Path launcher = launcherJar(configuration.installationDirectory());
        Path platformConfiguration = platformConfigurationDirectory(configuration.installationDirectory());
        Path workspace = workspaceFor(configuration, projectRoot);
        List<String> command = new ArrayList<>();
        command.add(configuration.javaCommand());
        command.add("-Declipse.application=org.eclipse.jdt.ls.core.id1");
        command.add("-Dosgi.bundles.defaultStartLevel=4");
        command.add("-Declipse.product=org.eclipse.jdt.ls.core.product");
        command.add("-Dlog.level=ERROR");
        command.add("-Xmx1G");
        command.add("--add-modules=ALL-SYSTEM");
        command.add("--add-opens=java.base/java.util=ALL-UNNAMED");
        command.add("--add-opens=java.base/java.lang=ALL-UNNAMED");
        command.add("-jar");
        command.add(launcher.toString());
        command.add("-configuration");
        command.add(platformConfiguration.toString());
        command.add("-data");
        command.add(workspace.toString());

        BoundedJdtProcessBuilder builder =
                new BoundedJdtProcessBuilder(command, configuration.trustedProjectRoots());
        builder.directory(projectRoot.toFile());
        builder.environment().remove("CLIENT_PORT");
        builder.environment().remove("CLIENT_HOST");
        return builder.start();
    }

    private static Path launcherJar(Path installationDirectory) throws IOException {
        Path plugins = installationDirectory.resolve("plugins");
        if (!Files.isDirectory(plugins)) {
            throw new IOException("Répertoire plugins JDT LS introuvable : " + plugins);
        }
        try (var files = Files.list(plugins)) {
            return EquinoxLauncherSelector.latest(files)
                    .orElseThrow(() -> new IOException("Launcher Equinox JDT LS introuvable dans " + plugins));
        }
    }

    private static Path platformConfigurationDirectory(Path installationDirectory) throws IOException {
        String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String directoryName;
        if (osName.contains("win")) {
            directoryName = "config_win";
        } else if (osName.contains("mac")) {
            directoryName = "config_mac";
        } else {
            directoryName = "config_linux";
        }
        Path directory = installationDirectory.resolve(directoryName);
        if (!Files.isDirectory(directory) && !osName.contains("win") && !osName.contains("mac")) {
            Path unixFallback = installationDirectory.resolve("config_unix");
            if (Files.isDirectory(unixFallback)) {
                return unixFallback;
            }
        }
        if (!Files.isDirectory(directory)) {
            throw new IOException("Configuration JDT LS introuvable : " + directory);
        }
        return directory;
    }

    static Path workspaceFor(JdtConfiguration configuration, Path projectRoot) throws IOException {
        Path workspaceRoot = configuration.workspaceRoot();
        Path storageHome = workspaceRoot.getParent();
        if (storageHome == null) {
            throw new IOException("Racine de workspaces JDT LS sans parent : " + workspaceRoot);
        }
        NexusPaths storagePaths = new NexusPaths(storageHome);
        PrivateStoragePolicy.ensurePrivateDirectory(storagePaths, workspaceRoot);
        Path workspace = workspaceRoot.resolve(NexusPaths.jdtWorkspaceName(projectRoot));
        PrivateStoragePolicy.ensurePrivateDirectory(storagePaths, workspace);
        return workspace;
    }
}
