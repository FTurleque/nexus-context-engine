package com.nexus.testsupport;

import com.github.javaparser.JavaParser;

/** Source Java valide dont l'imbrication épuise la pile de l'analyseur sur la JVM courante. */
public final class DeeplyNestedJava {

    private static final int FIRST_DEPTH = 1_000;
    /** Garde le fichier sous la taille maximale d'un fichier de projet. */
    private static final int MAX_DEPTH = 256_000;

    private DeeplyNestedJava() {
    }

    /**
     * Double la profondeur jusqu'à l'épuisement : la profondeur acceptée dépend de la JVM et de sa pile. La
     * source rendue est deux fois plus profonde que la première refusée, pour qu'une pile un peu moins
     * remplie ne l'accepte pas.
     */
    public static String source(String className) {
        for (int depth = FIRST_DEPTH; depth <= MAX_DEPTH; depth *= 2) {
            try {
                new JavaParser().parse(nested(className, depth));
            } catch (StackOverflowError exhausted) {
                return nested(className, 2 * depth);
            }
        }
        throw new IllegalStateException("Pile de l'analyseur jamais épuisée jusqu'à " + MAX_DEPTH + " parenthèses");
    }

    private static String nested(String className, int depth) {
        return "class " + className + " { int nested = " + "(".repeat(depth) + "1" + ")".repeat(depth) + "; }\n";
    }
}
