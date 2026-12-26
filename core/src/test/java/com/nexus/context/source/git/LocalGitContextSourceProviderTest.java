package com.nexus.context.source.git;

import com.nexus.context.model.ContextFragment;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import com.nexus.search.candidate.CandidateType;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.PersonIdent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.nexus.testsupport.GitExclusions.PROJECT_RULES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalGitContextSourceProviderTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void historyNeverNamesAFileExcludedFromTheScan() throws Exception {
        write(".gitignore", "generated/\n");
        try (Git git = Git.init().setDirectory(temporaryDirectory.toFile()).call()) {
            commitAll(git, "initial");
            write("src/OrderService.java", "class OrderService {}\n");
            write("src/OrderRepository.java", "class OrderRepository {}\n");
            write("infra/client-acme-prod.tfvars", "region = \"a\"\n");
            Path removed = write("deploy/.pgpass", "db:5432:*:app:motdepasse\n");
            commitAll(git, "change order workflow");
            Files.delete(removed);
            write("infra/client-acme-prod.tfvars", "region = \"b\"\n");
        }

        GitContextResult result = new LocalGitContextSourceProvider(PROJECT_RULES).discover(new GitContextQuery(
                project(), "order workflow",
                List.of(Path.of("src/OrderService.java"), Path.of("infra/client-acme-prod.tfvars")), true));

        String combined = result.fragments().stream()
                .map(ContextFragment::content)
                .reduce("", (left, right) -> left + "\n" + right);
        assertTrue(combined.contains("change order workflow"), combined);
        assertTrue(combined.contains("src/OrderRepository.java : 1 commit(s) commun(s)"), combined);
        assertFalse(combined.contains("client-acme-prod"), combined);
        assertFalse(combined.contains(".pgpass"), combined);
        assertEquals(1, result.coChangeLinks());
    }

    @Test
    void unreadableExclusionsMakeTheGitContextUnavailableWithoutFailing() throws Exception {
        write("src/OrderService.java", "class OrderService {}\n");
        try (Git git = Git.init().setDirectory(temporaryDirectory.toFile()).call()) {
            commitAll(git, "change order workflow");
        }

        GitContextResult result = new LocalGitContextSourceProvider((root, budget) -> {
            throw new java.io.IOException("illisible");
        }).discover(new GitContextQuery(
                project(), "order", List.of(Path.of("src/OrderService.java")), true));

        assertTrue(result.fragments().isEmpty());
        assertTrue(result.diagnostics().getFirst().contains("contexte Git indisponible"), result.diagnostics().toString());
    }

    @Test
    void buildsOnlyGitContextRelatedToTargetPaths() throws Exception {
        Path target = write("src/OrderService.java", "class OrderService {}\n");
        Path coupled = write("src/OrderRepository.java", "class OrderRepository {}\n");
        Path unrelated = write("src/HealthController.java", "class HealthController {}\n");

        try (Git git = Git.init().setDirectory(temporaryDirectory.toFile()).call()) {
            commitAll(git, "initial");

            Files.writeString(target, "class OrderService { void process() {} }\n");
            Files.writeString(coupled, "class OrderRepository { void save() {} }\n");
            commitAll(git, "change order workflow");

            Files.writeString(unrelated, "class HealthController { void health() {} }\n");
            commitAll(git, "change health endpoint");

            Files.writeString(target, "class OrderService { void process() {} void localChange() {} }\n");
        }

        GitContextResult result = new LocalGitContextSourceProvider(PROJECT_RULES).discover(new GitContextQuery(
                project(),
                "change order workflow",
                List.of(Path.of("src/OrderService.java")),
                true));

        assertTrue(result.enabled());
        assertTrue(result.repositoryAvailable());
        assertTrue(result.commitsInspected() >= 2);
        assertTrue(result.relatedCommits() >= 1);
        assertTrue(result.coChangeLinks() >= 1);
        assertTrue(result.fragments().stream().allMatch(fragment -> fragment.type() == CandidateType.GIT));

        String combined = result.fragments().stream()
                .map(ContextFragment::content)
                .reduce("", (left, right) -> left + "\n" + right);
        assertTrue(combined.contains("change order workflow"));
        assertTrue(combined.contains("src/OrderRepository.java"));
        assertTrue(combined.contains("modifié : src/OrderService.java"));
        assertTrue(combined.contains("Patch non indexé"));
        assertTrue(combined.contains("localChange"));
        assertFalse(combined.contains("change health endpoint"));
        assertFalse(combined.contains("HealthController { void health"));
    }

    @Test
    void keepsGitContextInsideANestedProjectInAMonorepo() throws Exception {
        Path projectRoot = temporaryDirectory.resolve("backend/order-app");
        Path target = write(projectRoot, "src/OrderService.java", "class OrderService {}\n");
        Path coupled = write(projectRoot, "src/OrderRepository.java", "class OrderRepository {}\n");
        Path outsideProject = write(temporaryDirectory, "frontend/App.ts", "export const app = true;\n");

        try (Git git = Git.init().setDirectory(temporaryDirectory.toFile()).call()) {
            commitAll(git, "initial monorepo");

            Files.writeString(target, "class OrderService { void process() {} }\n");
            Files.writeString(coupled, "class OrderRepository { void save() {} }\n");
            Files.writeString(outsideProject, "export const app = false;\n");
            commitAll(git, "change backend and frontend together");

            Files.writeString(target, "class OrderService { void process() {} void localChange() {} }\n");
        }

        GitContextResult result = new LocalGitContextSourceProvider(PROJECT_RULES).discover(new GitContextQuery(
                project(projectRoot),
                "order service",
                List.of(Path.of("src/OrderService.java")),
                true));

        assertTrue(result.repositoryAvailable());
        assertTrue(result.relatedCommits() >= 1);
        String combined = result.fragments().stream()
                .map(ContextFragment::content)
                .reduce("", (left, right) -> left + "\n" + right);
        assertTrue(combined.contains("src/OrderService.java"));
        assertTrue(combined.contains("src/OrderRepository.java"));
        assertTrue(combined.contains("modifié : src/OrderService.java"));
        assertTrue(combined.contains("localChange"));
        assertFalse(combined.contains("frontend/App.ts"));
        assertFalse(combined.contains("backend/order-app/src/OrderService.java"));
    }

    @Test
    void rejectsGitDirIndirectionToRepositoryOutsideProjectScope() throws Exception {
        Path victimRoot = temporaryDirectory.resolve("victim");
        Path attackerRoot = temporaryDirectory.resolve("attacker");
        Path victimTarget = write(victimRoot, "src/SharedService.java", "class SharedService {}\n");
        write(attackerRoot, "src/SharedService.java", "class SharedService { void safe() {} }\n");

        try (Git git = Git.init().setDirectory(victimRoot.toFile()).call()) {
            commitAll(git, "initial victim");
            Files.writeString(
                    victimTarget,
                    "class SharedService { String secret = \"TOP_SECRET_UNCOMMITTED\"; }\n");
        }

        String externalGitDir = victimRoot.resolve(".git").toAbsolutePath().normalize().toString().replace('\\', '/');
        Files.writeString(
                attackerRoot.resolve(".git"),
                "gitdir: " + externalGitDir + System.lineSeparator());

        GitContextResult result = new LocalGitContextSourceProvider(PROJECT_RULES).discover(new GitContextQuery(
                project(attackerRoot),
                "shared service",
                List.of(Path.of("src/SharedService.java")),
                true));

        assertFalse(result.repositoryAvailable());
        assertTrue(result.fragments().isEmpty());
        String diagnostics = String.join("\n", result.diagnostics());
        assertTrue(diagnostics.contains("hors du worktree Git détecté"));
        assertFalse(diagnostics.contains("TOP_SECRET_UNCOMMITTED"));
    }

    @Test
    void preservesCommitTimestampBeyond2038() throws Exception {
        Path target = write("src/FutureService.java", "class FutureService {}\n");
        Instant future = Instant.parse("2040-01-02T03:04:05Z");

        try (Git git = Git.init().setDirectory(temporaryDirectory.toFile()).call()) {
            commitAll(git, "initial future timestamp fixture");
            Files.writeString(target, "class FutureService { void changed() {} }\n");
            PersonIdent identity = new PersonIdent(
                    "NEXUS Test",
                    "nexus@example.test",
                    future,
                    ZoneId.of("UTC"));
            git.add().addFilepattern(".").call();
            git.commit()
                    .setMessage("future timestamp commit")
                    .setAuthor(identity)
                    .setCommitter(identity)
                    .call();
        }

        GitContextResult result = new LocalGitContextSourceProvider(PROJECT_RULES).discover(new GitContextQuery(
                project(),
                "future service",
                List.of(Path.of("src/FutureService.java")),
                true));

        String combined = result.fragments().stream()
                .map(ContextFragment::content)
                .reduce("", (left, right) -> left + "\n" + right);
        assertTrue(combined.contains(future.toString()));
    }

    @Test
    void truncatesLargeTargetDiffDeterministically() throws Exception {
        Path target = write("src/LargeService.java", "class LargeService {}\n");

        try (Git git = Git.init().setDirectory(temporaryDirectory.toFile()).call()) {
            commitAll(git, "initial large diff fixture");
            StringBuilder changed = new StringBuilder("class LargeService {\n");
            for (int index = 0; index < 8_000; index++) {
                changed.append("  String value").append(index).append(" = \"")
                        .append("x".repeat(32)).append("\";\n");
            }
            changed.append("}\n");
            Files.writeString(target, changed);
        }

        GitContextResult result = new LocalGitContextSourceProvider(PROJECT_RULES).discover(new GitContextQuery(
                project(),
                "large service",
                List.of(Path.of("src/LargeService.java")),
                true));

        ContextFragment diff = result.fragments().stream()
                .filter(fragment -> fragment.path().toString().replace('\\', '/')
                        .equals(".nexus/git/working-tree-diff.md"))
                .findFirst()
                .orElseThrow();
        String content = diff.content();
        String marker = "... [diff Git tronqué par NEXUS]";
        assertTrue(content.contains(marker));

        int fenceStart = content.indexOf("```diff\n") + "```diff\n".length();
        int fenceEnd = content.indexOf("\n```", fenceStart);
        String renderedPatch = content.substring(fenceStart, fenceEnd);
        assertTrue(renderedPatch.length() <= LocalGitContextSourceProvider.MAX_LOCAL_DIFF_CHARS
                        + 1 + marker.length(),
                "le patch rendu doit rester borné même pour une modification massive");
    }

    @Test
    void fixedCapacityDiffSinkNeverRetainsBytesPastItsCapacity() throws Exception {
        OutputStream sink = boundedOutput(128);

        sink.write(new byte[4_096]);

        Class<?> sinkClass = sink.getClass();
        Method size = sinkClass.getDeclaredMethod("size");
        Method truncated = sinkClass.getDeclaredMethod("truncated");
        size.setAccessible(true);
        truncated.setAccessible(true);
        assertEquals(128, ((Number) size.invoke(sink)).intValue());
        assertTrue((Boolean) truncated.invoke(sink));
    }

    @Test
    void fixedCapacityDiffSinkRejectsOverflowingSourceRange() throws Exception {
        OutputStream sink = boundedOutput(128);

        assertThrows(
                IndexOutOfBoundsException.class,
                () -> sink.write(new byte[8], Integer.MAX_VALUE, 1));
    }

    @Test
    void degradesGracefullyOutsideAGitRepository() throws Exception {
        write("src/Service.java", "class Service {}\n");

        GitContextResult result = new LocalGitContextSourceProvider(PROJECT_RULES).discover(new GitContextQuery(
                project(),
                "service",
                List.of(Path.of("src/Service.java")),
                true));

        assertTrue(result.enabled());
        assertFalse(result.repositoryAvailable());
        assertTrue(result.fragments().isEmpty());
        assertFalse(result.diagnostics().isEmpty());
    }

    @Test
    void ignoresAParentRepositoryOfAnotherAccountWithAPublicDiagnosticWithoutPath() throws Exception {
        Path projectRoot = temporaryDirectory.resolve("shared/project");
        Path target = write(projectRoot, "src/OrderService.java", "class OrderService {}\n");
        try (Git git = Git.init().setDirectory(temporaryDirectory.toFile()).call()) {
            commitAll(git, "commit d'un autre compte");
            Files.writeString(target, "class OrderService { String uncommitted = \"FOREIGN\"; }\n");
        }
        GitRepositoryLocator foreignParent =
                new GitRepositoryLocator(entry -> GitRepositoryLocator.Ownership.OTHER_ACCOUNT);

        GitContextResult result = new LocalGitContextSourceProvider(PROJECT_RULES, foreignParent).discover(new GitContextQuery(
                project(projectRoot),
                "order service",
                List.of(Path.of("src/OrderService.java")),
                true));

        assertTrue(result.enabled());
        assertFalse(result.repositoryAvailable());
        assertEquals(List.of(), result.fragments());
        assertEquals(0, result.commitsInspected());
        assertEquals(List.of(GitRepositoryLocator.PARENT_REPOSITORY_REJECTED), result.diagnostics());
        for (String forbidden : List.of(
                temporaryDirectory.toString(),
                temporaryDirectory.toRealPath().toString(),
                temporaryDirectory.toAbsolutePath().toString().replace('\\', '/'))) {
            assertFalse(result.diagnostics().getFirst().contains(forbidden));
        }
    }

    @Test
    void keepsTheContextOfAParentRepositoryOwnedByTheCurrentUser() throws Exception {
        Path projectRoot = temporaryDirectory.resolve("backend/order-app");
        Path target = write(projectRoot, "src/OrderService.java", "class OrderService {}\n");
        try (Git git = Git.init().setDirectory(temporaryDirectory.toFile()).call()) {
            commitAll(git, "initial monorepo");
            Files.writeString(target, "class OrderService { void process() {} }\n");
            commitAll(git, "change order service");
        }
        GitRepositoryLocator ownedParent =
                new GitRepositoryLocator(entry -> GitRepositoryLocator.Ownership.CURRENT_USER);

        GitContextResult result = new LocalGitContextSourceProvider(PROJECT_RULES, ownedParent).discover(new GitContextQuery(
                project(projectRoot),
                "order service",
                List.of(Path.of("src/OrderService.java")),
                true));

        assertTrue(result.repositoryAvailable());
        assertTrue(result.relatedCommits() >= 1);
    }

    private static OutputStream boundedOutput(int capacity) throws Exception {
        Class<?> sinkClass = Class.forName(
                "com.nexus.context.source.git.GitWorkingTreeContext$BoundedOutput");
        Constructor<?> constructor = sinkClass.getDeclaredConstructor(int.class);
        constructor.setAccessible(true);
        return (OutputStream) constructor.newInstance(capacity);
    }

    private Path write(String relativePath, String content) throws Exception {
        return write(temporaryDirectory, relativePath, content);
    }

    private static Path write(Path root, String relativePath, String content) throws Exception {
        Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
        return file;
    }

    private static void commitAll(Git git, String message) throws Exception {
        git.add().addFilepattern(".").call();
        git.commit()
                .setMessage(message)
                .setAuthor("NEXUS Test", "nexus@example.test")
                .setCommitter("NEXUS Test", "nexus@example.test")
                .call();
    }

    private ProjectDescriptor project() {
        return project(temporaryDirectory);
    }

    private static ProjectDescriptor project(Path root) {
        return new ProjectDescriptor(
                UUID.randomUUID(),
                "git-context-test",
                root,
                ProjectSourceType.LOCAL,
                Set.of("java"),
                Set.of(),
                null,
                IndexStatus.READY);
    }
}
