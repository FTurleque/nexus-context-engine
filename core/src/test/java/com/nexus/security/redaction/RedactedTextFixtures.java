package com.nexus.security.redaction;

/**
 * Fabrique de test d'une marque que seul le redacteur sait produire : sert à prouver que les index
 * dérivés font confiance à la marque courante et rejouent la redaction pour toute autre.
 */
public final class RedactedTextFixtures {

    private RedactedTextFixtures() {
    }

    /** Texte quelconque présenté comme redigé sous {@code policyVersion}, sans passer par le redacteur. */
    public static RedactedText forged(String text, String policyVersion) {
        return new RedactedText(text, policyVersion);
    }
}
