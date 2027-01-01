package com.nexus.context.source.git;

import com.nexus.context.model.ContextFragment;
import com.nexus.project.IndexStatus;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectSourceType;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.nexus.testsupport.GitExclusions.PROJECT_RULES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Aucune commande définie par un dépôt n'est lancée. Le filtre des tests crée un fichier témoin ;
 * chaque cas négatif a son contrôle positif, qui lit le même dépôt avec le {@code FS} de JGit.
 */
class GitExternalCommandTest {

    private static final String BEFORE = "class A { int x = 1; }\n";
    private static final String AFTER = "class A { int x = 2; }\n";

    @TempDir
    Path temporaryDirectory;

    @Test
    void cleanFilterIsNeverRunWithOrWithoutCache() throws Exception {
        Path root = filteredRepository("A.java filter=x\n");
        defineFilter(root);
        Files.writeString(root.resolve("A.java"), AFTER);

        GitContextResult local = new LocalGitContextSourceProvider(PROJECT_RULES).discover(query(root, "A.java"));
        GitContextResult cached = new PersistentGitContextSourceProvider(PROJECT_RULES)
                .discover(query(root, "A.java"));

        assertFalse(Files.exists(witness()), "filtre lancé");
        assertEquals(List.of(omitted(1)), local.diagnostics());
        assertEquals(local.diagnostics(), cached.diagnostics());
        assertFalse(content(local).contains("Diff local"), content(local));
        assertTrue(content(local).contains("initial"), content(local));
        assertStandardFileSystemRunsTheFilter(root);
    }

    @Test
    void filterFromAnIncludedConfigurationIsNotRun() throws Exception {
        Path root = filteredRepository("A.java filter=x\n");
        Path included = temporaryDirectory.resolve("included.config");
        Files.writeString(included, "[filter \"x\"]\n\tclean = " + quoted(command()) + "\n");
        try (Git git = Git.open(root.toFile())) {
            StoredConfig config = git.getRepository().getConfig();
            config.setString("include", null, "path", slashes(included));
            config.save();
        }
        Files.writeString(root.resolve("A.java"), AFTER);

        new LocalGitContextSourceProvider(PROJECT_RULES).discover(query(root, "A.java"));

        assertFalse(Files.exists(witness()), "filtre lancé");
        assertStandardFileSystemRunsTheFilter(root);
    }

    @Test
    void attributePresentOnlyInTheIndexStillOmitsTheFile() throws Exception {
        Path root = filteredRepository("A.java filter=x\n");
        defineFilter(root);
        Files.writeString(root.resolve(".gitattributes"), "# retiré\n");
        Files.writeString(root.resolve("A.java"), AFTER);

        GitContextResult result = new LocalGitContextSourceProvider(PROJECT_RULES)
                .discover(query(root, "A.java"));

        assertFalse(Files.exists(witness()), "filtre lancé");
        assertEquals(List.of(omitted(1)), result.diagnostics());
    }

    @Test
    void submoduleFilterIsNotRun() throws Exception {
        Path origin = temporaryDirectory.resolve("origin");
        Files.createDirectories(origin);
        try (Git git = Git.init().setDirectory(origin.toFile()).call()) {
            Files.writeString(origin.resolve("A.java"), BEFORE);
            Files.writeString(origin.resolve(".gitattributes"), "A.java filter=x\n");
            commitAll(git, "sous-module");
        }
        Path root = temporaryDirectory.resolve("parent");
        Files.createDirectories(root);
        try (Git git = Git.init().setDirectory(root.toFile()).call()) {
            git.submoduleAdd().setURI(origin.toUri().toString()).setPath("sub").call().close();
            commitAll(git, "ajout du sous-module");
        }
        defineFilter(root.resolve("sub"));
        Files.writeString(root.resolve("sub/A.java"), AFTER);

        try (Repository repository = GitRepositoryLocator.system().open(root);
             Git git = new Git(repository)) {
            GitWorkingTreeContext.targetStatus(git, Set.of("sub"));
        } catch (GitAPIException | RuntimeException refused) {
            assertTrue(NonExecutingFileSystem.isRefusal(refused), refused.toString());
        }

        assertFalse(Files.exists(witness()), "filtre lancé");
        try (Git git = Git.open(root.toFile())) {
            git.status().addPath("sub").call();
        }
        assertTrue(Files.exists(witness()), "le contrôle positif n'a rien lancé");
    }

    @Test
    void onlyUnfilteredFilesKeepTheirStatusAndDiff() throws Exception {
        Path root = filteredRepository("modele.json filter=lfs\n");
        Files.writeString(root.resolve("modele.json"), "{\"v\":2}\n");
        Files.writeString(root.resolve("A.java"), AFTER);

        GitContextResult result = new LocalGitContextSourceProvider(PROJECT_RULES)
                .discover(query(root, "A.java", "modele.json"));

        String content = content(result);
        assertTrue(content.contains("modifié : A.java"), content);
        assertFalse(content.contains("modifié : modele.json"), content);
        assertFalse(content.contains("{\"v\":2}"), content);
        assertEquals(List.of(omitted(1)), result.diagnostics());
    }

    @Test
    void noStatusAtAllWhenEveryCandidateIsFiltered() throws Exception {
        Path root = filteredRepository("A.java filter=x\nmodele.json filter=x\n");
        Files.writeString(root.resolve("A.java"), AFTER);
        Files.writeString(root.resolve("modele.json"), "{\"v\":2}\n");
        Files.writeString(root.resolve("autre.txt"), "non candidat\n");

        GitContextResult result = new LocalGitContextSourceProvider(PROJECT_RULES)
                .discover(query(root, "A.java", "modele.json"));

        assertFalse(content(result).contains("Diff local"), content(result));
        assertFalse(content(result).contains("autre.txt"), content(result));
        assertEquals(List.of(omitted(2)), result.diagnostics());
    }

    @Test
    void attributeWithoutValueAndUnsetAttributeAreNotFiltered() throws Exception {
        Path root = filteredRepository("A.java filter\nmodele.json -filter\n");
        Files.writeString(root.resolve("A.java"), AFTER);

        GitContextResult result = new LocalGitContextSourceProvider(PROJECT_RULES)
                .discover(query(root, "A.java", "modele.json"));

        assertTrue(content(result).contains("modifié : A.java"), content(result));
        assertEquals(List.of(), result.diagnostics());
    }

    @Test
    void refusedCommandKeepsHistoryAndNamesNothing() throws Exception {
        Path root = filteredRepository("A.java filter=x\n");
        defineFilter(root);
        Files.writeString(root.resolve("A.java"), AFTER);

        // Séparation neutralisée : seul le verrou sur le système de fichiers reste.
        GitContextResult result = new LocalGitContextSourceProvider(
                PROJECT_RULES,
                GitRepositoryLocator.system(),
                (repository, targets, budget) -> Set.of())
                .discover(query(root, "A.java"));

        assertFalse(Files.exists(witness()), "filtre lancé");
        assertEquals(List.of(LocalGitContextSourceProvider.COMMAND_REFUSED), result.diagnostics());
        assertTrue(result.repositoryAvailable());
        assertTrue(content(result).contains("initial"), content(result));
    }

    @Test
    void addingAFilterAttributeInvalidatesTheCache() throws Exception {
        Path root = filteredRepository("# aucun filtre\n");
        Files.writeString(root.resolve("A.java"), AFTER);
        PersistentGitContextSourceProvider provider = new PersistentGitContextSourceProvider(PROJECT_RULES);
        ProjectDescriptor project = project(root);
        assertTrue(content(provider.discover(query(project, "A.java"))).contains("modifié : A.java"));

        Files.writeString(root.resolve(".gitattributes"), "A.java filter=x\n");
        GitContextResult filtered = provider.discover(query(project, "A.java"));
        GitContextResult again = provider.discover(query(project, "A.java"));

        assertFalse(content(filtered).contains("modifié : A.java"), content(filtered));
        assertEquals(List.of(omitted(1)), again.diagnostics());
        assertEquals(2, provider.cacheStatistics().orElseThrow().misses());
        assertEquals(1, provider.cacheStatistics().orElseThrow().hits());
    }

    private Path filteredRepository(String attributes) throws Exception {
        Path root = temporaryDirectory.resolve("depot");
        Files.createDirectories(root);
        try (Git git = Git.init().setDirectory(root.toFile()).call()) {
            Files.writeString(root.resolve("README.md"), "dépôt\n");
            commitAll(git, "racine");
            Files.writeString(root.resolve(".gitattributes"), attributes);
            Files.writeString(root.resolve("A.java"), BEFORE);
            Files.writeString(root.resolve("modele.json"), "{\"v\":1}\n");
            commitAll(git, "initial");
        }
        return root;
    }

    private void assertStandardFileSystemRunsTheFilter(Path root) throws Exception {
        try (Repository repository = new FileRepositoryBuilder()
                .setGitDir(root.resolve(".git").toFile()).setMustExist(true).build();
             Git git = new Git(repository)) {
            git.status().addPath("A.java").call();
        }
        assertTrue(Files.exists(witness()), "le contrôle positif n'a rien lancé");
    }

    private void defineFilter(Path root) throws IOException {
        try (Git git = Git.open(root.toFile())) {
            StoredConfig config = git.getRepository().getConfig();
            config.setString("filter", "x", "clean", command());
            config.save();
        }
    }

    private Path witness() {
        return temporaryDirectory.resolve("temoin.txt");
    }

    /** Valable sous {@code cmd} comme sous {@code sh}. */
    private String command() {
        return "echo lance> \"" + slashes(witness()) + "\"";
    }

    private static String quoted(String value) {
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    private static String slashes(Path path) {
        return path.toAbsolutePath().toString().replace('\\', '/');
    }

    private static String omitted(int count) {
        return LocalGitContextSourceProvider.FILTERED_OMITTED_PREFIX + count
                + LocalGitContextSourceProvider.FILTERED_OMITTED_SUFFIX;
    }

    private static String content(GitContextResult result) {
        return result.fragments().stream()
                .map(ContextFragment::content)
                .reduce("", (left, right) -> left + "\n" + right);
    }

    private static void commitAll(Git git, String message) throws Exception {
        git.add().addFilepattern(".").call();
        git.commit()
                .setMessage(message)
                .setAuthor("NEXUS", "nexus@example.test")
                .setCommitter("NEXUS", "nexus@example.test")
                .setSign(false)
                .call();
    }

    private static ProjectDescriptor project(Path root) {
        return new ProjectDescriptor(UUID.randomUUID(), "depot", root, ProjectSourceType.LOCAL,
                Set.of("java"), Set.of(), null, IndexStatus.READY);
    }

    private static GitContextQuery query(Path root, String... targets) {
        return query(project(root), targets);
    }

    private static GitContextQuery query(ProjectDescriptor project, String... targets) {
        return new GitContextQuery(project, "initial", List.of(targets).stream().map(Path::of).toList(), true);
    }
}
