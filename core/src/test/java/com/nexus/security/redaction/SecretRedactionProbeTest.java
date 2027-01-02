package com.nexus.security.redaction;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Sonde versionnée : les cas de l'audit du 2026-10-17 (AUD-SEC-01 de cet audit), les 34 cas de l'audit
 * du 16/11/2026 (AUD-SEC-01 à AUD-SEC-05, un cas par forme listée), ceux d'AUD-SEC-15 à AUD-SEC-17 et
 * ceux des formats de configuration, de déploiement et de script. Les 19 formats
 * retenus sont redigés, les formats déjà couverts le restent, les identifiants ordinaires sont
 * intacts, et les formats hors périmètre de {@code docs/developer/secret-redaction.md} sont épinglés
 * comme limite connue.
 */
class SecretRedactionProbeTest {

    private static final String REDACTED = "[REDACTED]";

    enum Expectation { REDACTED, INTACT, KNOWN_LIMIT }

    record Probe(String name, String input, String secret, Expectation expectation, boolean auditFormat,
            boolean sprintThreeForm) {
        @Override
        public String toString() {
            return name;
        }
    }

    static Stream<Probe> probes() {
        return PROBES.stream();
    }

    private static final List<Probe> PROBES = List.of(
            // Les 19 formats retenus par AUD-SEC-01.
            format("en-tête Authorization Bearer", "Authorization: Bearer abcDEF0123456789ghiJKL0123", "abcDEF0123456789ghiJKL0123"),
            format("assignation token=", "token=tok0123456789secretvalue", "tok0123456789secretvalue"),
            format("clé JSON token", "{\"token\": \"json-token-secret-0123\"}", "json-token-secret-0123"),
            format("clé YAML private_key", "private_key: pk-yaml-secret-0123456", "pk-yaml-secret-0123456"),
            format("assignation pwd=", "pwd=pwd-secret-value-0123", "pwd-secret-value-0123"),
            format("clé credentials", "credentials: cred-secret-value-0123", "cred-secret-value-0123"),
            format("champ secretKey", "String secretKey = \"camel-secret-value-0123\";", "camel-secret-value-0123"),
            format("assignation access_key=", "access_key=access-secret-value-0123", "access-secret-value-0123"),
            format("assignation auth=", "auth=auth-secret-value-0123", "auth-secret-value-0123"),
            format("option --password", "mysql --password hunter2-cli-secret-0123 --user app", "hunter2-cli-secret-0123"),
            format("balise XML password", "<password>xml-secret-value-0123</password>", "xml-secret-value-0123"),
            format("jeton sk-proj-", "key = '%s'", synthetic("sk-", "proj-", "abcdefghijklmnopqrstuvwxyz012345")),
            format("jeton Stripe sk_live_", "stripe(%s)", synthetic("sk_", "live_", "abcdefghijklmnopqrstuvwx")),
            format("jeton Slack xoxb-", "slack %s", synthetic("xox", "b-", "123456789012-123456789012-abcdefghijklmnopqrstuvwx")),
            format("clé Google AIza", "maps %s", synthetic("AI", "za", "SyA1bcdefghijklmnopqrstuvwxyz123456")),
            format("jeton GitLab glpat-", "gitlab %s", synthetic("gl", "pat-", "abcdefghijklmnopqrst")),
            format("jeton npm_", "npm %s", synthetic("np", "m_", "abcdefghijklmnopqrstuvwxyz0123456789")),
            format("jeton dans une URL", "git clone https://%s@github.com/org/repo", "ghtoken0123456789abcdefgh"),
            format("bloc PGP PRIVATE KEY BLOCK",
                    privateKeyBlock("PGP PRIVATE KEY BLOCK", "%s"), "lQOYBGPGPsecretbody0123"),
            // Formats déjà couverts avant AUD-SEC-01.
            covered("jeton GitHub ghp_", "%s", synthetic("gh", "p_", "abcdefghijklmnopqrstuvwxyz0123456789")),
            covered("jeton github_pat_", "%s", synthetic("github", "_pat_", "abcdefghijklmnopqrstuv_0123456789")),
            covered("clé AWS AKIA", "aws %s", synthetic("AK", "IA", "ABCDEFGHIJKLMNOP")),
            covered("JWT", "jwt %s", synthetic("eyJ", "hbGciOiJIUzI1NiJ9.", "eyJzdWIiOiIxMjM0NTY3ODkwIn0.abcdefghijklmnop")),
            covered("assignation password", "password = \"%s\"", "covered-password-0123"),
            covered("clé api_key", "api_key: %s", "covered-api-key-0123"),
            covered("assignation client_secret", "client_secret=%s", "covered-client-secret-0123"),
            covered("bloc RSA PRIVATE KEY", privateKeyBlock("RSA PRIVATE KEY", "%s"), "MIIcoveredrsabody0123"),
            covered("identifiants user:pass dans une URI", "postgres://app:%s@db/app", "covered-uri-pass-0123"),
            // Cas négatifs : aucune valeur assignée, rien à masquer.
            intact("identifiant tokenizer", "Tokenizer tokenizer = new Tokenizer();"),
            intact("clé author", "author: \"Jane Doe\""),
            intact("appel auth()", "if (auth()) { return; }"),
            intact("prose sur les jetons", "the token budget is 2000 tokens per request"),
            intact("clé max_tokens", "max_tokens = 4096"),
            // Hors périmètre (docs/developer/secret-redaction.md) : limite connue épinglée.
            knownLimit("valeur sur la ligne suivante", "\"password\":\n  \"next-line-secret-0123\"", "next-line-secret-0123"),
            knownLimit("clé séparée de sa valeur par un blanc", "password hunter2probe0123", "hunter2probe0123"),
            knownLimit("pluriel isolé tokens", "tokens = FAKEprobetok0053", "FAKEprobetok0053"),
            knownLimit("pluriel isolé secrets", "secrets: FAKEprobesec0054", "FAKEprobesec0054"),
            knownLimit("nom générique APP_KEY", "APP_KEY=FAKEprobeapp0055", "FAKEprobeapp0055"),
            knownLimit("nom générique OPENAI_KEY", "OPENAI_KEY=FAKEprobeoai0056", "FAKEprobeoai0056"),
            knownLimit("liste YAML sur la ligne suivante", "passwords:\n  - FAKEprobelst0057", "FAKEprobelst0057"),
            knownLimit("nom de paire de 255 caractères",
                    "{\"name\": \"" + "a".repeat(246) + "_password\", \"value\": \"FAKEprobenam0058\"}",
                    "FAKEprobenam0058"),
            knownLimit("scalaire à trois propriétés de nœud",
                    "password: !a !b !c |\n  FAKEprobenod0059", "FAKEprobenod0059"),
            knownLimit("webhook Teams",
                    "https://x.webhook.office.com/webhookb2/FAKEprobetms0060", "FAKEprobetms0060"),
            knownLimit("préfixe de littéral de trois lettres",
                    "password = rbf\"\"\"\nFAKEprobepre0061\n\"\"\"", "FAKEprobepre0061"),
            knownLimit("option courte sshpass -p", "sshpass -p FAKEprobessh0052 ssh app@hote", "FAKEprobessh0052"),
            // Audit du 16/11/2026, AUD-SEC-01 : clé en tête d'une chaîne citée.
            audit("chaîne C# password=", "String cs = \"password=%s;user=sa\";", "FAKEprobepass0001"),
            audit("docker run -e POSTGRES_PASSWORD", "docker run -e \"POSTGRES_PASSWORD=%s\" postgres", "FAKEprobepass0002"),
            audit("liste YAML POSTGRES_PASSWORD", "- \"POSTGRES_PASSWORD=%s\"", "FAKEprobepass0003"),
            audit("en-tête curl Authorization token", "curl -H \"Authorization: token %s\"", "FAKEprobetok0004"),
            audit("chaîne Java secret:", "String s = \"secret: %s\";", "FAKEprobesec0005"),
            audit("tableau env TOKEN", "env: [\"TOKEN=%s\"]", "FAKEprobetok0006"),
            // AUD-SEC-02 : clés camelCase, indices, appels, SQL, constructeur et clés sans séparateur.
            audit("champ camelCase dbPassword", "String dbPassword = \"%s\";", "FAKEprobedb0007"),
            audit("champ camelCase jwtSecret", "private String jwtSecret = \"%s\";", "FAKEprobejwt0008"),
            audit("champ camelCase keystorePassword", "String keystorePassword = \"%s\";", "FAKEprobeks0009"),
            audit("champ camelCase myApiKey", "String myApiKey = \"%s\";", "FAKEprobeapi0010"),
            audit("champ camelCase awsSecretAccessKey", "awsSecretAccessKey = \"%s\"", "FAKEprobeaws0011"),
            audit("indice os.environ DB_PASSWORD", "os.environ[\"DB_PASSWORD\"] = \"%s\"", "FAKEprobeenv0012"),
            audit("indice config password", "config[\"password\"] = \"%s\"", "FAKEprobecfg0013"),
            audit("appel props.put password", "props.put(\"password\", \"%s\")", "FAKEprobeput0014"),
            audit("appel System.setProperty keyStorePassword",
                    "System.setProperty(\"javax.net.ssl.keyStorePassword\", \"%s\")", "FAKEprobeprop0015"),
            audit("appel setenv API_TOKEN", "setenv(\"API_TOKEN\", \"%s\", 1)", "FAKEprobeenv0016"),
            audit("SQL IDENTIFIED BY", "CREATE USER app IDENTIFIED BY '%s'", "FAKEprobesql0017"),
            audit("SQL WITH PASSWORD", "ALTER ROLE app WITH PASSWORD '%s'", "FAKEprobesql0018"),
            audit("constructeur PasswordAuthentication",
                    "new PasswordAuthentication(\"user\", \"%s\".toCharArray())", "FAKEprobepa0019"),
            audit("variable PGPASSWORD", "PGPASSWORD=%s", "FAKEprobepg0020"),
            audit("variable DB_PASS", "DB_PASS=%s", "FAKEprobepass0021"),
            // AUD-SEC-03 : triple quote, concaténation, tuple.
            audit("valeur triple-quotée", "password = \"\"\"%s\"\"\"", "FAKEprobetriple0023"),
            audit("littéraux concaténés", "password = \"abc\" + \"%s\";", "FAKEprobeconcat0024"),
            audit("tuple auth=", "requests.get(url, auth=('user', '%s'))", "FAKEprobetuple0025"),
            // AUD-SEC-04 : mot de passe d'URL.
            audit("URL avec @ dans le mot de passe", "https://admin:p@ss%s@db.example.com/", "FAKEprobeurl0026"),
            audit("URL à mot de passe de 2 caractères", "https://u:ab@host/", "ab"),
            // AUD-SEC-05 : chaînes de connexion, jetons, webhook, clé PuTTY.
            audit("chaîne Azure AccountKey", "DefaultEndpointsProtocol=https;AccountName=acct;AccountKey=%s;EndpointSuffix=core.windows.net",
                    "FAKEprobekey0028=="),
            audit("chaîne Azure SharedAccessKey",
                    "Endpoint=sb://ns.servicebus.windows.net/;SharedAccessKeyName=root;SharedAccessKey=%s", "FAKEprobesak0029="),
            audit("jeton Hugging Face hf_", "token %s", synthetic("h", "f_", "abcdefghijklmnopqrstuvwxyz01234567")),
            audit("jeton SendGrid SG.", "sendgrid %s",
                    synthetic("S", "G.", "abcdefghijklmnopqrstuv" + "." + "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG")),
            audit("URL de webhook Slack", "url = \"%s\"",
                    synthetic("https://hooks.slack", ".com/services/", "TFAKE0001/BFAKE0001/FAKEprobehook0032")),
            audit("jeton Google ya29.", "bearer %s", synthetic("ya", "29.", "a0AfprobeFAKEabcdefghijklmnopqrstuvwxyz0123456789")),
            audit("clé PuTTY Private-Lines", puttyBlock(), "FAKEputtyProbeBody0034"),
            // AUD-SEC-15 : suite d'une concaténation et arguments d'un appel (v13).
            covered("littéral derrière un opérande", "password = \"abc\" + sep + \"%s\";", "FAKEprobechain0035"),
            covered("littéral sur la ligne suivante", "password = \"abc\" +\n        \"%s\";", "FAKEprobechain0036"),
            covered("+ en tête de la ligne suivante", "password = \"abc\"\n        + \"%s\";", "FAKEprobechain0037"),
            covered("clé en tête de chaîne concaténée", "String cs = \"password=abc\" + \"%s\";", "FAKEprobechain0038"),
            covered("appel HTTPBasicAuth", "auth=HTTPBasicAuth('user', '%s')", "FAKEprobecall0039"),
            // AUD-SEC-16 : URL sans utilisateur (v13).
            covered("URL Redis sans utilisateur", "redis://:%s@host:6379/0", "FAKEprobeurl0040"),
            // AUD-SEC-17 : formes SQL et d'appel voisines (v13).
            covered("SQL SET PASSWORD FOR", "SET PASSWORD FOR 'u'@'%' = '%s';", "FAKEprobesql0041"),
            covered("SQL SET PASSWORD FOR dans une chaîne", "stmt.execute(\"SET PASSWORD FOR 'u'@'%' = '%s'\");", "FAKEprobesql0049"),
            covered("SQL chaîne E''", "ALTER ROLE app WITH PASSWORD E'%s';", "FAKEprobesql0042"),
            covered("put à clé constante", "props.put(PASSWORD_KEY, \"%s\");", "FAKEprobecall0043"),
            covered("put à constante qualifiée", "props.put(Constants.DB_PASSWORD, \"%s\");", "FAKEprobecall0044"),
            covered("putIfAbsent", "props.putIfAbsent(\"password\", \"%s\");", "FAKEprobecall0045"),
            covered("Map.entry", "Map.entry(\"password\", \"%s\")", "FAKEprobecall0046"),
            covered("infixe Kotlin to", "mapOf(\"password\" to \"%s\")", "FAKEprobecall0047"),
            covered("put sur deux lignes", "props.put(\"password\",\n        \"%s\");", "FAKEprobecall0048"),
            covered("diff, ligne supprimée", "-token = \"%s\"", "FAKEprobediff0050"),
            covered("diff, ligne ajoutée", "-  \"password\": \"old\"\n+  \"password\": \"%s\"", "FAKEprobediff0051"),
            intact("put à constante ordinaire", "props.put(TIMEOUT_KEY, \"30\");"),
            intact("infixe to ordinaire", "mapOf(\"timeout\" to \"30\")"),
            intact("concaténation ordinaire", "label = \"abc\" + sep +\n        \"def\";"),
            // Paire nom et valeur (v14).
            configuration("paire YAML env", "  - name: DB_PASSWORD\n    value: %s", "FAKEprobepair0053"),
            configuration("paire JSON sur une ligne", "{\"name\": \"DB_PASSWORD\", \"value\": \"%s\"}", "FAKEprobepair0054"),
            configuration("paire JSON sur deux lignes",
                    "{\n  \"name\": \"DB_PASSWORD\",\n  \"value\": \"%s\"\n}", "FAKEprobepair0055"),
            configuration("attributs XML name et value", "<property name=\"password\" value=\"%s\"/>", "FAKEprobepair0056"),
            configuration("attributs XML value et name", "<property value=\"%s\" name=\"password\"/>", "FAKEprobepair0057"),
            configuration("attributs XML key et value", "<add key=\"DbPassword\" value=\"%s\" />", "FAKEprobepair0058"),
            intact("paire YAML ordinaire", "  - name: LOG_LEVEL\n    value: debug"),
            intact("paire JSON ordinaire", "{\"name\": \"LOG_LEVEL\", \"value\": \"debug\"}"),
            intact("attributs XML ordinaires", "<property name=\"timeout\" value=\"30\"/>"),
            intact("référence valueFrom", "  - name: DB_PASSWORD\n    valueFrom:\n      fieldRef: app"),
            intact("valeur d'une autre entrée de liste", "  - name: DB_PASSWORD\n  - name: LOG_LEVEL\n    value: debug"),
            // Valeur sur plusieurs lignes (v14).
            configuration("scalaire YAML de bloc", "password: |\n  %s\n", "yaml-block-secret-0123"),
            configuration("scalaire YAML replié", "db:\n  password: >-\n\n    ligne\n    %s\nvisible: oui", "FAKEprobebloc0059"),
            configuration("heredoc Terraform", "db_password = <<EOF\n%s\nEOF\nregion = \"eu\"", "FAKEprobeheredoc0060"),
            configuration("heredoc Terraform indenté", "db_password = <<-EOF\n    %s\n    EOF\n", "FAKEprobeheredoc0061"),
            configuration("continuation de propriétés", "db.password=\\\n  %s\n", "FAKEprobecont0062"),
            configuration("triple quote sur plusieurs lignes",
                    "password = \"\"\"\n%s\"\"\"\nregion = \"eu\"", "FAKEprobetriple0063"),
            intact("scalaire YAML de bloc ordinaire", "script: |\n  echo bonjour\n"),
            intact("heredoc ordinaire", "description = <<EOF\ntexte\nEOF\n"),
            intact("continuation ordinaire", "db.hosts=\\\n  hote1\n"),
            // Déclarations de déploiement (v14).
            configuration("instruction ENV", "ENV DB_PASSWORD %s", "FAKEprobeenv0064"),
            configuration("instruction ARG", "ARG DB_PASSWORD %s", "FAKEprobearg0065"),
            configuration("directive #define", "#define DB_PASSWORD \"%s\"", "FAKEprobedefine0066"),
            configuration("affectation ?=", "DB_PASSWORD ?= %s", "FAKEprobemake0067"),
            configuration("valeur par défaut Terraform",
                    "variable \"db_password\" {\n  type = string\n  default = \"%s\"\n}", "FAKEprobevar0068"),
            intact("instruction ENV ordinaire", "ENV PATH /opt/bin"),
            intact("directive #define ordinaire", "#define BUFFER_SIZE 64"),
            intact("affectation ?= ordinaire", "CC ?= gcc"),
            intact("variable Terraform ordinaire", "variable \"region\" {\n  default = \"eu\"\n}"),
            // Commandes reconnues (v14).
            configuration("curl -u", "curl -u admin:%s https://exemple.test", "FAKEprobecurl0069"),
            configuration("curl --user", "curl -s --user \"admin:%s\" https://exemple.test", "FAKEprobecurl0070"),
            configuration("ConvertTo-SecureString", "ConvertTo-SecureString \"%s\" -AsPlainText", "FAKEprobeps0071"),
            intact("curl -u à variable", "curl -u \"$USER\" https://exemple.test"),
            intact("ConvertTo-SecureString à variable", "ConvertTo-SecureString $value -AsPlainText"));

    @Test
    void probeCountsItsCasesIncludingTheNineteenAuditFormats() {
        assertEquals(132, PROBES.size());
        assertEquals(19, PROBES.stream().filter(Probe::auditFormat).count());
        // Trois limites connues : valeur sur la ligne suivante, clé séparée par un blanc, option courte -p.
        // Les formes PasswordAuthentication, PGPASSWORD et DB_PASS sont des règles : aucune limite en plus.
        assertEquals(12, PROBES.stream().filter(probe -> probe.expectation() == Expectation.KNOWN_LIMIT).count());
        // Un cas par forme des constats AUD-SEC-01 à AUD-SEC-05 de l'audit du 16/11/2026 : 34 cas, dont
        // password hunter2 (limite connue) ; les 33 autres sont des cas redigés qui portent leur marqueur.
        assertEquals(34, PROBES.stream().filter(Probe::sprintThreeForm).count());
        assertEquals(33, PROBES.stream().filter(Probe::sprintThreeForm)
                .filter(probe -> probe.expectation() == Expectation.REDACTED).count());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("probes")
    void redactsInScopeFormatsAndLeavesOrdinaryCodeIntact(Probe probe) {
        String redacted = SensitiveContentRedactor.redact(probe.input());
        switch (probe.expectation()) {
            case REDACTED -> {
                assertFalse(redacted.contains(probe.secret()), redacted);
                assertTrue(redacted.contains(REDACTED), redacted);
                assertEquals(probe.input().chars().filter(c -> c == '\n').count(),
                        redacted.chars().filter(c -> c == '\n').count(), "séparateurs de lignes préservés");
            }
            case INTACT -> assertEquals(probe.input(), redacted);
            case KNOWN_LIMIT -> assertTrue(redacted.contains(probe.secret()),
                    "limite connue documentée : si ce format est désormais redigé, mettre à jour la sonde et secret-redaction.md");
        }
    }

    /**
     * Le format {@code sk-} de la sonde reste couvert à sa borne : corps de 255 caractères masqué,
     * de 256 refusé. Hors de la liste des 35 cas, qui échantillonne des longueurs nominales.
     */
    @Test
    void skTokenFormatIsRedactedAtItsBoundAndRefusedAboveIt() {
        String atBound = synthetic("sk-", "proj-", "a".repeat(255));
        String redacted = SensitiveContentRedactor.redact("key = '" + atBound + "'");
        assertEquals("key = '" + REDACTED + "'", redacted);
        String aboveBound = synthetic("sk-", "", "a".repeat(256));
        org.junit.jupiter.api.Assertions.assertThrows(OversizedSecretException.class,
                () -> SensitiveContentRedactor.redact("key = '" + aboveBound + "'"));
    }

    /** {@code template} contient la valeur en clair ou le marqueur {@code %s} qui la reçoit. */
    private static Probe format(String name, String template, String secret) {
        return new Probe(name, template.replace("%s", secret), secret, Expectation.REDACTED, true, false);
    }

    private static Probe covered(String name, String template, String secret) {
        return new Probe(name, template.replace("%s", secret), secret, Expectation.REDACTED, false, false);
    }

    /** Forme listée par l'audit du 16/11/2026 (AUD-SEC-01 à AUD-SEC-05) : redigée dès v12. */
    private static Probe audit(String name, String template, String secret) {
        return new Probe(name, template.replace("%s", secret), secret, Expectation.REDACTED, false, true);
    }

    /** Forme de fichier de configuration, de déploiement ou de script : redigée dès v14. */
    private static Probe configuration(String name, String template, String secret) {
        return covered(name, template, secret);
    }

    private static String puttyBlock() {
        return String.join("\n", "PuTTY-User-Key-File-3: ssh-rsa", "Encryption: none", "Comment: fixture",
                "Public-Lines: 1", "AAAAB3NzaC1yc2E", "Private-Lines: 1", "%s", "Private-MAC: 00");
    }

    /**
     * Valeur synthétique assemblée à l'exécution : le source ne contient aucun littéral au format
     * d'un vrai jeton, que les scanners de secrets du dépôt et de l'hébergeur prendraient pour une fuite.
     */
    private static String synthetic(String prefix, String marker, String body) {
        return prefix + marker + body;
    }

    private static String privateKeyBlock(String type, String body) {
        String dashes = "-".repeat(5);
        return dashes + "BEGIN " + type + dashes + "\n" + body + "\n" + dashes + "END " + type + dashes;
    }

    private static Probe intact(String name, String input) {
        return new Probe(name, input, null, Expectation.INTACT, false, false);
    }

    private static Probe knownLimit(String name, String input, String secret) {
        return new Probe(name, input, secret, Expectation.KNOWN_LIMIT, false, input.startsWith("password hunter2"));
    }
}
