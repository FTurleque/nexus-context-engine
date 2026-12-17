package com.nexus.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Idempotence de la redaction : {@code redact(redact(x)) == redact(x)} sans refus à la seconde passe.
 * C'est la condition pour que les index dérivés ne redigent pas de nouveau un contenu déjà redigé
 * par l'indexation (AUD-PRF-03).
 */
class SensitiveContentRedactorIdempotenceTest {

    static Stream<SecretRedactionProbeTest.Probe> probes() {
        return SecretRedactionProbeTest.probes();
    }

    @ParameterizedTest(name = "{0} (LF)")
    @MethodSource("probes")
    void redactingTwiceEqualsRedactingOnceWithLfSeparators(SecretRedactionProbeTest.Probe probe) {
        assertIdempotent(probe.input());
    }

    @ParameterizedTest(name = "{0} (CRLF)")
    @MethodSource("probes")
    void redactingTwiceEqualsRedactingOnceWithCrlfSeparators(SecretRedactionProbeTest.Probe probe) {
        assertIdempotent("first line\r\n" + probe.input().replace("\n", "\r\n") + "\r\nlast line\r\n");
    }

    @Test
    void redactingTwiceEqualsRedactingOnceOnGeneratedMixedContent() {
        List<String> inputs = new ArrayList<>();
        SecretRedactionProbeTest.probes().forEach(probe -> inputs.add(probe.input()));
        for (int size = 1; size <= inputs.size(); size += 3) {
            // Concaténations déterministes de plusieurs cas, en LF puis en CRLF.
            String joined = String.join("\n", inputs.subList(0, size));
            assertIdempotent(joined);
            assertIdempotent(joined.replace("\n", "\r\n"));
        }
        for (int index = 0; index < inputs.size(); index++) {
            String neighbour = inputs.get((index * 7 + 3) % inputs.size());
            assertIdempotent(inputs.get(index) + " " + neighbour + "\n" + neighbour + inputs.get(index));
        }
    }

    private static void assertIdempotent(String content) {
        String once = SensitiveContentRedactor.redact(content);
        String twice = SensitiveContentRedactor.redact(once);
        assertEquals(once, twice);
        assertEquals(once, SensitiveContentRedactor.redact(twice));
    }
}
