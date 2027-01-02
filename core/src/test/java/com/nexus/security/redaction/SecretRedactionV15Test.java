package com.nexus.security.redaction;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Formes ajoutées par la politique {@code secret-redaction-v15}, chacune avec témoin et borne. */
class SecretRedactionV15Test {

    private static final String R = "[REDACTED]";

    private static String redact(String content) {
        return SensitiveContentRedactor.redact(content);
    }

    private static void assertMasked(String content, String... secrets) {
        for (String separator : new String[] {"\n", "\r\n", "\r"}) {
            String input = content.replace("\n", separator);
            String redacted = redact(input);
            for (String secret : secrets) {
                assertFalse(redacted.contains(secret), () -> redacted);
            }
            assertTrue(redacted.contains(R), redacted);
            assertEquals(separators(input), separators(redacted));
            assertEquals(redacted, redact(redacted), "stabilité");
        }
    }

    private static String separators(String content) {
        return content.replaceAll("[^\r\n]", "");
    }

    private static void assertRefused(String content) {
        OversizedSecretException refusal = assertThrows(OversizedSecretException.class, () -> redact(content));
        assertFalse(refusal.getMessage().contains("FFFF"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SSH_PASSPHRASE=FAKE1", "passphrase: FAKE1", "ENCRYPTION_KEY=FAKE1", "JWT_SIGNING_KEY=FAKE1",
            "masterKey = \"FAKE1\"", "db_passwords=FAKE1", "api_tokens=FAKE1", "access-tokens: FAKE1",
            "authTokens = \"FAKE1\"", "gpg --passphrase FAKE1 -d x", "<passphrase>FAKE1</passphrase>"})
    void compositeNamesAreSensitive(String content) {
        assertMasked(content, "FAKE1");
    }

    @Test
    void optionAndXmlElementKeepTheirSyntax() {
        assertEquals("gpg --passphrase [REDACTED] -d x", redact("gpg --passphrase FAKE1 -d x"));
        assertEquals("<passphrase>[REDACTED]</passphrase>", redact("<passphrase>FAKE1</passphrase>"));
        assertEquals("<wsse:Password Type=\"PasswordText\">[REDACTED]</wsse:Password>",
                redact("<wsse:Password Type=\"PasswordText\">FAKE1</wsse:Password>"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "maxTokens = 4096", "max_tokens: 4096", "tokens = 12", "secrets: inherit", "primary_key: id",
            "masterKeyboard = 1", "passphraseLength = 12", "<wsse:Username>visible</wsse:Username>",
            "[\"--password-file\", \"conf.txt\"]", "[\"--tokenizer\", \"simple\"]", "[\"--password\", \"--verbose\"]",
            "if (token[i] == \"x\")", "char name[] = \"visible\";", "var userName string = \"visible\"",
            "password string", "see ?design=1&signal=2 at https://example.test/?design=1&signal=2",
            "pypi-publish-with-attestations-v2", "xapp-configuration-of-the-client", "whsec_short", "my-dckr_pat",
            "credentials: []", "curl -d 'a\nb' -d 'c\nd' -d 'e\nf' -d 'g\nh' -d 'i\nj' https://x.test"})
    void ordinaryContentStaysIntact(String content) {
        assertEquals(content, redact(content));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ENTRYPOINT [\"app\",\"--password\",\"FAKE1\"]",
            "{\"args\": [\"--api-key\", \"FAKE1\"]}",
            "args: [--password, FAKE1]",
            "args:\n  - --password\n  - FAKE1\n  - --verbose",
            "args:\n  - \"--password\"\n  - \"FAKE1\"\n  - --verbose",
            "[\n  \"--password\",\n  \"FAKE1\",\n  \"--verbose\"\n]"})
    void theElementFollowingASensitiveOptionIsMasked(String content) {
        assertMasked(content, "FAKE1");
        if (content.contains("--verbose")) {
            assertTrue(redact(content).contains("--verbose"), redact(content));
        }
    }

    @Test
    void optionElementIsBounded() {
        assertEquals("[\"--password\", \"[REDACTED]\"]",
                redact("[\"--password\", \"" + "F".repeat(4_096) + "\"]"));
        assertRefused("[\"--password\", \"" + "F".repeat(4_097) + "\"]");
        assertRefused("[--password, " + "F".repeat(4_097) + "]");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "passwords: [FAKE1, FAKE2]",
            "{\"password\": [\"FAKE1\",\"FAKE2\"], \"user\": \"bob\"}",
            "{\n  \"password\": [\n    \"FAKE1\",\n    \"FAKE2\"\n  ],\n  \"user\": \"bob\"\n}",
            "password := []byte(\"FAKE1\")",
            "password = []byte(\"FAKE1\")",
            "password = [ # ]\n  \"FAKE1\"\n]"})
    void aListAssignedToASensitiveKeyIsMaskedWhole(String content) {
        assertMasked(content, "FAKE1", "FAKE2");
        if (content.contains("\"user\"")) {
            assertTrue(redact(content).contains("\"user\": \"bob\""), redact(content));
        }
    }

    @Test
    void listIsBounded() {
        assertEquals("password = [REDACTED]", redact("password = [" + "F".repeat(4_094) + "]"));
        assertRefused("password = [" + "F".repeat(4_095) + "]");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "db.password=FAKE1,FAKE2", "db.password=FAKE1;FAKE2", "password: FAKE1}FAKE2",
            "password: FAKE1]FAKE2", "- DB_PASSWORD=FAKE1,FAKE2", "export DB_PASSWORD=FAKE1,FAKE2",
            "ENV DB_PASSWORD=FAKE1,FAKE2", "+db.password=FAKE1,FAKE2", "  password: FAKE1, FAKE2",
            "db.password=FAKE1,FAKE2\\\n  FAKE3", "# don't\ndb.password=FAKE1,FAKE2",
            "a = { b = 1 }\ndb.password=FAKE1,FAKE2"})
    void anUnquotedValueAtTheHeadOfItsLineIsMaskedPastItsSeparators(String content) {
        assertMasked(content, "FAKE1", "FAKE2", "FAKE3");
    }

    @Test
    void theEndOfAnUnquotedValueDependsOnItsContext() {
        assertEquals("Password=[REDACTED];User=sa", redact("Password=FAKE1;User=sa"));
        assertEquals("password = [REDACTED];", redact("password = FAKE1;"));
        assertEquals("password: [REDACTED] # note", redact("password: FAKE1,FAKE2 # note"));
        assertEquals("password: [REDACTED]", redact("password: FAKE1 // note"));
        assertEquals("{password: [REDACTED], user: bob}", redact("{password: FAKE1, user: bob}"));
        assertEquals("{\"password\": \"[REDACTED]\", \"user\": \"bob\"}",
                redact("{\"password\": \"FAKE1\", \"user\": \"bob\"}"));
        assertEquals("x = {\n  password: [REDACTED], user: bob\n}", redact("x = {\n  password: FAKE1, user: bob\n}"));
        assertEquals("f(\n  password=[REDACTED], user=bob)", redact("f(\n  password=FAKE1, user=bob)"));
    }

    @Test
    void anUnquotedHeadValueIsBounded() {
        assertEquals("db.password=[REDACTED]", redact("db.password=" + "F".repeat(2_000) + "," + "F".repeat(2_095)));
        assertRefused("db.password=" + "F".repeat(2_000) + "," + "F".repeat(2_096));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "char password[] = \"FAKE1\";", "char password[16] = \"FAKE1\";", "char password[MAX] = \"FAKE1\";",
            "var dbPassword string = \"FAKE1\"", "const password string = \"FAKE1\""})
    void arrayAndTypedDeclarationsAreMasked(String content) {
        assertMasked(content, "FAKE1");
        assertTrue(redact(content).startsWith(content.substring(0, content.indexOf('"'))), redact(content));
    }

    @Test
    void aBacktickValueIsMaskedUpToItsClosing() {
        assertMasked("const password = `FAKE1\nFAKE2`;\nconst region = \"eu\";", "FAKE1", "FAKE2");
        assertTrue(redact("const password = `FAKE1\nFAKE2`;\nconst region = \"eu\";")
                .endsWith("const region = \"eu\";"));
        assertMasked("password = `FAKE1\nvisible", "FAKE1");
        assertTrue(redact("password = `FAKE1\nvisible").contains("visible"));
        assertMasked("password = `a\\`FAKE1`", "FAKE1");
        assertEquals("password = [REDACTED]", redact("password = `" + "F".repeat(4_096) + "`"));
        assertRefused("password = `" + "F".repeat(4_097) + "`");
    }

    record Family(String prefix, char filler) { }

    static Stream<Family> families() {
        return Stream.of("gl" + "dt-", "gl" + "rt-", "hv" + "s.", "dop_" + "v1_", "shp" + "at_", "pypi-" + "AgE",
                        "xap" + "p-1-", "whs" + "ec_", "GOC" + "SPX-", "dckr_" + "pat_")
                .map(prefix -> new Family(prefix, 'a'));
    }

    @ParameterizedTest
    @MethodSource("families")
    void tokenFamiliesAreMaskedAtTheirBoundAndRefusedAbove(Family family) {
        assertEquals("see [REDACTED] here", redact("see " + family.prefix() + "a".repeat(20) + " here"));
        assertEquals("see [REDACTED] here", redact("see " + family.prefix() + "a".repeat(255) + " here"));
        String above = family.prefix() + "F".repeat(256);
        assertRefused("see " + above + " here");
        assertEquals("see " + family.prefix() + "a".repeat(19) + " here",
                redact("see " + family.prefix() + "a".repeat(19) + " here"));
    }

    @Test
    void gitLabTokensKeepNoSuffixPastTheirDots() {
        String routable = "gl" + "pat-" + "a".repeat(27) + ".01." + "b".repeat(9);
        assertEquals("see [REDACTED] here", redact("see " + routable + " here"));
        assertRefused("see gl" + "pat-" + "F".repeat(200) + "." + "F".repeat(55) + " here");
    }

    @Test
    void aFamilyNeverCutsAValueMaskedAsAWhole() {
        String token = "dckr_" + "pat_" + "a".repeat(27);
        assertFalse(redact("password = a " + token + " b").contains(" b"));
        assertFalse(redact("Authorization: Bearer hv" + "s." + "a".repeat(24) + "-suite").contains("suite"));
    }

    @Test
    void discordWebhookAndUrlSignatureAreMasked() {
        assertEquals("https://discord.com/api/webhooks/[REDACTED]",
                redact("https://discord.com/api/webhooks/1/FAKE1"));
        assertEquals("https://discordapp.com/api/webhooks/[REDACTED]",
                redact("https://discordapp.com/api/webhooks/1/FAKE1"));
        assertEquals("https://acct.blob.core.windows.net/c?sv=1&sig=[REDACTED]&se=2027",
                redact("https://acct.blob.core.windows.net/c?sv=1&sig=FAKE2%3D&se=2027"));
        assertEquals("u?a=1&amp;sig=[REDACTED]&amp;b", redact("u?a=1&amp;sig=FAKE2&amp;b"));
        assertEquals("https://discord.com/api/webhooks/[REDACTED]",
                redact("https://discord.com/api/webhooks/" + "F".repeat(4_096)));
        assertRefused("https://discord.com/api/webhooks/" + "F".repeat(4_097));
        assertEquals("u?sig=[REDACTED]", redact("u?sig=" + "F".repeat(4_096)));
        assertRefused("u?sig=" + "F".repeat(4_097));
    }

    private static String literals(int count) {
        return "-d 'a\nb' ".repeat(count);
    }

    @Test
    void curlRefusesIdentifiersBeyondItsMultilineLiteralBound() {
        assertTrue(redact("curl " + literals(4) + "-u admin:FAKE1").contains("-u admin:[REDACTED]"));
        OversizedSecretException refusal = assertThrows(
                OversizedSecretException.class, () -> redact("curl " + literals(5) + "-u admin:FAKE1"));
        assertFalse(refusal.getMessage().contains("FAKE1"));
        assertThrows(OversizedSecretException.class, () -> redact("curl " + literals(5) + "--user=admin:FAKE1"));
    }

    private static String nested(int count) {
        StringBuilder content = new StringBuilder();
        for (int level = 0; level < count; level++) {
            content.append("curl ").append(level % 2 == 0 ? '\'' : '"').append("x\n");
        }
        return content.append("curl -d 'a\nb' -u admin:FAKE1").toString();
    }

    @Test
    void nestedCurlCommandsNeverPublishTheirIdentifiers() {
        for (int count = 1; count <= 6; count++) {
            try {
                assertFalse(redact(nested(count)).contains("FAKE1"), "emboîtement " + count);
            } catch (OversizedSecretException refused) {
                assertTrue(count > 3, "refus dès " + count);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"--password\",", "password: [", "password = `", "db.password=a,", "char password[", "?sig=",
            "curl -d 'a\nb' ", "[--password, ", "passwords: [a] ", "password: a\n"})
    void hostileRepetitionsHaveBoundedCost(String unit) {
        List<Integer> sizes = new ArrayList<>(List.of(1 << 18, 1 << 19));
        for (int size : sizes) {
            String content = unit.repeat(size / unit.length());
            assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
                try {
                    redact(content);
                } catch (OversizedSecretException refused) {
                    // Un refus est une issue admise : seul le coût est vérifié.
                }
            });
        }
    }

    /** Bornes antérieures à la v15, épinglées à N ; N + 1 est une limite de la sonde. */
    @Test
    void earlierBoundsHoldAtTheirLimit() {
        String pair = "{\"name\": \"" + "a".repeat(245) + "_password\", \"value\": \"FAKE1\"}";
        assertFalse(redact(pair).contains("FAKE1"), redact(pair));
        assertFalse(redact("password: !a !b |\n  FAKE1").contains("FAKE1"));
        assertFalse(redact("- name: DB_PASSWORD\n  value: !a !b FAKE1").contains("FAKE1"));
        assertFalse(redact("password = rb\"\"\"\nFAKE1\n\"\"\"").contains("FAKE1"));
    }
}
