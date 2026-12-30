package com.nexus.security.redaction;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * Redaction marquée : {@code redactMarked} rend {@code redact³} (la boucle s'arrête dès qu'une passe ne change
 * plus le texte), stable sous {@code redact} sur la sonde et sur les contenus générés. Avant la session unique,
 * chaque index dérivé recevait {@code redact²} ; la v12 n'étant pas idempotente sur quelques formes, ce sont ce
 * texte stable et sa borne de trois passes, non l'idempotence de {@code redact}, qui autorisent les index
 * dérivés à ne pas redire un contenu marqué (AUD-PRF-03).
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

    /** Graine fixe : les cas générés sont les mêmes à chaque exécution, sous Windows comme sous Linux. */
    private static final long SEED = 20_261_217L;
    private static final int GENERATED_CASES = 20_000;

    private static final String[] KEYS = {
        "password", "passwd", "pwd", "token", "secret", "api_key", "apiKey", "client_secret", "access_key",
        "access_token", "private_key", "auth", "credentials", "db.password", "DB_PASSWORD", "secretKey"};
    private static final String[] SEPARATORS = {"=", " = ", ": ", ":", "\": \"", "\" : ", " := "};
    private static final String[] FILLERS = {
        "plain text", "int count = 3;", "// comment", "return value;", "<item>", "name: demo", "tokenizer", ""};

    @Test
    void redactingTwiceEqualsRedactingOnceOnSeededGeneratedCompositions() {
        Random random = new Random(SEED);
        for (int index = 0; index < GENERATED_CASES; index++) {
            String lineSeparator = random.nextInt(3) == 0 ? "\r\n" : "\n";
            int lines = 1 + random.nextInt(6);
            StringBuilder content = new StringBuilder();
            for (int line = 0; line < lines; line++) {
                content.append(generatedLine(random)).append(lineSeparator);
            }
            String generated = content.toString();
            try {
                assertIdempotent(generated);
            } catch (AssertionError | RuntimeException failure) {
                throw new AssertionError("cas " + index + " (graine " + SEED + ") : " + generated, failure);
            }
        }
    }

    private static String generatedLine(Random random) {
        String key = KEYS[random.nextInt(KEYS.length)];
        String separator = SEPARATORS[random.nextInt(SEPARATORS.length)];
        String value = generatedValue(random);
        return switch (random.nextInt(9)) {
            case 0 -> key + separator + value;
            case 1 -> "\"" + key + "\": \"" + value + "\"";
            case 2 -> key + " = '" + value + "';";
            case 3 -> "--" + key.toLowerCase(Locale.ROOT) + " " + value + " --verbose";
            case 4 -> "<" + key + ">" + value + "</" + key + ">";
            case 5 -> "Authorization: Bearer " + value + value;
            case 6 -> "jdbc://user:" + value + "@host/db " + FILLERS[random.nextInt(FILLERS.length)];
            case 7 -> privateKeyBlock(random, value);
            default -> FILLERS[random.nextInt(FILLERS.length)] + " " + value + " " + key + separator + value;
        };
    }

    private static String generatedValue(Random random) {
        String alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_-./+=";
        int length = 3 + random.nextInt(48);
        StringBuilder value = new StringBuilder();
        for (int index = 0; index < length; index++) {
            value.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return switch (random.nextInt(8)) {
            // Jetons à préfixe fixe, assemblés à l'exécution : aucun littéral au format d'un vrai jeton.
            case 0 -> "gh" + "p_" + value.toString().replaceAll("[^A-Za-z0-9_]", "x") + "abcdefghijklmnopqrstuv";
            case 1 -> "sk" + "-" + value + "abcdefghijklmnopqrstuvwxyz";
            case 2 -> "eyJ" + "hbGciOiJIUzI1NiJ9." + "eyJzdWIiOiIxMjM0NTY3ODkwIn0." + "abcdefghijklmnop";
            case 3 -> value.toString().replace("\"", "") + "\\\"escaped";
            case 4 -> "AK" + "IA" + "ABCDEFGHIJKLMNOP";
            default -> value.toString();
        };
    }

    private static String privateKeyBlock(Random random, String body) {
        String dashes = "-".repeat(5);
        String type = random.nextBoolean() ? "RSA PRIVATE KEY" : "PGP PRIVATE KEY BLOCK";
        String separator = random.nextBoolean() ? "\r\n" : "\n";
        return dashes + "BEGIN " + type + dashes + separator + body + separator + dashes + "END " + type + dashes;
    }

    @Test
    void markedRedactionHidesAValueThatNeedsASecondPass() {
        // Jeton à préfixe collé devant une clé : la v12 ne masque la valeur qu'à la seconde passe.
        String content = "h" + "f_" + "A".repeat(40) + "\"password\": FAKE1\n";

        String marked = SensitiveContentRedactor.redactMarked(content).value();

        assertFalse(marked.contains("FAKE1"), marked);
        assertEquals(marked, SensitiveContentRedactor.redact(marked));
    }

    @Test
    void markedRedactionReachesTheThirdPassOnAFormThatNeedsIt() {
        // Jeton collé devant une clé, valeur commençant par # et valeur entre parenthèses : trois passes.
        String content = "h" + "f_" + "A".repeat(40) + "\"password\": #FAKE1 auth=(zzz) token=#abc\n";
        String once = SensitiveContentRedactor.redact(content);
        String twice = SensitiveContentRedactor.redact(once);
        String thrice = SensitiveContentRedactor.redact(twice);

        assertNotEquals(once, twice);
        assertNotEquals(twice, thrice);
        String marked = SensitiveContentRedactor.redactMarked(content).value();
        assertEquals(thrice, marked);
        assertFalse(marked.contains("FAKE1"), marked);
        assertEquals(marked, SensitiveContentRedactor.redact(marked));
    }

    @Test
    void markedRedactionStopsAfterTheFirstPassWhenNothingChangesAnymore() {
        String clean = "class A { int count = 3; }\n";

        assertEquals(clean, SensitiveContentRedactor.redactMarked(clean).value());
    }

    private static void assertIdempotent(String content) {
        String marked = SensitiveContentRedactor.redactMarked(content).value();
        assertEquals(marked, SensitiveContentRedactor.redact(marked));
        String thirdPass = SensitiveContentRedactor.redact(
                SensitiveContentRedactor.redact(SensitiveContentRedactor.redact(content)));
        assertEquals(thirdPass, marked);
    }
}
