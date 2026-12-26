package com.nexus.application;

import com.nexus.config.NexusPaths;
import com.nexus.context.ContextBundle;
import com.nexus.context.model.ContextItem;
import com.nexus.index.IndexingReport;
import com.nexus.project.ProjectDescriptor;
import com.nexus.search.semantic.SemanticSearchConfiguration;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
    void aSkillScriptIsIndexedButNotSearchable() throws Exception {
        write(".claude/skills/deploy/scripts/run.py", "rollout_skill_marker = 1\n");
        write("run.py", "voisin = 1\n");

        IndexingReport report = application.index(project.id(), false, false).report();

        assertEquals("{python=2}", report.statistics().filesByLanguage().toString());
        assertFalse(searchPaths("rollout_skill_marker").contains("run.py"));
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
            commitAll(git);
        }
        write("src/BillingGateway.java", "class BillingGateway { void visibleChange() {} }\n");
        write("infra/BillingGateway.tfvars", "region = \"valeur-exclue\"\n");

        application.index(project.id(), false, false);
        String served = contextText("BillingGateway");

        assertTrue(served.contains("visibleChange"), served);
        assertFalse(served.contains("valeur-exclue"), served);
    }

    @Test
    void theGitContextIgnoresTheDirectoryThatATargetFileReplaces() throws Exception {
        write("deploy/.pgpass", "db:5432:*:app:valeur-exclue\n");
        write("deploy/legacy.txt", "ancienne-procedure\n");
        write("infra/client-acme-prod.tfvars", "region = \"valeur-exclue\"\n");
        write("secrets/client-beta", "valeur-exclue\n");
        write("src/BillingGateway.java", "class BillingGateway {}\n");
        try (Git git = Git.init().setDirectory(root.toFile()).call()) {
            commitAll(git);
            deleteTree(root.resolve("deploy"));
            write("deploy", "BillingGateway visibleDeploy\n");
            write("src/BillingGateway.java", "class BillingGateway { void visibleChange() {} }\n");
            application.index(project.id(), false, false);

            String unstaged = contextText("BillingGateway visibleDeploy");
            git.rm().setCached(true).addFilepattern("deploy/.pgpass").addFilepattern("deploy/legacy.txt").call();
            git.add().addFilepattern(".").call();
            String staged = contextText("BillingGateway visibleDeploy");

            assertTrue(unstaged.contains("Patch non indexé"), unstaged);
            assertTrue(staged.contains("Patch indexé") && staged.contains("+BillingGateway visibleDeploy"), staged);
            for (String served : List.of(unstaged, staged)) {
                assertTrue(served.contains("visibleChange"), served);
                for (String excluded : List.of(
                        "valeur-exclue", "ancienne-procedure", ".pgpass", "client-acme-prod", "client-beta")) {
                    assertFalse(served.contains(excluded), served);
                }
            }
        }
    }

    @Test
    void anUnreadableInstructionIsReportedWithoutFailingTheContext() throws Exception {
        write("src/BillingGateway.java", "class BillingGateway {}\n");
        writeBytes("AGENTS.md", "\uFEFFpassword=valeur-exclue".getBytes(Charset.forName("UTF-32LE")));
        write("CLAUDE.md", "Voir @docs/rules.md\n");
        writeBytes("docs/rules.md", new byte[] {'a', 0, 'b'});
        write(".agents/skills/billing/SKILL.md",
                "---\nname: billing\ndescription: BillingGateway billing\n---\nvaleur-exclue\0\n");

        application.index(project.id(), false, false);
        ContextBundle bundle = application.context(
                project.id(), "BillingGateway", 4_000, Set.of(), Map.of(), true).bundle();

        String served = bundle.items().stream().map(ContextItem::content).collect(Collectors.joining("\n"));
        assertTrue(served.contains("class BillingGateway"), served);
        assertFalse(served.contains("valeur-exclue"), served);
        assertFalse(served.contains("\0"), served);
        String diagnostics = bundle.metadata().get("taskMaterializationDiagnostics").toString();
        assertTrue(diagnostics.contains("AGENTS.md"), diagnostics);
        assertTrue(diagnostics.contains("docs/rules.md") || diagnostics.contains("docs\\rules.md"), diagnostics);
        assertFalse(diagnostics.contains(root.toString()), diagnostics);
        String skillDiagnostics = bundle.metadata().get("skillDiagnostics").toString();
        assertTrue(skillDiagnostics.contains("billing non chargé : Contenu binaire"), skillDiagnostics);
    }

    private static void commitAll(Git git) throws Exception {
        git.add().addFilepattern(".").call();
        git.commit().setMessage("add BillingGateway").setAuthor("Test", "test@example.invalid")
                .setCommitter("Test", "test@example.invalid").setSign(false).call();
    }

    private static void deleteTree(Path directory) throws IOException {
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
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
