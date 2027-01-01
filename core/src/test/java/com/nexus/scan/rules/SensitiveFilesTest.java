package com.nexus.scan.rules;

import com.nexus.index.FileCategory;
import com.nexus.index.SourceLanguage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.stream.Stream;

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
            "secrets/.token-value", "secrets/db.password", "secrets/db.secret", "secrets/db.token", "secrets/db.pass",
            ".bash_history", ".zsh_history", ".sh_history", ".psql_history", ".mysql_history", ".python_history",
            ".s3cfg", ".boto", ".terraformrc", "terraform.rc", ".mylogin.cnf",
            "application_default_credentials.json", "service-account.json", "local.settings.json", "key.properties",
            "backup.agekey", ".azure/accessTokens.json", ".azure/azureProfile.json", ".azure/msal_token_cache.json", ".azure/service_principal_entries.bin",
            ".azure/cli/versionCheck.cache", ".azure/AzureRmContext.json", ".azure/AzureRmContextSettings.json",
            ".azure/TokenCache.dat", ".azure/config", ".config/gcloud/credentials.db",
            ".config/gh/hosts.yml", "prod.env.local", "prod.env.production", "prod.env.json", "prod.env.sh",
            ".env.ts", ".env.d.ts", ".env.example.md", "kubeconfig-acme", "secrets-eu-prod", "credentials_store",
            "credentials.schema.yaml", "credentials-prod.json", "credentials_old.csv", "secrets-prod",
            "secrets.prod.yaml", "kubeconfig-staging", "kubeconfig.prod.conf", "credentials.txt",
            "terraform.tfstate.lock.info", "server.key.old", "#.env#", ".id_rsa.swp", "shadow-",
            "credentials.json.2024-01-31",
            "password", "passwords", "pwd", "token", "tokens", "password.csv", "passwords.txt", "passwords.csv",
            "pwd.txt", "pwd.csv", "token.txt", "token.csv", "tokens.txt", "tokens.csv", "passwords.json",
            "passwords.yml", "passwords.yaml", "passwords.toml", "passwords.ini", "passwords.properties",
            "passwords.xml", "passwords.conf", "secret.json", "secret.yaml", "secret.txt", "secret.csv",
            "client_secret.json", "client_secret_12.apps.json", "gcp-credentials.json", "my_credentials.json",
            "passwords (1).txt", "passwords.txt.bak",
            ".rediscli_history", "fish_history", ".sqlite_history", ".node_repl_history", ".irb_history"})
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
            "mes-secrets/lisezmoi.txt", "secrets", "id_rsa.pub", "build-1.sh", "Environment.java",
            "secrets/SecretService.java", "secrets/SecretService.java.bak", "secrets-rotation.md", "credentials.go",
            "credentials-store.ts", "kubeconfig_test.go", "notes.bak", "config/gcloud/readme.py", "src/hosts.yml",
            ".yarnrc.yml", "NuGet.Config", "pip.conf", "history.sh", "#notes#", "-", "~",
            "src/config.env.ts", "vite.env.d.ts", "src/Test.env.java", "docs/process.env.md",
            ".azure/pipelines/build.yml", ".azure/README.md", ".azure/cli/state.py", "credentials-store",
            "secrets-rotation", "credentials.schema.json", "secrets-prod.schema.json", "notes - Copie.md", "Copie de notes.md", "copy of", ".azure/config.md", "plan (1).json",
            "tokens.json", "tokens.css", "Token.java", "passwords.md", "password-policy.txt", "secret.md",
            "external-secret.yaml", "use-credentials.ts", "my-credentials.schema.json", "pwd.sh", "token.json",
            "password.md", "client_secret.md", "history.fish", "docs/history.md"})
    void keepsNeighbouringFiles(String path) throws Exception {
        assertFalse(new ProjectIgnoreMatcher(root).isIgnored(root.resolve(path), false));
    }

    @ParameterizedTest
    @MethodSource("copies")
    void excludesTheCopiesOfASensitiveFile(String path) throws Exception {
        assertTrue(new ProjectIgnoreMatcher(root).isIgnored(root.resolve(path), false));
    }

    static Stream<String> copies() {
        return Stream.of(
                        ".pgpass", ".netrc", ".htpasswd", "id_rsa", "server.key", "credentials.json", "prod.tfvars",
                        "prod.env", "shadow", ".docker/config.json", ".config/gh/hosts.yml", "secrets/db.password",
                        "secrets/db.txt", "secrets/api_token", "secrets-prod.yaml", "wp-config.php", ".env")
                .flatMap(path -> Stream.of(
                                "~", "-", ".bak", ".backup", ".old", ".orig", ".save", ".swp", ".tmp", ".copy",
                                ".disabled", ".1", "-2", "_20240131", ".2024-01-31", ".20240131T235959Z",
                                ".bak.old~", ".1.bak", "_bak", "-old", ".bak2", " old", ".sav", ".original", ".rpmsave",
                                ".rpmnew", ".dpkg-old", ".dpkg-dist", ".swo", " - Copie", " - Copy", " copy", " copy 2", " (3)",
                                " - Copie (2)")
                        .map(suffix -> path + suffix));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "credentials (1).json", "credentials - Copie.json", "credentials - Copy (2).json", "credentials_bak.json",
            "local.settings - Copie.json", "server (1).key", ".id_rsa.swo", "db_password copy.txt",
            "Copie de credentials.json", "copy of .pgpass", "Copie (2) de id_rsa", "Copy (3) of prod.tfvars"})
    void aCopyMarkIsAlsoRemovedAtTheStartAndBeforeTheExtension(String path) throws Exception {
        assertTrue(new ProjectIgnoreMatcher(root).isIgnored(root.resolve(path), false));
    }

    @Test
    void theClosedListOfCodeExtensionsAgreesWithTheLanguages() {
        for (String extension : SensitiveFiles.CODE_EXTENSIONS) {
            FileCategory category = SourceLanguage.detect(Path.of("a" + extension), "").category();
            assertTrue(category == FileCategory.SOURCE || category == FileCategory.DOCUMENTATION, extension);
        }
    }

    @Test
    void anEditorAutosaveIsACopy() throws Exception {
        assertTrue(new ProjectIgnoreMatcher(root).isIgnored(root.resolve("conf/#credentials.json#"), false));
    }

    @Test
    void copyMarksAreRemovedUpToTheirBound() throws Exception {
        ProjectIgnoreMatcher matcher = new ProjectIgnoreMatcher(root);

        assertTrue(matcher.isIgnored(root.resolve("id_rsa" + ".bak".repeat(SensitiveFiles.MAX_COPY_MARKS)), false));
        assertFalse(matcher.isIgnored(
                root.resolve("id_rsa" + ".bak".repeat(SensitiveFiles.MAX_COPY_MARKS + 1)), false));
    }

    @Test
    void aFileNamedOutsideTheTraversalFollowsTheRulesOfItsDirectories() throws Exception {
        Files.createDirectories(root.resolve("app/config"));
        Files.writeString(root.resolve("app/.nexusignore"), "config/*.local\n");
        Files.writeString(root.resolve(".gitignore"), "vendor/\n");
        ProjectIgnoreMatcher matcher = new ProjectIgnoreMatcher(root);

        assertTrue(matcher.isFileIgnored(Path.of("app/config/db.local")));
        assertTrue(matcher.isFileIgnored(Path.of("vendor/gone/Lib.java")), "répertoire exclu et disparu");
        assertTrue(matcher.isFileIgnored(Path.of("deploy/.pgpass")), "répertoire disparu");
        assertFalse(matcher.isFileIgnored(Path.of("app/config/App.java")));
        assertFalse(matcher.isFileIgnored(Path.of("gone/App.java")));
        assertFalse(matcher.isFileIgnored(Path.of("App.java")));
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
