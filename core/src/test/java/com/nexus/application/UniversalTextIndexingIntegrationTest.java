package com.nexus.application;

import com.nexus.config.NexusPaths;
import com.nexus.context.model.ContextItem;
import com.nexus.project.ProjectDescriptor;
import com.nexus.search.semantic.SemanticSearchConfiguration;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Du fichier au contexte servi : même texte à l'indexation et en contexte, fichiers exclus jamais servis. */
class UniversalTextIndexingIntegrationTest {

    @TempDir
    Path temporaryDirectory;

    private Path root;
    private NexusApplication application;
    private ProjectDescriptor project;

    @BeforeEach
    void createProject() throws Exception {
        root = Files.createDirectory(temporaryDirectory.resolve("project")).toRealPath();
        application = NexusApplication.create(
                new NexusPaths(temporaryDirectory.resolve("home")), SemanticSearchConfiguration.disabled());
        project = application.registerProject(root, "universal");
    }

    @AfterEach
    void close() throws IOException {
        application.close();
    }

    @Test
    void aScriptIsFoundByItsContentAndServedInContext() throws Exception {
        write("scripts/deploy.sh", "#!/bin/sh\nrollout_canary_release \"$1\"\n");

        application.index(project.id(), false, false);

        assertTrue(searchPaths("rollout_canary_release").contains("deploy.sh"));
        assertTrue(contextText("rollout_canary_release").contains("rollout_canary_release \"$1\""));
    }

    @Test
    void aFileServesInContextTheTextThatWasIndexed() throws Exception {
        writeBytes("latin1.properties", "libelle=générateur éphémère\n".getBytes(StandardCharsets.ISO_8859_1));
        writeBytes("utf16.txt", "\uFEFFconfiguration périphérique".getBytes(StandardCharsets.UTF_16BE));

        application.index(project.id(), false, false);

        assertTrue(searchPaths("éphémère").contains("latin1.properties"));
        assertTrue(searchPaths("périphérique").contains("utf16.txt"));
        String latin1 = contextText("éphémère");
        assertTrue(latin1.contains("libelle=générateur éphémère"), latin1);
        String utf16 = contextText("périphérique");
        assertTrue(utf16.contains("configuration périphérique"), utf16);
        assertFalse((latin1 + utf16).contains("\uFFFD"));
        assertFalse((latin1 + utf16).contains("\uFEFF"));
    }

    @Test
    void theGitContextNeverServesAFileExcludedFromTheScan() throws Exception {
        write("src/BillingGateway.java", "class BillingGateway {}\n");
        write("infra/BillingGateway.tfvars", "region = \"initial\"\n");
        try (Git git = Git.init().setDirectory(root.toFile()).call()) {
            git.add().addFilepattern(".").call();
            git.commit().setMessage("add BillingGateway").setAuthor("Test", "test@example.invalid")
                    .setCommitter("Test", "test@example.invalid").setSign(false).call();
        }
        write("src/BillingGateway.java", "class BillingGateway { void visibleChange() {} }\n");
        write("infra/BillingGateway.tfvars", "region = \"valeur-exclue\"\n");

        application.index(project.id(), false, false);
        String served = contextText("BillingGateway");

        assertTrue(served.contains("visibleChange"), served);
        assertFalse(served.contains("valeur-exclue"), served);
    }

    private Set<String> searchPaths(String query) throws IOException {
        return application.search(project.id(), query, 5, false).results().stream()
                .map(result -> result.candidate().path().getFileName().toString())
                .collect(Collectors.toSet());
    }

    private String contextText(String query) {
        List<ContextItem> items =
                application.context(project.id(), query, 4_000, Set.of(), Map.of(), false).bundle().items();
        assertFalse(items.isEmpty());
        return items.stream().map(ContextItem::content).collect(Collectors.joining("\n"));
    }

    private void write(String relativePath, String content) throws IOException {
        writeBytes(relativePath, content.getBytes(StandardCharsets.UTF_8));
    }

    private void writeBytes(String relativePath, byte[] content) throws IOException {
        Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.write(file, content);
    }
}
