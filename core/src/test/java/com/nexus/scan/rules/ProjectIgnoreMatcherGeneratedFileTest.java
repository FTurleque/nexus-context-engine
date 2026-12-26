package com.nexus.scan.rules;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fichiers générés, exclus par défaut et réinclus par une négation de {@code .nexusignore}. */
class ProjectIgnoreMatcherGeneratedFileTest {

    private static final List<String> GENERATED_FILES = List.of(
            "package-lock.json", "npm-shrinkwrap.json", "yarn.lock", "pnpm-lock.yaml", "Cargo.lock", "poetry.lock",
            "Pipfile.lock", "composer.lock", "Gemfile.lock", "go.sum", "app.min.js", "site.min.css", "app.js.map");

    @TempDir
    Path temporaryDirectory;

    private Path root;

    @BeforeEach
    void createProject() throws Exception {
        root = Files.createDirectory(temporaryDirectory.resolve("project")).toRealPath();
    }

    @Test
    void excludesGeneratedFilesAtAnyDepthAndKeepsTheirSources() throws Exception {
        ProjectIgnoreMatcher matcher = new ProjectIgnoreMatcher(root);

        for (String file : GENERATED_FILES) {
            assertTrue(matcher.isIgnored(root.resolve(file), false), file);
            assertTrue(matcher.isIgnored(root.resolve("web/client").resolve(file), false), file);
        }
        for (String file : List.of("package.json", "Cargo.toml", "go.mod", "app.js", "site.css", "min.js", "map")) {
            assertFalse(matcher.isIgnored(root.resolve(file), false), file);
        }
        assertFalse(matcher.isIgnored(root.resolve("yarn.lock"), true));
    }

    @Test
    void aNegationInNexusignoreReincludesOnlyItsTarget() throws Exception {
        Files.writeString(root.resolve(".nexusignore"), "!package-lock.json\n");
        ProjectIgnoreMatcher matcher = new ProjectIgnoreMatcher(root);

        assertFalse(matcher.isIgnored(root.resolve("package-lock.json"), false));
        assertFalse(matcher.isIgnored(root.resolve("web/package-lock.json"), false));
        assertTrue(matcher.isIgnored(root.resolve("yarn.lock"), false));
    }

    @Test
    void aNegationInGitignoreDoesNotReincludeAGeneratedFile() throws Exception {
        Files.writeString(root.resolve(".gitignore"), "!package-lock.json\n");

        assertTrue(new ProjectIgnoreMatcher(root).isIgnored(root.resolve("package-lock.json"), false));
    }

    @Test
    void aNegationInNexusignoreDoesNotCancelGitignore() throws Exception {
        Files.writeString(root.resolve(".gitignore"), "yarn.lock\n");
        Files.writeString(root.resolve(".nexusignore"), "!yarn.lock\n");

        assertTrue(new ProjectIgnoreMatcher(root).isIgnored(root.resolve("yarn.lock"), false));
    }
}
