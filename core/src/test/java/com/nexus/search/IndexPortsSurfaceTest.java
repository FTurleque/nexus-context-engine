package com.nexus.search;

import com.nexus.search.semantic.SemanticSearchIndex;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Surface des ports d'index dérivés : l'ouverture d'une session est la seule voie d'écriture de
 * documents, et elle n'a pas d'implémentation par défaut. {@code delete} n'écrit aucun document : il
 * supprime l'index entier d'un projet retiré.
 */
class IndexPortsSurfaceTest {

    @Test
    void lexicalPortWritesOnlyThroughAnAbstractOpenSession() {
        assertEquals(Set.of("close", "delete", "isPresent", "openSession", "search"), methodNames(SearchIndex.class));
        assertAbstractOpenSession(SearchIndex.class);
    }

    @Test
    void semanticPortWritesOnlyThroughAnAbstractOpenSession() {
        assertEquals(
                Set.of("close", "delete", "dimensions", "disabled", "enabled", "isCompatible", "openSession", "search",
                        "storedModelDigest"),
                methodNames(SemanticSearchIndex.class));
        assertAbstractOpenSession(SemanticSearchIndex.class);
    }

    private static void assertAbstractOpenSession(Class<?> port) {
        Method openSession = Arrays.stream(port.getDeclaredMethods())
                .filter(method -> method.getName().equals("openSession"))
                .findFirst()
                .orElseThrow();
        assertTrue(Modifier.isAbstract(openSession.getModifiers()), "openSession ne doit pas avoir de défaut");
        assertFalse(openSession.isDefault());
    }

    private static Set<String> methodNames(Class<?> port) {
        return Arrays.stream(port.getDeclaredMethods())
                .filter(method -> !method.isSynthetic())
                .map(Method::getName)
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
