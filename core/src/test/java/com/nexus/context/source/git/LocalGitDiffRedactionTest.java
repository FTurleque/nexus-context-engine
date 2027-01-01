package com.nexus.context.source.git;

import com.nexus.context.model.ContextFragment;
import com.nexus.context.source.ContextDiscoveryLimits;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import com.nexus.security.ProjectFileLimits;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.ObjectId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static com.nexus.testsupport.GitExclusions.PROJECT_RULES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Diff servi en contexte : lignes des versions complètes redigées, patch omis sinon. */
class LocalGitDiffRedactionTest {

    @TempDir
    Path root;

    private Git git;

    @BeforeEach
    void init() throws Exception {
        ProjectFileLimits.resetForTests();
        git = Git.init().setDirectory(root.toFile()).call();
        git.getRepository().getConfig().setString("core", null, "autocrlf", "false");
        git.getRepository().getConfig().save();
    }

    @AfterEach
    void close() {
        git.close();
        ProjectFileLimits.resetForTests();
    }

    static Stream<String> secretsOpenedBeforeTheHunk() {
        String dashes = "-".repeat(5);
        String body = "  FAKEa\n  FAKEb\n  FAKEc\n  FAKEd\n  FAKEe\n";
        return Stream.of(
                "token: |\n" + body + "visible: 1\n",
                dashes + "BEGIN RSA PRIVATE KEY" + dashes + "\n" + body
                        + dashes + "END RSA PRIVATE KEY" + dashes + "\nvisible: 1\n",
                "db_password = <<EOF\n" + body + "EOF\nvisible: 1\n");
    }

    @ParameterizedTest
    @MethodSource("secretsOpenedBeforeTheHunk")
    void aValueOpenedOutsideTheHunkStaysMasked(String content) throws Exception {
        write("conf.txt", content);
        commit();
        write("conf.txt", content.replace("visible: 1", "visible: 2"));

        String unstaged = text(discover("conf.txt"));
        git.add().addFilepattern("conf.txt").call();
        String staged = text(discover("conf.txt"));

        for (String patch : List.of(unstaged, staged)) {
            assertTrue(patch.contains("+visible: 2"), patch);
            assertTrue(patch.contains("@@ -"), patch);
            assertFalse(patch.matches("(?s).*FAKE[a-e].*"), patch);
        }
    }

    @Test
    void aChangedSecretStaysReportedWithBothValuesMasked() throws Exception {
        write("app.properties", "a=1\npassword=FAKE1\n");
        commit();
        write("app.properties", "a=1\npassword=FAKE2\n");

        String patch = text(discover("app.properties"));

        assertTrue(patch.contains("-password=[REDACTED]\n+password=[REDACTED]\n"), patch);
        assertFalse(patch.contains("FAKE"), patch);
    }

    @Test
    void anAddedOrDeletedFileIsMasked() throws Exception {
        write("gone.properties", "password=FAKEgone\n");
        commit();
        Files.delete(root.resolve("gone.properties"));
        write("new.properties", "password=FAKEnew\n");
        git.add().addFilepattern("new.properties").call();

        String patch = text(discover("gone.properties", "new.properties"));

        assertTrue(patch.contains("-password=[REDACTED]"), patch);
        assertTrue(patch.contains("+password=[REDACTED]"), patch);
        assertFalse(patch.contains("FAKE"), patch);
    }

    @Test
    void aDiffWithoutSecretIsTheOneOfJGit() throws Exception {
        write("crlf.txt", "un\r\ndeux\r\ntrois\r\n");
        write("A.java", "class A {\n    int x = 1;\n}");
        commit();
        write("crlf.txt", "un\r\nDEUX\r\ntrois\r\n");
        write("A.java", "class A {\n    int x = 2;\n}");
        ByteArrayOutputStream reference = new ByteArrayOutputStream();
        git.diff().setOutputStream(reference).call();

        String patch = text(discover("A.java", "crlf.txt"));

        assertTrue(patch.contains(reference.toString(StandardCharsets.UTF_8).stripTrailing()), patch);
    }

    @Test
    void aVersionAboveTheMaximumFileSizeRemovesOnlyItsPatch() throws Exception {
        ProjectFileLimits.configure(64);
        write("atbound.txt", "a\n");
        write("above.txt", "a\n");
        commit();
        write("atbound.txt", "b".repeat(63) + "\n");
        write("above.txt", "b".repeat(64) + "\n");

        GitContextResult result = discover("above.txt", "atbound.txt");

        assertTrue(text(result).contains("+" + "b".repeat(63)), text(result));
        assertFalse(text(result).contains("+++ b/above.txt"), text(result));
        assertEquals(List.of("diff Git omis pour above.txt : version non redigeable"), result.diagnostics());
    }

    @Test
    void aValueTooLongOutsideTheHunkRemovesThePatchWithoutQuotingIt() throws Exception {
        String content = "password=" + "F".repeat(4_097) + "\na\nb\nc\nd\ne\n";
        write("long.properties", content);
        write("ok.txt", "1\n");
        commit();
        write("long.properties", content.replace("e\n", "z\n"));
        write("ok.txt", "2\n");

        GitContextResult result = discover("long.properties", "ok.txt");

        assertFalse(text(result).contains("FFFF"), text(result));
        assertFalse(text(result).contains("+++ b/long.properties"), text(result));
        assertTrue(text(result).contains("+++ b/ok.txt"), text(result));
        assertEquals(List.of("diff Git omis pour long.properties : version non redigeable"), result.diagnostics());
    }

    @Test
    void aMissingObjectRemovesOnlyThatPatch() throws Exception {
        write("lost.txt", "contenu perdu\n");
        write("ok.txt", "1\n");
        commit();
        ObjectId blob = git.getRepository().resolve("HEAD:lost.txt");
        write("lost.txt", "nouveau\n");
        git.add().addFilepattern("lost.txt").call();
        write("ok.txt", "2\n");
        Path object = root.resolve(".git/objects").resolve(blob.name().substring(0, 2)).resolve(blob.name().substring(2));
        assertTrue(object.toFile().setWritable(true));
        Files.delete(object);

        GitContextResult result = discover("lost.txt", "ok.txt");

        assertTrue(text(result).contains("+++ b/ok.txt"), text(result));
        assertFalse(text(result).contains("+++ b/lost.txt"), text(result));
        assertEquals(List.of("diff Git omis pour lost.txt : version non redigeable"), result.diagnostics());
    }

    @Test
    void aVersionBeyondTheRemainingBudgetIsNotRead() throws Exception {
        write("big.txt", "a\n");
        commit();
        write("big.txt", "b".repeat(200) + "\n");
        var budget = new ContextDiscoveryLimits(1_000, 100, 100, 60_000).newBudget();
        List<String> omitted = new ArrayList<>();

        String patch = GitWorkingTreeContext.formatTargetDiff(git, Set.of("big.txt"), "", false,
                new GitContextQuery(project(), "q", List.of(), false, budget), omitted::add);

        assertEquals("", patch);
        assertEquals(List.of("big.txt"), omitted);
        assertEquals(2, budget.snapshot().cumulativeBytes());
    }

    private GitContextResult discover(String... targets) throws IOException {
        return new LocalGitContextSourceProvider(PROJECT_RULES).discover(new GitContextQuery(
                project(), "q", Stream.of(targets).map(Path::of).toList(), true));
    }

    private static String text(GitContextResult result) {
        return result.fragments().stream()
                .map(ContextFragment::content)
                .filter(content -> content.startsWith("# Diff local"))
                .findFirst()
                .orElse("");
    }

    private void write(String name, String content) throws IOException {
        Files.writeString(root.resolve(name), content);
    }

    private void commit() throws Exception {
        git.add().addFilepattern(".").call();
        git.commit().setMessage("initial")
                .setAuthor("NEXUS Test", "nexus@example.test")
                .setCommitter("NEXUS Test", "nexus@example.test")
                .call();
    }

    private ProjectDescriptor project() {
        return new ProjectDescriptor(UUID.randomUUID(), "diff", root, ProjectSourceType.LOCAL,
                Set.of(), Set.of(), null, IndexStatus.READY);
    }
}
