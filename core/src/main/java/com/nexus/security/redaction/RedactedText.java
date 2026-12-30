package com.nexus.security.redaction;

import java.util.Objects;

/**
 * Contenu produit par {@link SensitiveContentRedactor#redactMarked(String)} et version de la politique
 * de redaction qui l'a produit. Le type ne se construit pas hors du redacteur : un texte brut ne peut
 * donc pas se faire passer pour un contenu déjà redigé, et un index dérivé ne saute la redaction que
 * pour un contenu marqué à {@link SensitiveContentRedactor#POLICY_VERSION}.
 */
public final class RedactedText {

    private final String value;
    private final String policyVersion;

    RedactedText(String value, String policyVersion) {
        this.value = Objects.requireNonNull(value, "value");
        this.policyVersion = Objects.requireNonNull(policyVersion, "policyVersion");
    }

    /** Texte redigé. */
    public String value() {
        return value;
    }

    /** Version de la politique de redaction qui a produit {@link #value()}. */
    public String policyVersion() {
        return policyVersion;
    }

    /** Vrai si le texte a été redigé par la politique courante. */
    public boolean isCurrent() {
        return SensitiveContentRedactor.POLICY_VERSION.equals(policyVersion);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof RedactedText text
                && value.equals(text.value)
                && policyVersion.equals(text.policyVersion);
    }

    @Override
    public int hashCode() {
        return Objects.hash(value, policyVersion);
    }

    @Override
    public String toString() {
        return "RedactedText[policyVersion=" + policyVersion + ", length=" + value.length() + "]";
    }
}
