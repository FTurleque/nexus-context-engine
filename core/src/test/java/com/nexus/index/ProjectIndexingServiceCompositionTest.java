package com.nexus.index;

import com.nexus.index.lock.ProjectIndexLockManager;
import com.nexus.index.service.ProjectIndexingService;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Composition de {@link ProjectIndexingService} : un constructeur public, un verrou explicite, aucune
 * fabrique de verrou limité au processus dans le code de production.
 */
class ProjectIndexingServiceCompositionTest {

    /** Le répertoire de travail de surefire est la racine du module ou celle du reactor. */
    private static final Path MAIN_SOURCES = Files.isDirectory(Path.of("src", "main", "java"))
            ? Path.of("src", "main", "java")
            : Path.of("core", "src", "main", "java");

    @Test
    void exposesASinglePublicConstructorThatRequiresALockManager() {
        List<Constructor<?>> publicConstructors = Arrays.stream(ProjectIndexingService.class.getConstructors())
                .filter(constructor -> Modifier.isPublic(constructor.getModifiers()))
                .toList();

        assertEquals(1, publicConstructors.size());
        assertTrue(Arrays.asList(publicConstructors.getFirst().getParameterTypes())
                .contains(ProjectIndexLockManager.class));
    }

    @Test
    void noProductionCodeFallsBackToProcessLocalOnlyLocking() throws IOException {
        assertTrue(Files.isDirectory(MAIN_SOURCES), "Sources de production introuvables : " + MAIN_SOURCES.toAbsolutePath());
        List<Path> offenders;
        try (Stream<Path> sources = Files.walk(MAIN_SOURCES)) {
            offenders = sources
                    .filter(path -> path.toString().endsWith(".java"))
                    .filter(ProjectIndexingServiceCompositionTest::callsProcessLocalOnly)
                    .toList();
        }

        assertEquals(List.of(), offenders);
    }

    @Test
    void productionLockManagerExposesNoProcessLocalFactory() {
        List<String> publicFactories = Arrays.stream(ProjectIndexLockManager.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()) && Modifier.isStatic(method.getModifiers()))
                .filter(method -> method.getReturnType().equals(ProjectIndexLockManager.class))
                .map(java.lang.reflect.Method::getName)
                .distinct()
                .sorted()
                .toList();

        assertEquals(List.of("fileBacked"), publicFactories);
        assertTrue(Arrays.stream(ProjectIndexLockManager.class.getDeclaredConstructors())
                .noneMatch(constructor -> Modifier.isPublic(constructor.getModifiers())));
    }

    private static boolean callsProcessLocalOnly(Path source) {
        try {
            return Files.readString(source).contains("processLocalOnly(");
        } catch (IOException exception) {
            throw new java.io.UncheckedIOException(exception);
        }
    }
}
