package com.nexus.index.scan;

import com.nexus.index.FileCategory;
import com.nexus.index.IndexingDiagnostic;
import com.nexus.index.ScannedFile;
import com.nexus.testsupport.SymbolicLinks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProjectScannerTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void respectsGitignoreNexusignoreAndBuiltInExclusions() throws Exception {
        write("src/main/java/demo/App.java", "package demo; class App {}\n");
        write("target/generated/Generated.java", "class Generated {}\n");
        write("ignored/Ignored.java", "class Ignored {}\n");
        write("module/private/Private.java", "class Private {}\n");
        write("module/src/main/java/demo/Module.java", "package demo; class Module {}\n");
        write(".gitignore", "ignored/\n");
        write("module/.nexusignore", "private/\n");

        List<String> paths = scanPaths();

        assertEquals(List.of(
                ".gitignore",
                "module/.nexusignore",
                "module/src/main/java/demo/Module.java",
                "src/main/java/demo/App.java"), paths);
    }

    @Test
    void respectsGitignoreNegationRules() throws Exception {
        write("Drop.java", "class Drop {}\n");
        write("Keep.java", "class Keep {}\n");
        write(".gitignore", "*.java\n!Keep.java\n");

        assertEquals(List.of(".gitignore", "Keep.java"), scanPaths());
    }

    @Test
    void excludesClaudeWorktreesWithoutAnyIgnoreRule() throws Exception {
        write("AGENTS.md", "instructions");
        write(".claude/worktrees/demo/AGENTS.md", "worktree instructions");
        write(".claude/worktrees/demo/README.md", "worktree documentation");
        write("module/.claude/worktrees/demo/src/App.java", "class App {}\n");
        write("module/src/main/java/demo/Module.java", "package demo; class Module {}\n");

        List<String> paths = scanPaths();

        assertEquals(List.of("AGENTS.md", "module/src/main/java/demo/Module.java"), paths);
    }

    @Test
    void claudeWorktreesExclusionKeepsTheRestOfClaudeAndNearbyNames() throws Exception {
        write(".claude/skills/exemple/SKILL.md", "skill");
        write(".claude/worktrees/demo/README.md", "worktree documentation");
        write(".claude/worktrees-notes.md", "notes");
        write("docs/worktrees/guide.md", "guide");

        List<String> paths = scanPaths();

        assertEquals(List.of(
                ".claude/skills/exemple/SKILL.md",
                ".claude/worktrees-notes.md",
                "docs/worktrees/guide.md"), paths);
    }

    @Test
    void ignoreNegationCannotReincludeClaudeWorktrees() throws Exception {
        write("AGENTS.md", "instructions");
        write(".claude/worktrees/demo/AGENTS.md", "worktree instructions");
        write(".nexusignore", "!.claude/worktrees/\n");
        write(".gitignore", "!.claude/worktrees/\n");

        assertEquals(List.of(".gitignore", ".nexusignore", "AGENTS.md"), scanPaths());
    }

    @Test
    void classifiesDocumentationInstructionsAgentProfilesAndSkills() throws Exception {
        write("README.md", "documentation");
        write("AGENTS.md", "instructions");
        write(".github/instructions/java.instructions.md", "---\napplyTo: \"**/*.java\"\n---\nrule");
        write(".github/agents/reviewer.agent.md", "agent");
        write(".github/skills/testing/SKILL.md", "skill");
        write(".github/skills/testing/references/testing-guide.md", "skill reference");

        Map<String, FileCategory> categories = ProjectScanners.withDefaults().scan(temporaryDirectory).stream()
                .collect(Collectors.toMap(ScannedFile::relativePath, ScannedFile::category));

        assertEquals(FileCategory.DOCUMENTATION, categories.get("README.md"));
        assertEquals(FileCategory.INSTRUCTION, categories.get("AGENTS.md"));
        assertEquals(FileCategory.INSTRUCTION, categories.get(".github/instructions/java.instructions.md"));
        assertEquals(FileCategory.AGENT_PROFILE, categories.get(".github/agents/reviewer.agent.md"));
        assertEquals(FileCategory.SKILL, categories.get(".github/skills/testing/SKILL.md"));
        assertEquals(FileCategory.SKILL, categories.get(".github/skills/testing/references/testing-guide.md"));
    }

    @Test
    void detectsAdditionalLanguagesAndTheirCommonTestConventions() throws Exception {
        write("src/main/kotlin/demo/App.kt", "class App");
        write("src/test/kotlin/demo/AppTest.kt", "class AppTest");
        write("src/frontend/app.tsx", "export const App = () => null;");
        write("src/frontend/app.test.ts", "test('app', () => {});");
        write("python/service.py", "def run(): pass");
        write("tests/test_service.py", "def test_run(): pass");
        write("db/schema.sql", "create table demo(id integer);");
        write("scripts/tool.js", "export function tool() {}");
        write("legacy.rb", "puts 'legacy'");

        Map<String, ScannedFile> files = ProjectScanners.withDefaults().scan(temporaryDirectory).stream()
                .collect(Collectors.toMap(ScannedFile::relativePath, file -> file));

        assertEquals("kotlin", files.get("src/main/kotlin/demo/App.kt").language());
        assertEquals(FileCategory.SOURCE, files.get("src/main/kotlin/demo/App.kt").category());
        assertEquals(FileCategory.TEST, files.get("src/test/kotlin/demo/AppTest.kt").category());
        assertEquals("typescript", files.get("src/frontend/app.tsx").language());
        assertEquals(FileCategory.TEST, files.get("src/frontend/app.test.ts").category());
        assertEquals("python", files.get("python/service.py").language());
        assertEquals(FileCategory.TEST, files.get("tests/test_service.py").category());
        assertEquals("sql", files.get("db/schema.sql").language());
        assertEquals("javascript", files.get("scripts/tool.js").language());
        assertEquals("ruby", files.get("legacy.rb").language());
        assertEquals(9, files.size());
    }

    /** Noms hors des répertoires de test : seule la règle du langage décide (BE-0096). */
    @Test
    void recognizesTestFilesByTheNamingRuleOfTheirLanguage() throws Exception {
        List<String> tests = List.of(
                "src/main/java/demo/OrderTest.java", "src/main/java/demo/OrderTests.java",
                "src/main/java/demo/OrderIT.java",
                "src/main/kotlin/demo/OrderTest.kt", "src/main/kotlin/demo/OrderTests.kt",
                "src/main/kotlin/demo/OrderIT.kt", "src/main/kotlin/demo/OrderTest.kts",
                "py/test_order.py", "py/order_test.py", "py/Test_Upper.py", "py/UPPER_TEST.py",
                "web/a.test.js", "web/a.spec.js", "web/a.test.jsx", "web/a.spec.jsx",
                "web/c.test.mjs", "web/c.spec.mjs", "web/d.test.cjs", "web/d.spec.cjs",
                "web/a.test.ts", "web/a.spec.ts", "web/a.test.tsx", "web/a.spec.tsx",
                "web/a.test.mts", "web/a.spec.mts", "web/b.test.cts", "web/b.spec.cts",
                "web/Upper.TEST.TS");
        List<String> sources = List.of(
                "src/main/java/demo/Audit.java", "src/main/java/demo/Latest.java", "src/main/java/demo/TestOrder.java",
                "src/main/kotlin/demo/Credit.kt", "src/main/kotlin/demo/Contest.kt",
                "py/contest.py", "py/testing.py", "py/order_test.pyi", "py/test_order.pyw",
                "web/latest.mts", "web/test.ts", "web/a.tests.js", "web/spec.cjs", "web/a-test.mjs",
                "pkg/order_test.go", "pkg/OrderTest.cs", "pkg/order.test.vue");
        for (String path : tests) {
            write(path, "contenu\n");
        }
        for (String path : sources) {
            write(path, "contenu\n");
        }

        Map<FileCategory, List<String>> byCategory = ProjectScanners.withDefaults().scan(temporaryDirectory).stream()
                .collect(Collectors.groupingBy(ScannedFile::category,
                        Collectors.mapping(ScannedFile::relativePath, Collectors.toList())));

        assertEquals(tests.stream().sorted().toList(), byCategory.get(FileCategory.TEST).stream().sorted().toList());
        assertEquals(sources.stream().sorted().toList(), byCategory.get(FileCategory.SOURCE).stream().sorted().toList());
        assertEquals(Set.of(FileCategory.TEST, FileCategory.SOURCE), byCategory.keySet());
    }

    @Test
    void rejectsSymbolicLinksInsteadOfReadingTargetsOutsideTheRepository() throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("symlink-project"));
        Path outside = temporaryDirectory.resolve("outside-secret.java");
        Files.writeString(outside, "class OutsideSecret {}\n");
        Path link = projectRoot.resolve("LinkedSecret.java");

        SymbolicLinks.createOrSkip(link, outside.toAbsolutePath());

        ProjectScanResult result = ProjectScanners.withDefaults().scanWithDiagnostics(projectRoot);

        assertTrue(result.files().isEmpty());
        assertEquals(1, result.skippedFiles());
        assertEquals(List.of(new IndexingDiagnostic("INDEX_ENTRY_SYMLINK",
                "entrée ignorée, lien symbolique interdit", "LinkedSecret.java", null)), result.diagnostics());
    }

    @Test
    void boundsDirectoryOnlyTraversalWithTheGlobalEntryBudget() throws Exception {
        Path projectRoot = Files.createDirectory(temporaryDirectory.resolve("directory-explosion"));
        Files.createDirectory(projectRoot.resolve("dir-1"));
        Files.createDirectory(projectRoot.resolve("dir-2"));
        Files.createDirectory(projectRoot.resolve("dir-3"));
        Files.createDirectory(projectRoot.resolve("dir-4"));

        IOException failure = assertThrows(
                IOException.class,
                () -> ProjectScanners.withLimits(1024L, 3, 1024L).scan(projectRoot));

        assertTrue(failure.getMessage().contains("4 entrées visitées > limite 3"));
    }

    @Test
    void indexesEveryTextFileAndNamesItsLanguageAndCategory() throws Exception {
        write(".github/workflows/ci.yml", "name: ci\n");
        write("Dockerfile", "FROM scratch\n");
        write("notes.xyz", "texte libre\n");
        write("bin/release", "#!/usr/bin/env python3\nprint('ok')\n");
        write("scripts/build", "#!/bin/sh\nexit 0\n");
        write("vide.conf", "");
        write("guide.rst", "Titre\n=====\n");
        write("guide.adoc", "= Titre\n");
        write("LISEZMOI.txt", "texte\n");
        write("CMakeLists.txt", "project(demo)\n");
        write("cmd/server/main.go", "package main\n");
        write("tests/server_check.go", "package tests\n");

        Map<String, ScannedFile> files = ProjectScanners.withDefaults().scan(temporaryDirectory).stream()
                .collect(Collectors.toMap(ScannedFile::relativePath, file -> file));

        assertEquals(Map.ofEntries(
                Map.entry(".github/workflows/ci.yml", "yaml RESOURCE"),
                Map.entry("Dockerfile", "dockerfile SOURCE"),
                Map.entry("notes.xyz", "text OTHER"),
                Map.entry("bin/release", "python SOURCE"),
                Map.entry("scripts/build", "shell SOURCE"),
                Map.entry("vide.conf", "text OTHER"),
                Map.entry("guide.rst", "restructuredtext DOCUMENTATION"),
                Map.entry("guide.adoc", "asciidoc DOCUMENTATION"),
                Map.entry("LISEZMOI.txt", "text DOCUMENTATION"),
                Map.entry("CMakeLists.txt", "cmake SOURCE"),
                Map.entry("cmd/server/main.go", "go SOURCE"),
                Map.entry("tests/server_check.go", "go TEST")),
                files.values().stream().collect(Collectors.toMap(
                        ScannedFile::relativePath, file -> file.language() + " " + file.category())));
    }

    @Test
    void countsBinaryFilesInOneDiagnosticWithoutNamingThem() throws Exception {
        write("App.java", "class App {}\n");
        writeBytes("logo.png", new byte[]{(byte) 0x89, 'P', 'N', 'G', 0, 1});
        writeBytes("lib/tool", new byte[]{'t', 'e', 'x', 't', 0});
        writeBytes("data.csv", new byte[]{0, 'a'});

        ProjectScanResult result = ProjectScanners.withDefaults().scanWithDiagnostics(temporaryDirectory);

        assertEquals(List.of("App.java"), result.files().stream().map(ScannedFile::relativePath).toList());
        assertEquals(3, result.skippedFiles());
        assertEquals(List.of(new IndexingDiagnostic("INDEX_FILES_BINARY", "fichiers binaires non indexés : 3")), result.diagnostics());
    }

    @Test
    void aBinaryFileOnlyConsumesTheBytesReadBeforeItsFirstNullByte() throws Exception {
        writeBytes("a.bin", new byte[300_000]);
        writeBytes("b.bin", new byte[300_000]);
        write("z.txt", "x".repeat(1_000));

        ProjectScanResult result = ProjectScanners.withLimits(1_000_000L, 10, 400_000L)
                .scanWithDiagnostics(temporaryDirectory);

        assertEquals(1, result.files().size());
        assertEquals(2, result.skippedFiles());
    }

    @Test
    void indexesUtf16WithItsMarkAndReportsFilesDecodedAsLatin1() throws Exception {
        writeBytes("utf16.txt", "\uFEFFélan".getBytes(StandardCharsets.UTF_16LE));
        writeBytes("latin1.properties", "clé=été\n".getBytes(StandardCharsets.ISO_8859_1));
        writeBytes("latin2.properties", "où=là\n".getBytes(StandardCharsets.ISO_8859_1));

        ProjectScanResult result = ProjectScanners.withDefaults().scanWithDiagnostics(temporaryDirectory);

        assertEquals(List.of("latin1.properties", "latin2.properties", "utf16.txt"),
                result.files().stream().map(ScannedFile::relativePath).toList());
        assertEquals(List.of(new IndexingDiagnostic("INDEX_FILES_LATIN1",
                "fichiers hors UTF-8 décodés en ISO-8859-1 : 2")), result.diagnostics());
        assertEquals(0, result.skippedFiles());
    }

    @Test
    void neverOpensAnExcludedFile() throws Exception {
        write(".nexusignore", "vendor/\n");
        write("vendor/lib.txt", "exclu par le projet");
        write(".env.production", "PASSWORD=secret");
        write("deploy.pem", "cle");
        write("infra/prod.tfvars", "password = \"secret\"");
        write("package-lock.json", "{}");
        write("limite.txt", "x".repeat(20));
        write("depasse.txt", "x".repeat(21));
        write("voisin.txt", "voisin");
        List<String> opened = new ArrayList<>();
        ProjectScanner scanner = new ProjectScanner(20L, ProjectScanLimits.defaults(), (file, maxBytes, debit) -> {
            opened.add(file.getFileName().toString());
            return ProjectScanner.readContent(file, maxBytes, debit);
        });

        ProjectScanResult result = scanner.scanWithDiagnostics(temporaryDirectory);

        assertEquals(List.of(".nexusignore", "limite.txt", "voisin.txt"),
                result.files().stream().map(ScannedFile::relativePath).toList());
        assertEquals(List.of(".nexusignore", "limite.txt", "voisin.txt"), opened.stream().sorted().toList());
        assertEquals(
                List.of(new IndexingDiagnostic("INDEX_FILE_TOO_LARGE", "fichier ignoré", "depasse.txt",
                                "21 octets > limite 20 octets"),
                        new IndexingDiagnostic("INDEX_FILES_GENERATED", "fichiers générés non indexés : 1"),
                        new IndexingDiagnostic("INDEX_FILES_SENSITIVE", "fichiers sensibles non indexés : 3")),
                result.diagnostics());
    }

    @Test
    void countsGeneratedFilesInOneDiagnosticWithoutNamingThem() throws Exception {
        write("web/package-lock.json", "{}");
        write("web/app.min.js", "a");
        write("ignored/yarn.lock", "# verrou");
        write(".gitignore", "ignored/yarn.lock\n");
        write("voisin.txt", "voisin");

        ProjectScanResult result = ProjectScanners.withDefaults().scanWithDiagnostics(temporaryDirectory);

        assertEquals(List.of(new IndexingDiagnostic("INDEX_FILES_GENERATED", "fichiers générés non indexés : 2")),
                result.diagnostics());
        assertEquals(2, result.skippedFiles());
    }

    @Test
    void countsSensitiveFilesInOneDiagnosticWithoutNamingThem() throws Exception {
        write("deploy/.pgpass", "hote:5432:base:compte:valeur");
        write("deploy/credentials (1).json", "{}");
        write("node_modules/.npmrc", "jamais visité");
        write("voisin.txt", "voisin");

        ProjectScanResult result = ProjectScanners.withDefaults().scanWithDiagnostics(temporaryDirectory);

        assertEquals(List.of(new IndexingDiagnostic("INDEX_FILES_SENSITIVE", "fichiers sensibles non indexés : 2")),
                result.diagnostics());
        assertEquals(2, result.skippedFiles());
    }

    @Test
    void aBinaryFileIsDebitedBlockByBlock() throws Exception {
        writeBytes("logo.png", new byte[300_000]);
        int block = 16 * 1024;

        assertEquals(1,
                ProjectScanners.withLimits(1_000_000L, 10, block).scanWithDiagnostics(temporaryDirectory).skippedFiles());
        ProjectScanner tooSmall = ProjectScanners.withLimits(1_000_000L, 10, block - 1L);
        IOException failure = assertThrows(IOException.class, () -> tooSmall.scan(temporaryDirectory));
        assertTrue(failure.getMessage().contains(block + " octets indexables > limite " + (block - 1)),
                failure.getMessage());
    }

    @Test
    void aProjectReincludesAGeneratedFileWithANegation() throws Exception {
        write("package-lock.json", "{}");
        write("yarn.lock", "# verrou");
        assertEquals(List.of(), scanPaths());

        write(".nexusignore", "!package-lock.json\n");

        assertEquals(List.of(".nexusignore", "package-lock.json"), scanPaths());
    }

    @Test
    void aReadErrorStopsTheScanAndNamesOnlyTheRelativePath() throws Exception {
        write("docs/A.txt", "a");
        ProjectScanner scanner = failingOn("A.txt", file -> new IOException("Input/output error"));

        IOException failure = assertThrows(IOException.class, () -> scanner.scan(temporaryDirectory));

        assertEquals("Lecture impossible dans le projet : docs/A.txt (Input/output error)", failure.getMessage());
    }

    @Test
    void anAbsolutePathInTheCauseIsLeftOutOfTheMessage() throws Exception {
        write("A.txt", "a");
        ProjectScanner scanner = failingOn("A.txt", file -> new IOException("Fichier trop volumineux : " + file));

        IOException failure = assertThrows(IOException.class, () -> scanner.scan(temporaryDirectory));

        assertEquals("Lecture impossible dans le projet : A.txt", failure.getMessage());
        assertTrue(failure.getCause().getMessage().contains("trop volumineux"));
    }

    @Test
    void aDeniedAncestorOfTheProjectStopsTheScanInsteadOfEmptyingIt() throws Exception {
        write("A.txt", "a");
        ProjectScanner scanner = failingOn("A.txt", file -> new AccessDeniedException("home"));

        IOException failure = assertThrows(IOException.class, () -> scanner.scan(temporaryDirectory));

        assertEquals("Lecture impossible dans le projet : A.txt (accès refusé)", failure.getMessage());
    }

    @Test
    void aDeniedFileIsSkippedAloneAndDiagnosticsAreSortedByPath() throws Exception {
        write("b/denied.txt", "x");
        write("a.txt", "x".repeat(21));
        write("z.txt", "x");
        ProjectScanner scanner = failingOn("denied.txt", file -> new AccessDeniedException(file.toString()));

        ProjectScanResult result = scanner.scanWithDiagnostics(temporaryDirectory);

        assertEquals(List.of("z.txt"), result.files().stream().map(ScannedFile::relativePath).toList());
        assertEquals(2, result.skippedFiles());
        assertEquals(List.of("INDEX_FILE_TOO_LARGE a.txt", "INDEX_ENTRY_UNREADABLE b/denied.txt"),
                result.diagnostics().stream().map(found -> found.code() + " " + found.repositoryPath()).toList());
        assertEquals(List.of("b/denied.txt"), result.unreadablePaths());
    }

    /** Scanner borné à 20 octets par fichier, dont la lecture du fichier {@code name} échoue. */
    private static ProjectScanner failingOn(String name, Function<Path, IOException> failure) {
        return ProjectScanners.failingOn(name, 20L, failure);
    }

    private List<String> scanPaths() throws Exception {
        return ProjectScanners.withDefaults().scan(temporaryDirectory).stream()
                .map(ScannedFile::relativePath)
                .toList();
    }

    private void writeBytes(String relativePath, byte[] content) throws Exception {
        Path file = temporaryDirectory.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.write(file, content);
    }

    private void write(String relativePath, String content) throws Exception {
        Path file = temporaryDirectory.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
