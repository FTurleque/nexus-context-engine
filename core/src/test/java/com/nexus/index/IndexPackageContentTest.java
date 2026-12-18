package com.nexus.index;

import com.nexus.index.service.ProjectIndexingService;
import com.nexus.paths.RepositoryPath;
import com.nexus.security.ProjectPathGuard;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Le package du modèle d'index ne porte ni verrou, ni jauge de capacité, ni exécuteur de tâches ;
 * l'exécuteur n'est plus un type public ; les commodités réservées aux tests ne sont plus publiques.
 */
class IndexPackageContentTest {

    private static final Path INDEX_SOURCES = Path.of("core", "src", "main", "java", "com", "nexus", "index");

    @Test
    void indexPackageHoldsNoLockManagerCapacityGateNorTaskRunner() throws Exception {
        for (String moved : List.of(
                "ProjectIndexLockManager", "IndexingCapacityGate", "ExternalTaskRunner")) {
            assertThrows(ClassNotFoundException.class, () -> Class.forName("com.nexus.index." + moved));
        }
        try (Stream<Path> sources = Files.list(INDEX_SOURCES)) {
            for (Path source : sources.filter(path -> path.toString().endsWith(".java")).toList()) {
                String text = Files.readString(source);
                assertFalse(text.contains("FileChannel"), source + " verrouille un fichier");
                assertFalse(text.contains("new Thread(") || text.contains("Executors."),
                        source + " lance un thread");
            }
        }
    }

    @Test
    void externalTaskRunnerIsNotAPublicType() throws Exception {
        Class<?> runner = Class.forName("com.nexus.index.service.ExternalTaskRunner");

        assertFalse(Modifier.isPublic(runner.getModifiers()));
        assertEquals(ProjectIndexingService.class.getPackageName(), runner.getPackageName());
    }

    @Test
    void pathConveniencesWithoutProductionCallerAreNotPublic() throws Exception {
        assertFalse(Modifier.isPublic(declared(RepositoryPath.class, "fromPath").getModifiers()));
        assertFalse(Modifier.isPublic(declared(ProjectPathGuard.class, "containsSymbolicLink").getModifiers()));
        assertTrue(Arrays.stream(ProjectPathGuard.class.getMethods())
                .noneMatch(method -> method.getName().equals("containsSymbolicLink")));
    }

    private static Method declared(Class<?> type, String name) {
        return Arrays.stream(type.getDeclaredMethods())
                .filter(method -> method.getName().equals(name))
                .findFirst()
                .orElseThrow();
    }
}
