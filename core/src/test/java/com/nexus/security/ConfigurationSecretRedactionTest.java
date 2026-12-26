package com.nexus.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.Random;
import java.util.function.IntFunction;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Formes de configuration, de déploiement et de script de {@code secret-redaction-v14} : rendus exacts
 * en LF, CRLF et CR, bornes à N et N + 1, témoins laissés intacts et coût borné sur un contenu hostile.
 */
class ConfigurationSecretRedactionTest {

    private static final int BOUND = 4096;
    private static final String[] SEPARATORS = {"\n", "\r\n", "\r"};

    static Stream<Arguments> renderings() {
        return Stream.of(
                // Paire nom et valeur.
                arguments("  - name: DB_PASSWORD\n    value: FAKE1, suite # note\n  - name: LOG_LEVEL\n    value: debug",
                        "  - name: DB_PASSWORD\n    value: [REDACTED] # note\n  - name: LOG_LEVEL\n    value: debug"),
                arguments("- value: FAKE1\n  name: DB_PASSWORD\n- value: visible\n  name: REGION",
                        "- value: [REDACTED]\n  name: DB_PASSWORD\n- value: visible\n  name: REGION"),
                arguments("- name: DB_PASSWORD\n  description: texte\n\n  value: FAKE1",
                        "- name: DB_PASSWORD\n  description: texte\n\n  value: [REDACTED]"),
                arguments("- name: TLS_SECRET\n  value: |\n    FAKE1\n    FAKE2\n- name: REGION\n  value: eu",
                        "- name: TLS_SECRET\n  value: |\n    [REDACTED]\n    [REDACTED]\n- name: REGION\n  value: eu"),
                arguments("{\"name\": \"DB_PASSWORD\", \"type\": {\"id\": 1}, \"value\": \"FAKE1\"}",
                        "{\"name\": \"DB_PASSWORD\", \"type\": {\"id\": 1}, \"value\": \"[REDACTED]\"}"),
                arguments("[{ \"Name\": \"/app/db_password\",\n   \"Value\": \"FAKE1\" },\n { \"Name\": \"region\",\n   \"Value\": \"eu\" }]",
                        "[{ \"Name\": \"/app/db_password\",\n   \"Value\": \"[REDACTED]\" },\n { \"Name\": \"region\",\n   \"Value\": \"eu\" }]"),
                arguments("{\"key\": \"DB_PASSWORD\", \"name\": \"base\", \"value\": \"FAKE1\"}",
                        "{\"key\": \"DB_PASSWORD\", \"name\": \"base\", \"value\": \"[REDACTED]\"}"),
                arguments("env: [{name: API_TOKEN, value: FAKE1}, {name: REGION, value: eu}]",
                        "env: [{name: API_TOKEN, value: [REDACTED]}, {name: REGION, value: eu}]"),
                arguments("<property name=\"password\" value=\"FAKE1\"/><property name=\"region\" value=\"eu\"/>",
                        "<property name=\"password\" value=\"[REDACTED]\"/><property name=\"region\" value=\"eu\"/>"),
                arguments("<property value='FAKE1' name='password'/>", "<property value='[REDACTED]' name='password'/>"),
                arguments("<property name=\"password\"\n    value=\"FAKE1\"/>", "<property name=\"password\"\n    value=\"[REDACTED]\"/>"),
                arguments("set {\n  name  = \"db.password\"\n  value = \"FAKE1\"\n}\nset {\n  name  = \"region\"\n  value = \"eu\"\n}",
                        "set {\n  name  = \"db.password\"\n  value = \"[REDACTED]\"\n}\nset {\n  name  = \"region\"\n  value = \"eu\"\n}"),
                arguments("-  - name: DB_PASSWORD\n-    value: FAKE1\n+  - name: DB_PASSWORD\n+    value: FAKE2",
                        "-  - name: DB_PASSWORD\n-    value: [REDACTED]\n+  - name: DB_PASSWORD\n+    value: [REDACTED]"),
                // Valeur sur plusieurs lignes.
                arguments("password: |\n  FAKE1\n  FAKE2\nvisible: oui", "password: [REDACTED]\n  [REDACTED]\n  [REDACTED]\nvisible: oui"),
                arguments("a:\n  \"db_password\": !!binary >2- # note\n\n    FAKE1\n\n      FAKE2\n\n  visible: oui",
                        "a:\n  \"db_password\": [REDACTED] # note\n\n    [REDACTED]\n\n      [REDACTED]\n\n  visible: oui"),
                arguments("- password: |\n    FAKE1\n- visible: oui", "- password: [REDACTED]\n    [REDACTED]\n- visible: oui"),
                arguments("+password: |\n+  FAKE1\n+visible: oui", "+password: [REDACTED]\n+  [REDACTED]\n+visible: oui"),
                arguments(" password: |\n-  FAKE1\n+  FAKE2\n visible: oui",
                        " password: [REDACTED]\n-  [REDACTED]\n+  [REDACTED]\n visible: oui"),
                arguments("db_password = <<EOF\nFAKE1\n\n  FAKE2\nEOF\nregion = \"eu\"",
                        "db_password = [REDACTED]\n[REDACTED]\n\n  [REDACTED]\nEOF\nregion = \"eu\""),
                arguments("db_password = <<-EOF\n  FAKE1\n  EOF\nregion = \"eu\"",
                        "db_password = [REDACTED]\n  [REDACTED]\n  EOF\nregion = \"eu\""),
                arguments("db.password=\\\n  FAKE1\\\n  FAKE2\ndb.user=app", "db.password=[REDACTED]\n  [REDACTED]\n  [REDACTED]\ndb.user=app"),
                arguments("db.password=FAKE1\\\n  FAKE2\ndb.user=app", "db.password=[REDACTED]\n  [REDACTED]\ndb.user=app"),
                arguments("password = \"\"\"\nFAKE1\nFAKE2\"\"\", region=\"eu\"\nvisible",
                        "password = \"\"\"[REDACTED]\n[REDACTED]\n[REDACTED]\"\"\", region=\"eu\"\nvisible"),
                arguments("password: str = dedent(f'''\n  FAKE1\n''')\nvisible = 1",
                        "password: [REDACTED]\n  [REDACTED]\n''')\nvisible = 1"),
                arguments("password = '''FAKE1\nvisible", "password = '''[REDACTED]\nvisible"),
                arguments("def f():\n    \"\"\"Lit password: la valeur.\"\"\"\n    return 1\n\"\"\"fin\"\"\"",
                        "def f():\n    \"\"\"Lit password: [REDACTED]\n    return 1\n\"\"\"fin\"\"\""),
                arguments("-password: |\n-  FAKE1\n-visible: oui", "-password: [REDACTED]\n-  [REDACTED]\n-visible: oui"),
                arguments("db_password = <<EOF\nvisible", "db_password = [REDACTED]\nvisible"),
                // Déclarations de déploiement.
                arguments("ENV DB_PASSWORD FAKE1, suite; fin  \nENV PATH /opt/bin", "ENV DB_PASSWORD [REDACTED]  \nENV PATH /opt/bin"),
                arguments("ENV DB_PASSWORD \\\n  FAKE1\nENV PATH /opt/bin", "ENV DB_PASSWORD [REDACTED]\n  [REDACTED]\nENV PATH /opt/bin"),
                arguments("+ARG API_TOKEN FAKE1\nONBUILD ENV API_TOKEN FAKE2", "+ARG API_TOKEN [REDACTED]\nONBUILD ENV API_TOKEN [REDACTED]"),
                arguments("#  define DB_PASSWORD \"FAKE1\" \"FAKE2\"\n#define SIZE 64", "#  define DB_PASSWORD [REDACTED]\n#define SIZE 64"),
                arguments("export DB_PASSWORD ?= FAKE1\nDB_TOKEN?='FAKE2'\nCC ?= gcc",
                        "export DB_PASSWORD ?= [REDACTED]\nDB_TOKEN?='[REDACTED]'\nCC ?= gcc"),
                arguments("DB_PASSWORD ?= \\\n  FAKE1\nCC ?= gcc", "DB_PASSWORD ?= [REDACTED]\n  [REDACTED]\nCC ?= gcc"),
                arguments("variable \"db_password\" {\n  validation {\n    default = \"visible\"\n  }\n  default = \"FAKE1\"\n}\nvariable \"region\" {\n  default = \"eu\"\n}",
                        "variable \"db_password\" {\n  validation {\n    default = \"visible\"\n  }\n  default = \"[REDACTED]\"\n}\nvariable \"region\" {\n  default = \"eu\"\n}"),
                arguments("variable \"db_credentials\" {\n  default = {\n    user = \"FAKE1\"\n    code = \"FAKE2\"\n  }\n  type = map\n}",
                        "variable \"db_credentials\" {\n  default = [REDACTED]\n\n\n\n  type = map\n}"),
                arguments("variable \"db_password\" {\n  default = <<EOF\nFAKE1\nEOF\n}",
                        "variable \"db_password\" {\n  default = <<EOF\n[REDACTED]\nEOF\n}"),
                arguments("variable \"db_password\" {\n  type = string\nENV API_TOKEN FAKE1",
                        "variable \"db_password\" {\n  type = string\nENV API_TOKEN [REDACTED]"),
                // Commandes.
                arguments("curl -sSu admin:FAKE1 https://exemple.test", "curl -sSu admin:[REDACTED] https://exemple.test"),
                arguments("curl -uadmin:FAKE1 --user=admin:FAKE2", "curl -uadmin:[REDACTED] --user=admin:[REDACTED]"),
                arguments("curl -X POST \\\n  -u 'admin:FAKE1 suite' \\\n  https://exemple.test",
                        "curl -X POST \\\n  -u 'admin:[REDACTED]' \\\n  https://exemple.test"),
                arguments("curl -u \"$USER:FAKE1\" x | sort -u a:b", "curl -u \"$USER:[REDACTED]\" x | sort -u a:b"),
                arguments("ConvertTo-SecureString -String 'FAKE1''FAKE2' -AsPlainText -Force",
                        "ConvertTo-SecureString -String '[REDACTED]' -AsPlainText -Force"),
                arguments("\"FAKE1\" | convertto-securestring -AsPlainText", "\"[REDACTED]\" | convertto-securestring -AsPlainText"),
                arguments("ConvertTo-SecureString FAKE1 -AsPlainText", "ConvertTo-SecureString [REDACTED] -AsPlainText"));
    }

    @ParameterizedTest
    @MethodSource("renderings")
    void configurationFormsAreMaskedWhateverTheLineSeparator(String input, String expected) {
        for (String separator : SEPARATORS) {
            String content = input.replace("\n", separator);
            String rendered = expected.replace("\n", separator);
            assertEquals(rendered, SensitiveContentRedactor.redact(content));
            assertEquals(rendered, SensitiveContentRedactor.redact(rendered), "seconde passe");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "metadata:\n  name: db-password\nspec:\n  value: visible",
        "{\"name\": \"DB_PASSWORD\"}, {\"value\": \"visible\"}",
        "{\"name\": \"DB_PASSWORD\", \"other\": {\"value\": \"visible\"}}",
        "<a name=\"password\"/><b value=\"visible\"/>",
        "{\"name\": \"Saisir le password\", \"value\": \"visible\"}",
        "String name = \"password\";\nint value = 3;",
        "docker run --label a \\\n  image",
        "notes: |\n  texte\nautre: >\n  texte",
        "ENV TOKENIZER_PATH /opt/bin",
        "ENV DB_PASSWORD",
        "#define TOKEN(x) x",
        "DB_PASSWORD ?= # vide",
        "variable \"region\" {\n  default = \"eu\"\n}",
        "curl -u \"$USER:$PASS\" x\ncurl -u ${USER}:${PASS} x\ncurl -u \"$env:USER:$env:PASS\" x",
        "curl -u admin https://exemple.test:8443/",
        "curl -O fichier; sort -u a:b",
        "libcurl -u admin:visible",
        "ConvertTo-SecureString \"$value\" -AsPlainText",
        "La commande ConvertTo-SecureString produit une chaîne",
    })
    void ordinaryConfigurationStaysIntact(String content) {
        for (String separator : SEPARATORS) {
            String separated = content.replace("\n", separator);
            assertEquals(separated, SensitiveContentRedactor.redact(separated));
        }
    }

    static Stream<Arguments> boundedForms() {
        return Stream.of(
                bounded("scalaire de bloc", size -> "password: |\n " + "x".repeat(size - 1) + "\nfin: 1"),
                bounded("heredoc", size -> "password = <<EOF\n" + "x".repeat(size) + "\nEOF\n"),
                bounded("triple quote", size -> "password = \"\"\"\n" + "x".repeat(size - 1) + "\"\"\"\n"),
                bounded("continuation", size -> "password=\\\n" + "x".repeat(size) + "\n"),
                bounded("ENV", size -> "ENV DB_PASSWORD " + "x".repeat(size) + "\n"),
                bounded("affectation conditionnelle", size -> "DB_PASSWORD ?= " + "x".repeat(size) + "\n"),
                bounded("objet Terraform", size -> "variable \"db_password\" {\n default = {" + "x".repeat(size - 1) + "}\n}"),
                bounded("paire YAML", size -> "- name: DB_PASSWORD\n  value: " + "x".repeat(size) + "\n"),
                bounded("curl", size -> "curl -u admin:" + "x".repeat(size) + " x"),
                bounded("ConvertTo-SecureString", size -> "ConvertTo-SecureString '" + "x".repeat(size) + "'"));
    }

    private static Arguments bounded(String name, IntFunction<String> content) {
        return arguments(name, content);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("boundedForms")
    void valueIsMaskedAtTheBoundAndRefusedJustAbove(String name, IntFunction<String> content) {
        assertFalse(SensitiveContentRedactor.redact(content.apply(BOUND)).contains("xx"), name);
        String above = content.apply(BOUND + 1);
        assertThrows(OversizedSecretException.class, () -> SensitiveContentRedactor.redact(above), name);
    }

    /** Un CR et un LF séparés par une ligne vide comptent pour deux : les lignes masquées ne se décalent pas. */
    @Test
    void mixedLineSeparatorsDoNotShiftTheMaskedLines() {
        String content = "a = \"x\"\r\ntoken = \"a\" +\r\"b\"\npassword: |\n  FAKE1\rfin";

        String redacted = SensitiveContentRedactor.redact(content);

        assertFalse(redacted.contains("FAKE1"), redacted);
        assertEquals(separators(content), separators(redacted));
        assertEquals("fin", redacted.substring(redacted.length() - 3));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "password: |\n", "password: |\n\n\n", "password=\\\n\n", "password=<<A\n", "password=<<A\nB\n", "password='''a\\'''\n",
        "password=", "password=<<A ", "password: | #", "PASSWORD ?= \"\"\"a\"\"\" ", "name: password\n", "name=password ", "value=x ", "\"name\":\"password\",", "{\"value\":1,",
        "name: 'a\\'", "'\\'\\", "ENV PASSWORD ", "PASSWORD ?= ", "?=", "variable \"password\" {\n", "variable password { ",
        "curl ", "curl -u ", "curl \"", "curl -u \"a:", "curl a\" ", "curl \\\n", "ConvertTo-SecureString ", "ConvertTo-SecureString ;",
        "ConvertTo-SecureString \"", "\"| ConvertTo-SecureString ", "' | ConvertTo-SecureString", "\"\"\"", "password \"\"\" ", "- ", "+", " "})
    void hostileRepetitionHasBoundedCost(String unit) {
        String content = unit.repeat(1_000_000 / unit.length());
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            try {
                assertEquals(separators(content), separators(SensitiveContentRedactor.redact(content)));
            } catch (OversizedSecretException refused) {
                // Un contenu hostile peut dépasser une borne : son refus est aussi un résultat borné.
                assertFalse(refused.getMessage().contains(unit));
            }
        });
    }

    private static final String[] FRAGMENTS = {
        "password", "db_password", "\"password\"", "name", "key", "value", "\"name\"", "\"value\"", ": ", " = ", "=", " ?= ", "|\n  ", ">-\n",
        "<<EOF\n", "\nEOF\n", "\"\"\"", "'''", "\\\n", "\n", "\n", "\n    ", "\r\n", "\r", "- ", "+", "ENV ", "#define ",
        "variable \"db_password\" {", "default = ", "{", "}", "[", ")", ", ", ";", "\"", "'", "\"FAKE1\"", "FAKE2 suite", " ", "curl -u ",
        "admin:FAKE3", "ConvertTo-SecureString ", "-AsPlainText", "$value", "<property ", "/>", " + ", " # c", "[REDACTED]"};

    /** Graine fixe : mêmes contenus à chaque exécution. */
    @Test
    void generatedConfigurationKeepsItsLineSeparatorsAndStabilizes() {
        Random random = new Random(20_261_226L);
        for (int index = 0; index < 50_000; index++) {
            StringBuilder builder = new StringBuilder();
            int size = 2 + random.nextInt(14);
            for (int part = 0; part < size; part++) builder.append(FRAGMENTS[random.nextInt(FRAGMENTS.length)]);
            String content = builder.toString();
            String marked = SensitiveContentRedactor.redactMarked(content).value();
            assertEquals(separators(content), separators(marked), content);
            assertEquals(marked, SensitiveContentRedactor.redact(marked), content);
        }
    }

    private static String separators(String content) {
        return content.replaceAll("[^\r\n]+", "");
    }
}
