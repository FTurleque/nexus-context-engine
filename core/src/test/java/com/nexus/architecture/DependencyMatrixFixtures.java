package com.nexus.architecture;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.SortedMap;
import java.util.SortedSet;

/**
 * Fixtures négatives générées de la matrice des sens : pour chaque entrée, une classe du package qui
 * importe un type d'un package que l'entrée n'autorise pas. Le package visé est choisi de façon
 * déterministe parmi les packages interdits, en tournant avec le rang de l'entrée pour varier les cas.
 */
final class DependencyMatrixFixtures {

    private DependencyMatrixFixtures() {
    }

    /** Package interdit à {@code pkg} qui sert de cible à sa fixture négative. */
    static String forbiddenTarget(SortedMap<String, SortedSet<String>> matrix, String pkg) {
        List<String> forbidden = matrix.keySet().stream()
                .filter(candidate -> !candidate.equals(pkg) && !matrix.get(pkg).contains(candidate))
                .toList();
        if (forbidden.isEmpty()) {
            throw new IllegalStateException("L'entrée " + pkg + " autorise tous les packages : aucune fixture négative");
        }
        int rank = List.copyOf(matrix.keySet()).indexOf(pkg);
        return forbidden.get(rank % forbidden.size());
    }

    /** Écrit la classe fautive de l'entrée {@code pkg} sous {@code root}. */
    static void write(Path root, String pkg, String target) throws IOException {
        Path file = root.resolve(pkg.replace('.', '/')).resolve("Fixture.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                package %s;

                import %s.Marker;

                class Fixture {
                }
                """.formatted(pkg, target), StandardCharsets.UTF_8);
    }
}
