package com.nexus.security.redaction;

import com.nexus.index.FileCategory;
import com.nexus.index.SearchDocument;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Marque de contenu redigé : fabriquée par le redacteur seul, porteuse de la version de politique. */
class RedactedTextTest {

    private static final String SECRET_TEXT = "password = \"marked-secret-value-0123\"; visible";

    @Test
    void isNotConstructibleOutsideTheSecurityPackage() {
        assertTrue(Modifier.isFinal(RedactedText.class.getModifiers()));
        assertTrue(Arrays.stream(RedactedText.class.getDeclaredConstructors())
                .noneMatch(constructor -> Modifier.isPublic(constructor.getModifiers())
                        || Modifier.isProtected(constructor.getModifiers())));
        assertTrue(Arrays.stream(RedactedText.class.getMethods())
                .filter(method -> Modifier.isStatic(method.getModifiers()))
                .noneMatch(method -> method.getReturnType() == RedactedText.class));
    }

    @Test
    void redactMarkedCarriesTheRedactedValueAndTheCurrentPolicyVersion() {
        RedactedText marked = SensitiveContentRedactor.redactMarked(SECRET_TEXT);

        assertEquals(SensitiveContentRedactor.redact(SECRET_TEXT), marked.value());
        assertEquals(SensitiveContentRedactor.POLICY_VERSION, marked.policyVersion());
        assertTrue(marked.isCurrent());
        assertFalse(marked.value().contains("marked-secret-value-0123"));
        assertFalse(marked.toString().contains("visible"), "la valeur ne figure pas dans toString");
    }

    @Test
    void anOlderPolicyVersionIsNotCurrent() {
        assertFalse(RedactedTextFixtures.forged("text", "secret-redaction-v0").isCurrent());
    }

    @Test
    void redactMarkedKeepsRefusingAnOversizedSecret() {
        String oversized = "password = \"" + "x".repeat(5_000) + "\"";

        assertThrows(OversizedSecretException.class, () -> SensitiveContentRedactor.redactMarked(oversized));
    }

    @Test
    void searchDocumentRefusesAMarkAnotherContentThanItsOwn() {
        RedactedText marked = SensitiveContentRedactor.redactMarked("clean text");

        assertThrows(IllegalArgumentException.class, () -> new SearchDocument(
                "a.md", "markdown", FileCategory.DOCUMENTATION, "other text", List.of(), marked));
    }

    @Test
    void safeContentReusesAMarkAtTheCurrentVersionAndRedactsOtherwise() {
        RedactedText current = SensitiveContentRedactor.redactMarked(SECRET_TEXT);
        SearchDocument marked = SearchDocument.redacted(
                "a.md", "markdown", FileCategory.DOCUMENTATION, current, List.of());
        assertSame(marked.content(), marked.safeContent());

        // Une marque d'une autre version ou un contenu brut sont redigés ici.
        RedactedText older = RedactedTextFixtures.forged(SECRET_TEXT, "secret-redaction-v0");
        SearchDocument stale = SearchDocument.redacted(
                "a.md", "markdown", FileCategory.DOCUMENTATION, older, List.of());
        SearchDocument raw = new SearchDocument(
                "a.md", "markdown", FileCategory.DOCUMENTATION, SECRET_TEXT, List.of());
        assertEquals(current.value(), stale.safeContent());
        assertEquals(current.value(), raw.safeContent());
    }

    @Test
    void forgedCurrentMarkIsTrustedAsIs() {
        // Preuve que la marque courante saute la redaction : le texte forgé n'est pas modifié.
        RedactedText forged = RedactedTextFixtures.forged(SECRET_TEXT, SensitiveContentRedactor.POLICY_VERSION);
        SearchDocument document = SearchDocument.redacted(
                "a.md", "markdown", FileCategory.DOCUMENTATION, forged, List.of());

        assertEquals(SECRET_TEXT, document.safeContent());
    }
}
