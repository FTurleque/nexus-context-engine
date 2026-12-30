package com.nexus.index.java;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Une classe dont l'initialisation épuise la pile reste inutilisable jusqu'à l'arrêt de la JVM. L'analyseur
 * initialise donc JavaParser avant son premier fichier, quand la pile est libre.
 */
class JavaParserInitializationTest {

    private static final String RICH_SOURCE = """
            package demo;
            import java.util.List;
            @Deprecated
            class B<T extends Number> extends C implements D {
                enum E { X, Y }
                record R(int a, String... b) { }
                static final int[] VALUES = {1, 2};
                B() { super(); }
                Object f(Object y) throws Exception {
                    for (int i = 0; i < 3; i++) { if (i == 2) { continue; } else { break; } }
                    try (var in = open()) { y = -VALUES[0] * 2L; } catch (RuntimeException | Error e) { throw e; }
                    Runnable r = () -> { }; java.util.function.Supplier<String> s = this::toString;
                    return switch (y) { case String t -> t; default -> y instanceof B<?> b ? (Object) 'c' : new Object() { }; };
                }
            }
            """;

    @Test
    void theFirstFileInitializesEveryClassTheFollowingOnesNeed() throws Exception {
        try (RecordingLoader loader = new RecordingLoader()) {
            Class<?> type = loader.loadClass(JavaParserLanguageAnalyzer.class.getName());
            Object analyzer = type.getConstructor().newInstance();
            Method analyze = type.getMethod("analyze", Path.class, Path.class, String.class);
            Path root = Path.of("project").toAbsolutePath();

            analyze.invoke(analyzer, root, root.resolve("A.java"), "class A { }");
            assertFalse(loader.parserClasses.isEmpty());
            loader.parserClasses.clear();
            analyze.invoke(analyzer, root, root.resolve("B.java"), RICH_SOURCE);

            assertEquals(Set.of(), loader.parserClasses);
        }
    }

    /** L'échec d'initialisation touche tous les fichiers : il ne doit pas passer pour un refus du premier. */
    @Test
    void anInitializationFailureIsNotReportedAsAnErrorOfTheFile() throws Exception {
        try (RecordingLoader loader = new RecordingLoader()) {
            loader.exhausted = "com.github.javaparser.JavaParser";
            Class<?> type = loader.loadClass(JavaParserLanguageAnalyzer.class.getName());
            Object analyzer = type.getConstructor().newInstance();
            Method analyze = type.getMethod("analyze", Path.class, Path.class, String.class);
            Path root = Path.of("project").toAbsolutePath();

            InvocationTargetException failure = assertThrows(InvocationTargetException.class,
                    () -> analyze.invoke(analyzer, root, root.resolve("A.java"), "class A { }"));

            assertInstanceOf(StackOverflowError.class, failure.getCause());
        }
    }

    /** JVM neuve pour l'analyseur : ses classes sont chargées de nouveau, et celles de JavaParser relevées. */
    private static final class RecordingLoader extends URLClassLoader {
        private final Set<String> parserClasses = new TreeSet<>();
        private String exhausted;

        private RecordingLoader() throws Exception {
            super(classPath(), ClassLoader.getPlatformClassLoader());
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            if (name.equals(exhausted)) {
                throw new StackOverflowError();
            }
            Class<?> found = super.findClass(name);
            if (name.startsWith("com.github.javaparser.")) {
                parserClasses.add(name);
            }
            return found;
        }

        private static URL[] classPath() throws Exception {
            List<URL> urls = new ArrayList<>();
            for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
                urls.add(Path.of(entry).toUri().toURL());
            }
            return urls.toArray(URL[]::new);
        }
    }
}
