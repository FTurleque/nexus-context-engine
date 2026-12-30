package com.nexus.index.scan;

import com.nexus.index.SourceLanguage;

import java.util.Locale;

/** Reconnaît un fichier de test à son nom, par langage (BE-0096) ; un autre langage n'a pas de règle. */
final class TestFileNaming {

    private TestFileNaming() {
    }

    static boolean isTest(SourceLanguage language, String fileName) {
        String stem = fileName.substring(0, Math.max(0, fileName.lastIndexOf('.')));
        String lowerStem = stem.toLowerCase(Locale.ROOT);
        return switch (language) {
            // La casse compte : Credit.kt n'est pas un test.
            case JAVA, KOTLIN -> stem.endsWith("Test") || stem.endsWith("Tests") || stem.endsWith("IT");
            case PYTHON -> fileName.toLowerCase(Locale.ROOT).endsWith(".py")
                    && (lowerStem.startsWith("test_") || lowerStem.endsWith("_test"));
            case JAVASCRIPT, TYPESCRIPT -> lowerStem.endsWith(".test") || lowerStem.endsWith(".spec");
            default -> false;
        };
    }
}
