package com.nexus.scan.rules;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Une entrée par motif sensible, en casse mixte et en chemin imbriqué, et les voisins qui restent indexés. */
class SensitiveFilesTest {

    @TempDir
    Path temporaryDirectory;

    private Path root;

    @BeforeEach
    void createProject() throws Exception {
        root = Files.createDirectory(temporaryDirectory.resolve("project")).toRealPath();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            ".env", ".envrc", ".npmrc", ".pypirc", ".netrc", "_netrc", ".authinfo", ".git-credentials", ".cvspass",
            ".dockercfg", ".dockerconfigjson", ".msmtprc", ".fetchmailrc", ".erlang.cookie", "rclone.conf",
            ".rclone.conf", ".passwd-s3fs", "passwd-s3fs", "sitemanager.xml", "recentservers.xml", "filezilla.xml",
            "settings-security.xml", "id_rsa", "id_dsa", "id_ecdsa", "id_ecdsa_sk", "id_ed25519", "id_ed25519_sk",
            "privatekey", "presharedkey", "encrypted_data_bag_secret", ".pgpass", "pgpass.conf", ".my.cnf",
            ".htpasswd", "htpasswd", ".htdigest", "shadow", "gshadow", "chap-secrets", "pap-secrets",
            "ipsec.secrets", "wpa_supplicant.conf", "password.txt", "db_password.txt", ".vault_pass", ".vault-pass",
            ".vault_password", ".vault_pass.txt", "vault_pass.txt", ".vault-token", "kubeconfig", "kubeconfig.yaml",
            "kubeconfig.yml", "k3s.yaml", "credentials", "credentials.json", "credentials.toml", "credentials.yml",
            "credentials.yaml", "credentials.xml", "credentials.properties", "credentials.ini", "credentials.csv",
            "credentials.tfrc.json", "rootkey.csv", "secrets.json", "secrets.yml", "secrets.yaml", "secrets.toml",
            "secrets.properties", "secrets.ini", "application-secrets.properties", "application-secrets.yml",
            "application-secrets.yaml",
            "a.pem", "a.key", "a.p8", "a.p12", "a.pfx", "a.pkcs12", "a.jks", "a.jceks", "a.bks", "a.keystore",
            "a.keytab", "a.kdbx", "a.1pif", "a.ppk", "a.private", "a.tfstate", "a.tfvars", "a.tfvars.json",
            "prod.env", "a.token", "a.htpasswd", "a.kubeconfig", "a.ovpn", "a.nmconnection", "a.publishsettings",
            "user_credentials.csv", "user_accesskeys.csv",
            ".env.production", ".env~", ".env-prod", ".env_prod", "wp-config.php", "wp-config.php.bak",
            "wp-config.php~", "terraform.tfstate.backup", "terraform.tfstate.1700000000.backup",
            ".docker/config.json", "secrets/api_token", "secrets/db.txt", "secrets/prod/api_token",
            "secrets/.token-value"})
    void excludesTheFileAtAnyDepthAndInAnyCase(String path) throws Exception {
        ProjectIgnoreMatcher matcher = new ProjectIgnoreMatcher(root);

        assertTrue(matcher.isIgnored(root.resolve(path), false));
        assertTrue(matcher.isIgnored(root.resolve("Deploy/Nested").resolve(mixedCase(path)), false));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "config.json", "docker/config.json", ".docker/nested/config.json", ".docker/config.json.md",
            "wp-config-sample.php", "auth.json", "secrets/Vault.java", "secrets/vault.yaml", "secrets.md",
            "src/shadow.css", "src/shadow.c", "environment.ts", "env", "tfstate.md", "token.java", "credentials.java",
            "mes-secrets/lisezmoi.txt", "secrets", "id_rsa.pub"})
    void keepsNeighbouringFiles(String path) throws Exception {
        assertFalse(new ProjectIgnoreMatcher(root).isIgnored(root.resolve(path), false));
    }

    @Test
    void aDirectoryNamedLikeASensitiveFileIsTraversed() throws Exception {
        ProjectIgnoreMatcher matcher = new ProjectIgnoreMatcher(root);

        assertFalse(matcher.isIgnored(root.resolve("credentials"), true));
        assertFalse(matcher.isIgnored(root.resolve("credentials/Store.java"), false));
        assertFalse(matcher.isIgnored(root.resolve("secrets"), true));
    }

    @Test
    void noNegationReincludesASensitiveFile() throws Exception {
        String negations = "!*.tfvars\n!id_ecdsa\n!.docker/config.json\n!secrets/api_token\n";
        Files.writeString(root.resolve(".nexusignore"), negations);
        Files.writeString(root.resolve(".gitignore"), negations);
        ProjectIgnoreMatcher matcher = new ProjectIgnoreMatcher(root);

        assertTrue(matcher.isIgnored(root.resolve("prod.tfvars"), false));
        assertTrue(matcher.isIgnored(root.resolve("id_ecdsa"), false));
        assertTrue(matcher.isIgnored(root.resolve(".docker/config.json"), false));
        assertTrue(matcher.isIgnored(root.resolve("secrets/api_token"), false));
    }

    private static String mixedCase(String path) {
        StringBuilder mixed = new StringBuilder(path.length());
        for (int index = 0; index < path.length(); index++) {
            String letter = path.substring(index, index + 1);
            mixed.append(index % 2 == 0 ? letter.toUpperCase(Locale.ROOT) : letter);
        }
        return mixed.toString();
    }
}
