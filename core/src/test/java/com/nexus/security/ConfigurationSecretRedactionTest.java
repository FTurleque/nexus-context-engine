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
import static org.junit.jupiter.api.Assertions.assertTrue;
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

    /** Formes relevées à la relecture de sécurité de la v14 : commentaires, chaînes et imbrication entre les entrées. */
    static Stream<Arguments> reviewedRenderings() {
        return Stream.of(
                // Paires nom et valeur.
                arguments("- \"name\": \"DB_PASSWORD\"\n  \"value\": \"FAKE1\"",
                        "- \"name\": \"DB_PASSWORD\"\n  \"value\": \"[REDACTED]\""),
                arguments("env:\n  - 'name': DB_PASSWORD\n    'value': 'FAKE1'",
                        "env:\n  - 'name': DB_PASSWORD\n    'value': '[REDACTED]'"),
                arguments("\"password\": |\n FAKE1\nvisible: oui",
                        "\"password\": [REDACTED]\n [REDACTED]\nvisible: oui"),
                arguments("- name: DB_PASSWORD\n  # value: changeme\n  value: FAKE1",
                        "- name: DB_PASSWORD\n  # value: [REDACTED]\n  value: [REDACTED]"),
                arguments("- name: DB_PASSWORD\n  # name: ancien\n  value: FAKE1",
                        "- name: DB_PASSWORD\n  # name: ancien\n  value: [REDACTED]"),
                arguments("- name: DB_PASSWORD\n  # - name: OLD\n  value: FAKE1",
                        "- name: DB_PASSWORD\n  # - name: OLD\n  value: [REDACTED]"),
                arguments("- name: DB_PASSWORD\n# note\n  value: FAKE1",
                        "- name: DB_PASSWORD\n# note\n  value: [REDACTED]"),
                arguments("- name: DB_PASSWORD # 1) prod\n  value: FAKE1",
                        "- name: DB_PASSWORD # 1) prod\n  value: [REDACTED]"),
                arguments("- name: DB_PASSWORD\n  # voir (doc\n  value: FAKE1",
                        "- name: DB_PASSWORD\n  # voir (doc\n  value: [REDACTED]"),
                arguments("- name: DB_PASSWORD  # mot de passe [prod\n  value: FAKE1",
                        "- name: DB_PASSWORD  # mot de passe [prod\n  value: [REDACTED]"),
                arguments("- name: DB_PASSWORD\n  description: a) le mot de passe\n  value: FAKE1",
                        "- name: DB_PASSWORD\n  description: a) le mot de passe\n  value: [REDACTED]"),
                arguments("- name: DB_PASSWORD\n  description: l'accès {prod\n  value: FAKE1",
                        "- name: DB_PASSWORD\n  description: l'accès {prod\n  value: [REDACTED]"),
                arguments("{\"a\":\"${x\",\"name\":\"DB_PASSWORD\",\"b\":\"\\\"q\\\" {\",\"value\":\"FAKE1\"},{\"name\":\"REGION\",\"value\":\"x\"}",
                        "{\"a\":\"${x\",\"name\":\"DB_PASSWORD\",\"b\":\"\\\"q\\\" {\",\"value\":\"[REDACTED]\"},{\"name\":\"REGION\",\"value\":\"x\"}"),
                arguments("- name: DB_PASSWORD\n  description: ouvre {\n  value: FAKE1",
                        "- name: DB_PASSWORD\n  description: ouvre {\n  value: [REDACTED]"),
                arguments("- name: DB_PASSWORD\n  description: user name: foo\n  value: FAKE1",
                        "- name: DB_PASSWORD\n  description: user name: foo\n  value: [REDACTED]"),
                arguments("- name: DB_PASSWORD\n  description: >\n    voir :) (ici\n    name: autre\n  value: FAKE1",
                        "- name: DB_PASSWORD\n  description: >\n    voir :) (ici\n    name: autre\n  value: [REDACTED]"),
                arguments("- name: DB_PASSWORD\n  tags:\n    - name: env\n      value: prod\n  value: FAKE1",
                        "- name: DB_PASSWORD\n  tags:\n    - name: env\n      value: prod\n  value: [REDACTED]"),
                arguments("{\"name\":\"DB_PASSWORD\",\"tags\":[{\"key\":\"env\",\"value\":\"prod\"}],\"value\":\"FAKE1\"}",
                        "{\"name\":\"DB_PASSWORD\",\"tags\":[{\"key\":\"env\",\"value\":\"prod\"}],\"value\":\"[REDACTED]\"}"),
                arguments("{\"name\":\"DB_PASSWORD\",\"meta\":{\"name\":\"x\"},\"value\":\"FAKE1\"}",
                        "{\"name\":\"DB_PASSWORD\",\"meta\":{\"name\":\"x\"},\"value\":\"[REDACTED]\"}"),
                arguments("{\n  \"name\": \"DB_PASSWORD\",\n  \"description\": \"user name: foo {\",\n  \"value\": \"FAKE1\"\n}",
                        "{\n  \"name\": \"DB_PASSWORD\",\n  \"description\": \"user name: foo {\",\n  \"value\": \"[REDACTED]\"\n}"),
                arguments("{\"value\":\"FAKE1\",\"tags\":[{\"name\":\"api_token\",\"value\":\"FAKE2\"}],\"name\":\"DB_PASSWORD\"}",
                        "{\"value\":\"[REDACTED]\",\"tags\":[{\"name\":\"api_token\",\"value\":\"[REDACTED]\"}],\"name\":\"DB_PASSWORD\"}"),
                arguments("-  value: FAKE1\n+  value: FAKE2\n   name: DB_PASSWORD",
                        "-  value: [REDACTED]\n+  value: [REDACTED]\n   name: DB_PASSWORD"),
                arguments("config: dict = {\"name\": \"DB_PASSWORD\",\n    \"value\": \"FAKE1\"}",
                        "config: dict = {\"name\": \"DB_PASSWORD\",\n    \"value\": \"[REDACTED]\"}"),
                arguments("{\"name\":\"DB_PASSWORD\",\"value\":[\"FAKE1\",\"FAKE2\"],\"type\":1}",
                        "{\"name\":\"DB_PASSWORD\",\"value\":\"[REDACTED]\",\"type\":1}"),
                arguments("{\"name\":\"DB_PASSWORD\",\"value\":{\"a\":\"FAKE1 }\",\n \"b\":\"FAKE2\"}}",
                        "{\"name\":\"DB_PASSWORD\",\"value\":\"[REDACTED]\"\n}"),
                arguments("- name: DB_PASSWORD\n  value: [FAKE1, FAKE2]\n- name: REGION\n  value: [eu]",
                        "- name: DB_PASSWORD\n  value: [REDACTED]\n- name: REGION\n  value: [eu]"),
                arguments("- name: !!str DB_PASSWORD\n  value: FAKE1",
                        "- name: !!str DB_PASSWORD\n  value: [REDACTED]"),
                arguments("- name: &n DB_PASSWORD\n  value: FAKE1",
                        "- name: &n DB_PASSWORD\n  value: [REDACTED]"),
                arguments("https://exemple.test/?name=password&value=FAKE1",
                        "https://exemple.test/?name=password&value=[REDACTED]"),
                arguments("curl -d '{\"name\":\"DB_PASSWORD\",\"value\":\"FAKE1\"}' x",
                        "curl -d '{\"name\":\"DB_PASSWORD\",\"value\":\"[REDACTED]\"}' x"),
                arguments("run 'name=password value=FAKE1' fin",
                        "run 'name=password value=[REDACTED]' fin"),
                arguments("<a title=\"x > y\" name=\"password\" value=\"FAKE1\"/>",
                        "<a title=\"x > y\" name=\"password\" value=\"[REDACTED]\"/>"),
                arguments("Foo(name=\"password\", other=f(1, 2), value=\"FAKE1\")",
                        "Foo(name=\"password\", other=f(1, 2), value=\"[REDACTED]\")"),
                arguments("{\"name\" => \"password\", \"value\" => \"FAKE1\"}",
                        "{\"name\" => \"password\", \"value\" => \"[REDACTED]\"}"),
                // Déclarations de déploiement et valeurs sur plusieurs lignes.
                arguments("variable \"db_password\" {\n  # ancien } bloc\n  default = \"FAKE1\"\n}",
                        "variable \"db_password\" {\n  # ancien } bloc\n  default = \"[REDACTED]\"\n}"),
                arguments("variable \"db_password\" {\n  type = string # {ancien\n  default = \"FAKE1\"\n}",
                        "variable \"db_password\" {\n  type = string # {ancien\n  default = \"[REDACTED]\"\n}"),
                arguments("variable \"db_password\" {\n  /* } */\n  default = \"FAKE1\"\n}",
                        "variable \"db_password\" {\n  /* } */\n  default = \"[REDACTED]\"\n}"),
                arguments("variable \"db_password\" {\n  // l'ancien }\n  default = \"FAKE1\"\n}",
                        "variable \"db_password\" {\n  // l'ancien }\n  default = \"[REDACTED]\"\n}"),
                arguments("variable \"db_password\" {\n  description = <<EOT\n  Forme } fermée\n  EOT\n  default = \"FAKE1\"\n}",
                        "variable \"db_password\" {\n  description = <<EOT\n  Forme } fermée\n  EOT\n  default = \"[REDACTED]\"\n}"),
                arguments("variable \"db_password\" {\n  description = <<EOT\n  Forme { ouverte\n  EOT\n  default = \"FAKE1\"\n}",
                        "variable \"db_password\" {\n  description = <<EOT\n  Forme { ouverte\n  EOT\n  default = \"[REDACTED]\"\n}"),
                arguments("variable \"db_password\" {\n  description = \"x ${lookup(var.m, \"}\")} y\"\n  default = \"FAKE1\"\n}",
                        "variable \"db_password\" {\n  description = \"x ${lookup(var.m, \"}\")} y\"\n  default = \"[REDACTED]\"\n}"),
                arguments("variable \"db_password\" {\n  default = tomap({\n    a = \"FAKE1\"\n  })\n  type = map\n}",
                        "variable \"db_password\" {\n  default = [REDACTED]\n\n\n  type = map\n}"),
                arguments("variable \"db_password\" {\n  default = trimspace(<<EOF\nFAKE1\nEOF\n  )\n  type = string\n}",
                        "variable \"db_password\" {\n  default = [REDACTED]\n\n\n\n  type = string\n}"),
                arguments("ENV DB_PASSWORD FAKE1 \\\n# note\n\n  FAKE2\nENV REGION eu",
                        "ENV DB_PASSWORD [REDACTED]\n# note\n\n  [REDACTED]\nENV REGION eu"),
                arguments("ENV DB_PASSWORD=\"FAKE1 \\\nFAKE2\"\nENV REGION eu",
                        "ENV DB_PASSWORD=\"[REDACTED]\n[REDACTED]\nENV REGION eu"),
                arguments("ENV A=b \\\n    DB_PASSWORD=\"FAKE1 \\\n    FAKE2\" \\\n    REGION=eu",
                        "ENV A=b \\\n    DB_PASSWORD=\"[REDACTED]\n    [REDACTED]\n    REGION=eu"),
                arguments("onbuild env API_TOKEN FAKE1 suite",
                        "onbuild env API_TOKEN [REDACTED]"),
                arguments("ONBUILD\tENV\tAPI_TOKEN\tFAKE1",
                        "ONBUILD\tENV\tAPI_TOKEN\t[REDACTED]"),
                arguments("Env API_TOKEN FAKE1\narg API_TOKEN \"FAKE2 suite\"",
                        "Env API_TOKEN [REDACTED]\narg API_TOKEN [REDACTED]"),
                arguments("DB_PASSWORD ??= FAKE1\nDB_TOKEN ||= FAKE2",
                        "DB_PASSWORD ??= [REDACTED]\nDB_TOKEN ||= [REDACTED]"),
                arguments("db_password = trimspace(<<EOF\nFAKE1\nEOF\n)",
                        "db_password = [REDACTED]\n[REDACTED]\nEOF\n)"),
                arguments("DB_PASSWORD=$(cat <<END-OF\nFAKE1\nEND-OF\n)",
                        "DB_PASSWORD=[REDACTED]\n[REDACTED]\nEND-OF\n)"),
                // Commandes.
                arguments("ConvertTo-SecureString -String:\"FAKE1\" -AsPlainText",
                        "ConvertTo-SecureString -String:\"[REDACTED]\" -AsPlainText"),
                arguments("ConvertTo-SecureString -String:FAKE1 -AsPlain",
                        "ConvertTo-SecureString -String:[REDACTED] -AsPlain"),
                arguments("ConvertTo-SecureString -String $(\"FAKE1\") -AsPlainText",
                        "ConvertTo-SecureString -String $(\"[REDACTED]\") -AsPlainText"),
                arguments("'FAKE1''s' | ConvertTo-SecureString",
                        "'[REDACTED]' | ConvertTo-SecureString"),
                arguments("\"FAKE1`\"b\" | ConvertTo-SecureString",
                        "\"[REDACTED]\" | ConvertTo-SecureString"),
                arguments("curl -s \\\n  # note\n  -u admin:FAKE1 x",
                        "curl -s \\\n  # note\n  -u admin:[REDACTED] x"),
                arguments("curl -d '{\n \"a\": 1\n}' -u admin:FAKE1 x",
                        "curl -d '{\n \"a\": 1\n}' -u admin:[REDACTED] x"),
                arguments("curl -H 'x\ncurl -u admin:FAKE1 x\necho 'a'",
                        "curl -H 'x\ncurl -u admin:[REDACTED] x\necho 'a'"),
                arguments("curl -u \"${USER:-admin}:FAKE1\" x",
                        "curl -u \"${USER:-admin}:[REDACTED]\" x"),
                arguments("curl -u admin:FAKE1; echo b",
                        "curl -u admin:[REDACTED]; echo b"),
                arguments("\"curl\" -u admin:FAKE1 x",
                        "\"curl\" -u admin:[REDACTED] x"),
                arguments("curl -pu admin:FAKE1 x", "curl -pu admin:[REDACTED] x"),
                arguments("ConvertTo-SecureString('FAKE1')", "ConvertTo-SecureString('[REDACTED]')"),
                arguments("db_password = << EOF\nFAKE1\nEOF", "db_password = [REDACTED]\n[REDACTED]\nEOF"),
                arguments("CURL -u admin:FAKE1 x",
                        "CURL -u admin:[REDACTED] x"),
                arguments("curl -u\\\n  admin:FAKE1 x",
                        "curl -u\\\n  admin:[REDACTED] x"));
    }

    static Stream<Arguments> laterReviewedRenderings() {
        return Stream.of(
                // Paire commentée, en entier ou en partie.
                arguments("env:\n# - name: DB_PASSWORD\n#   value: FAKE1\n- name: REGION\n  value: eu",
                        "env:\n# - name: DB_PASSWORD\n#   value: [REDACTED]\n- name: REGION\n  value: eu"),
                arguments("## - name: DB_PASSWORD\n##   value: FAKE1",
                        "## - name: DB_PASSWORD\n##   value: [REDACTED]"),
                arguments("+  # - name: DB_PASSWORD\n+  #   value: \"FAKE1\"",
                        "+  # - name: DB_PASSWORD\n+  #   value: \"[REDACTED]\""),
                arguments("// {\n//   \"name\": \"DB_PASSWORD\",\n//   \"value\": [\"FAKE1\",\n//     \"FAKE2\"]\n// }",
                        "// {\n//   \"name\": \"DB_PASSWORD\",\n//   \"value\": \"[REDACTED]\"\n//\n// }"),
                arguments("- name: DB_PASSWORD\n  value: x # value: FAKE1",
                        "- name: DB_PASSWORD\n  value: [REDACTED] # value: [REDACTED]"),
                arguments("- name: DB_PASSWORD\n  value: \"a\"\n  # value: FAKE1\n- name: REGION\n  # value: us\n  value: eu",
                        "- name: DB_PASSWORD\n  value: \"[REDACTED]\"\n  # value: [REDACTED]\n- name: REGION\n  # value: us\n  value: eu"),
                // Modèle Helm : une ligne d'action ne ferme rien.
                arguments("env:\n- name: DB_PASSWORD\n{{- if .Values.a }}\n  value: FAKE1\n{{- end }}\n- name: REGION\n  value: eu",
                        "env:\n- name: DB_PASSWORD\n{{- if .Values.a }}\n  value: [REDACTED]\n{{- end }}\n- name: REGION\n  value: eu"),
                arguments("password: |\n{{- if .Values.a }}\n  FAKE1\n{{- end }}\nregion: eu",
                        "password: [REDACTED]\n[REDACTED]\n  [REDACTED]\n{{- end }}\nregion: eu"),
                arguments("- name: DB_PASSWORD\n{% if a %}\n  value: FAKE1\n{% endif %}\n- name: DB_TOKEN\n<% if a %>\n  value: FAKE2",
                        "- name: DB_PASSWORD\n{% if a %}\n  value: [REDACTED]\n{% endif %}\n- name: DB_TOKEN\n<% if a %>\n  value: [REDACTED]"),
                arguments("a:\n  password: |\n{% if a %}\n\n{{ b }}\n    FAKE1\n{% endif %}\n  region: eu",
                        "a:\n  password: [REDACTED]\n[REDACTED]\n\n[REDACTED]\n    [REDACTED]\n{% endif %}\n  region: eu"),
                // Faux commentaire de bloc : */ collé à un nom de fichier.
                arguments("rm -rf /data /*\n{\n  \"name\": \"DB_PASSWORD\",\n  \"paths\": [\"**/*.java\"],\n  \"value\": \"FAKE1\"\n}",
                        "rm -rf /data /*\n{\n  \"name\": \"DB_PASSWORD\",\n  \"paths\": [\"**/*.java\"],\n  \"value\": \"[REDACTED]\"\n}"),
                // Nix.
                arguments("{ name = \"DB_PASSWORD\"; value = \"FAKE1\"; }",
                        "{ name = \"DB_PASSWORD\"; value = \"[REDACTED]\"; }"),
                arguments("{\n  value = \"FAKE1\";\n  type = \"env\";\n  name = \"DB_PASSWORD\";\n}",
                        "{\n  value = \"[REDACTED]\";\n  type = \"env\";\n  name = \"DB_PASSWORD\";\n}"),
                // Macro à paramètres.
                arguments("#define DB_PASSWORD() \"FAKE1\"\n#define DB_TOKEN(x, y) \"FAKE2\"",
                        "#define DB_PASSWORD() [REDACTED]\n#define DB_TOKEN(x, y) [REDACTED]"),
                // La quote fermante reste : la passe suivante ne cherche pas la prochaine dans le texte.
                arguments("curl -u 'a:FAKE1'b x\necho 'd'\ncurl -u a\"b:FAKE2\" x\necho \"d\"",
                        "curl -u 'a:[REDACTED]' x\necho 'd'\ncurl -u a\"b:[REDACTED]\" x\necho \"d\""),
                // Une quote isolée plus loin sur la ligne ne change pas la lecture du groupe.
                arguments("{\"name\":\"password\",\"value\":[\"}\",\"FAKE1\"]}, 5\" x",
                        "{\"name\":\"password\",\"value\":\"[REDACTED]\"}, 5\" x"));
    }

    @ParameterizedTest
    @MethodSource({"renderings", "reviewedRenderings", "laterReviewedRenderings"})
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
        "String name = \"token\"; return value == other;",
        "String name = \"password\"; String value = compute();",
        "val name = \"password\"\nval value = compute()",
        "curl -u \"${USER:-admin}:$PASS\" x",
        "ConvertTo-SecureString (Get-Content f) -AsPlainText",
        "arg password is required for login",
        "# define password rules here",
        "env token expired, retry",
        "- name: DB_PASSWORD\n# - name: OLD\n- name: REGION\n  value: eu",
        "{\"name\":\"REGION\",\"meta\":{\"name\":\"api_token\"},\"value\":\"visible\"}",
        "{\"name\":\"REGION\",\"description\":\"name: api_token\",\"value\":\"visible\"}",
        "curl -d \"$BODY\" x\nsort -u a:b",
        "REGION=$PASS psql <<EOF\nselect 1;\nEOF",
        "void f() { String name = \"password\"; String value = \"visible\"; }",
        "{\n  name = \"password\";\n  value = compute();\n}",
        "{\n  String name = \"password\";\n  value = \"visible\";\n}",
        "{ value = compute(); name = \"password\"; }",
        "# - name: DB_PASSWORD\n\n#   value: eu",
        "# - name: REGION\n#   value: eu",
        "- name: DB_PASSWORD\n# - name: REGION\n#   value: eu",
        "#define TOKEN(x) call(x)\n#define TOKENIZER(x) \"3\"",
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
                bounded("paire JSON à groupe", size -> "{\"name\":\"password\",\"value\":[" + "x".repeat(size - 1) + "]}"),
                bounded("valeur par défaut en appel", size -> "variable \"db_password\" {\n default = f(" + "x".repeat(size - 2) + ")\n}"),
                bounded("ENV à quote ouverte", size -> "ENV DB_PASSWORD=\"a \\\n" + "x".repeat(size - 1) + "\""),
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

    @Test
    void separatedCarriageReturnAndLineFeedStayTwoSeparators() {
        assertEquals("curl -u 'a:[REDACTED]\r[REDACTED]'\n", SensitiveContentRedactor.redact("curl -u 'a:FAKE1\rx'FAKE2\n"));
        assertEquals("{\"name\":\"password\",\"value\":\"[REDACTED]\"\r[REDACTED]\n}",
                SensitiveContentRedactor.redact("{\"name\":\"password\",\"value\":[\r\"FAKE1\",\n1]}"));
    }

    @Test
    void pairIsReadAtTheNestingBoundAndRefusedJustAbove() {
        String pair = "{\"name\":\"password\",\"value\":\"FAKE1\"}";
        int inner = 127;

        String redacted = SensitiveContentRedactor.redact("[".repeat(inner) + pair + "]".repeat(inner));

        assertEquals("[".repeat(inner) + pair.replace("FAKE1", "[REDACTED]") + "]".repeat(inner), redacted);
        String above = "[".repeat(inner + 1) + pair + "]".repeat(inner + 1);
        assertThrows(OversizedSecretException.class, () -> SensitiveContentRedactor.redact(above));
        String ordinary = "[".repeat(inner + 1) + "{\"name\":\"region\"}" + "]".repeat(inner + 1);
        assertEquals(ordinary, SensitiveContentRedactor.redact(ordinary));
    }

    /** Les ouvrants d'un commentaire, d'une chaîne ou d'un scalaire ne comptent pas dans l'imbrication du contenu. */
    @ParameterizedTest
    @ValueSource(strings = {"# %s\n%s", "description: x %s y\n%s", "{\"re\": \"%s\"}\n%s", "- run: 'a %s'\n%s", "/* %s */\n%s"})
    void openersOfALimitedZoneDoNotHideTheFollowingPair(String template) {
        String pair = "- name: DB_PASSWORD\n  value: FAKE1";
        for (int openers : new int[] {127, 128, 129, 5_000}) {
            for (String opener : new String[] {"(", "{", "["}) {
                String content = template.formatted(opener.repeat(openers), pair);
                assertEquals(content.replace("FAKE1", "[REDACTED]"), SensitiveContentRedactor.redact(content), openers + opener);
            }
        }
    }

    /** Un corps placé derrière des lignes d'action est masqué, ou refusé au-delà de la borne, jamais laissé en clair. */
    @Test
    void bodyBehindTemplateLinesIsMaskedOrRefused() {
        String key = "{{- a }}\n    password: |\n{{- b }}\n  password: |\n";
        String near = key + "{{- if .Values.a }}\n".repeat(50) + "   FAKE1\n";
        String far = key + "{{- if .Values.a }}\n".repeat(1_000) + "   FAKE1\n";

        String redacted = SensitiveContentRedactor.redact(near);

        assertFalse(redacted.contains("FAKE1"));
        assertEquals(separators(near), separators(redacted));
        assertThrows(OversizedSecretException.class, () -> SensitiveContentRedactor.redact(far));
    }

    @Test
    void pairNestedTooDeepInALimitedZoneIsRefused() {
        String pair = "{\"name\": \"DB_PASSWORD\", \"value\": \"FAKE1\"}";
        int inner = 127;

        String redacted = SensitiveContentRedactor.redact("# " + "[".repeat(inner) + pair);

        assertEquals("# " + "[".repeat(inner) + pair.replace("FAKE1", "[REDACTED]"), redacted);
        String above = "# " + "[".repeat(inner + 1) + pair;
        assertThrows(OversizedSecretException.class, () -> SensitiveContentRedactor.redact(above));
        String diff = "[\n".repeat(inner + 2) + "\n-name: DB_PASSWORD\n-value: FAKE1";
        assertThrows(OversizedSecretException.class, () -> SensitiveContentRedactor.redact(diff));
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
        "ConvertTo-SecureString \"", "\"| ConvertTo-SecureString ", "' | ConvertTo-SecureString", "\"\"\"", "password \"\"\" ", "- ", "+", " ",
        "name=", "value=", "name=a&value=b&", "value=y \\\" ", "name=x \\\" value=y ", "value:y \\' ", "\"${", "\"${a\" ", "'\"", "# ", "/* ", "<<", "<<A\n",
        "<a ", "{", "{\"name\":1,", "a: |\n", "a: (\n", "- name: a\n", "variable \"password\" {\n/* ", "default = f(", "curl '\n", "curl 'a\n' ", "'| ConvertTo-SecureString ",
        "curl a' \\\nb' \\\n", "curl a\" \\\nb\" \\\n", "`\"\" | ConvertTo-SecureString ", "curl -u ${", "curl -u a${", "# name: a\n", " /*\n*/a", "{ name = \"a\"; ",
        "{{value: |\n{{}},name: token}}\n", "{{value: |\n\n{{}},name: token}}\n", "{{value: |\n# a\n{{}},name: token}}\n", " \\\n\\\n# curl "})
    void hostileRepetitionHasBoundedCost(String unit) {
        String content = unit.repeat(400_000 / unit.length());
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            try {
                assertEquals(separators(content), separators(SensitiveContentRedactor.redact(content)));
            } catch (OversizedSecretException refused) {
                // Un contenu hostile peut dépasser une borne : son refus est aussi un résultat borné.
                assertFalse(refused.getMessage().contains(unit));
            }
        });
    }

    /** Le coût d'une taille double reste loin du quadruple qu'aurait une lecture quadratique, quote finale comprise. */
    @ParameterizedTest
    @ValueSource(strings = {
        "name=", "value=", "name=a&value=b&", "value=y \\\" ", "name=x \\\" value=y ", "value:y \\' ", "{\\\"name\\\": \\\"a\\\", ", "\"${a\" ",
        "curl '\n", "{\"name\":1,", "curl a' \\\nb' \\\n", "curl a\" \\\nb\" \\\n", "`\"\" | ConvertTo-SecureString ",
        " \\\n# curl ",
        "{{value: |\n{{}},name: token}}\n", "{{value: |\n\n{{}},name: token}}\n", "{{value: |\n# a\n{{}},name: token}}\n", " \\\n\\\n# curl "})
    void costGrowsLinearlyWithTheContent(String unit) {
        long small = bestDuration(hostile(unit, 1 << 19));
        long large = bestDuration(hostile(unit, 1 << 20));

        assertTrue(large < 3 * small + 200_000_000L, () -> small + " ns puis " + large + " ns");
    }

    private static String hostile(String unit, int size) {
        return unit.repeat(size / unit.length()) + "\"";
    }

    private static long bestDuration(String content) {
        long best = Long.MAX_VALUE;
        for (int round = 0; round < 2; round++) {
            long start = System.nanoTime();
            assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
                try {
                    SensitiveContentRedactor.redact(content);
                } catch (OversizedSecretException refused) {
                    // Le refus d'un contenu hostile est aussi un résultat borné.
                    assertFalse(refused.getMessage().isEmpty());
                }
            });
            best = Math.min(best, System.nanoTime() - start);
        }
        return best;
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
