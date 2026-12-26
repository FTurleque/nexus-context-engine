package com.nexus.index;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceLanguageTest {

    @Test
    void detectsKnownExtensionsCaseInsensitively() {
        Map<String, SourceLanguage> expected = Map.ofEntries(
                Map.entry("App.java", SourceLanguage.JAVA),
                Map.entry("README.MD", SourceLanguage.MARKDOWN),
                Map.entry("build.gradle.kts", SourceLanguage.KOTLIN),
                Map.entry("component.test.tsx", SourceLanguage.TYPESCRIPT),
                Map.entry("vite.config.mjs", SourceLanguage.JAVASCRIPT),
                Map.entry("service.PY", SourceLanguage.PYTHON),
                Map.entry("migration.sql", SourceLanguage.SQL),
                Map.entry("service/handler.go", SourceLanguage.GO),
                Map.entry("legacy.rb", SourceLanguage.RUBY),
                Map.entry("ci.yml", SourceLanguage.YAML),
                Map.entry("deploy.PS1", SourceLanguage.POWERSHELL),
                Map.entry("pom.xml", SourceLanguage.XML));

        expected.forEach((path, language) -> assertEquals(language, SourceLanguage.detect(Path.of(path), ""), path));
        assertEquals("go", SourceLanguage.GO.id());
    }

    @Test
    void exactFileNameWinsOverTheExtension() {
        assertEquals(SourceLanguage.DOCKERFILE, SourceLanguage.detect(Path.of("Dockerfile"), ""));
        assertEquals(SourceLanguage.CMAKE, SourceLanguage.detect(Path.of("lib/CMakeLists.txt"), ""));
        assertEquals(SourceLanguage.MAKEFILE, SourceLanguage.detect(Path.of("Makefile"), "#!/bin/sh"));
    }

    @Test
    void interpreterOfTheFirstLineNamesAFileWithoutKnownExtension() {
        Map<String, SourceLanguage> expected = Map.of(
                "#!/usr/bin/env python3", SourceLanguage.PYTHON,
                "#!/usr/bin/env -S python3.12 -u", SourceLanguage.PYTHON,
                "#!/usr/bin/env LANG=C bash", SourceLanguage.SHELL,
                "#! /bin/sh -e", SourceLanguage.SHELL,
                "#!/usr/bin/pwsh", SourceLanguage.POWERSHELL,
                "#!/usr/bin/env", SourceLanguage.TEXT,
                "#!", SourceLanguage.TEXT,
                "#!/opt/inconnu", SourceLanguage.TEXT,
                " #!/bin/sh", SourceLanguage.TEXT);

        expected.forEach((line, language) ->
                assertEquals(language, SourceLanguage.detect(Path.of("bin/release"), line), line));
    }

    @Test
    void theExtensionWinsOverTheInterpreter() {
        assertEquals(SourceLanguage.PYTHON, SourceLanguage.detect(Path.of("tool.py"), "#!/bin/sh"));
    }

    @Test
    void anUnnamedTextFileIsPlainText() {
        assertEquals(SourceLanguage.TEXT, SourceLanguage.detect(Path.of("notes.xyz"), "python"));
        assertEquals(SourceLanguage.TEXT, SourceLanguage.detect(Path.of("LICENSE"), ""));
        assertEquals(SourceLanguage.TEXT, SourceLanguage.detect(Path.of("fin."), ""));
        assertEquals("text", SourceLanguage.TEXT.id());
    }

    @Test
    void identifiersAreUnique() {
        Set<String> identifiers = new HashSet<>();
        for (SourceLanguage language : SourceLanguage.values()) {
            assertTrue(identifiers.add(language.id()), language.id());
        }
    }
}
