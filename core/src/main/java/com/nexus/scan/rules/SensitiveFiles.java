package com.nexus.scan.rules;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Fichiers porteurs de secrets, reconnus par leur chemin seul et jamais ouverts (BE-0096).
 *
 * <p>Les entrées sont en minuscules : le nom du fichier est mis en minuscules avant comparaison. Aucune
 * règle de {@code .gitignore} ou de {@code .nexusignore} ne réinclut un de ces fichiers.</p>
 */
final class SensitiveFiles {

    private static final Set<String> NAMES = Set.of(
            // Variables d'environnement et comptes de registres ou de services
            ".env", ".envrc", ".npmrc", ".pypirc", ".netrc", "_netrc", ".authinfo", ".git-credentials",
            ".cvspass", ".dockercfg", ".dockerconfigjson", ".msmtprc", ".fetchmailrc", ".erlang.cookie",
            "rclone.conf", ".rclone.conf", ".passwd-s3fs", "passwd-s3fs", "sitemanager.xml",
            "recentservers.xml", "filezilla.xml", "settings-security.xml",
            // Clés privées
            "id_rsa", "id_dsa", "id_ecdsa", "id_ecdsa_sk", "id_ed25519", "id_ed25519_sk",
            "privatekey", "presharedkey", "encrypted_data_bag_secret",
            // Bases de données et mots de passe système
            ".pgpass", "pgpass.conf", ".my.cnf", ".htpasswd", "htpasswd", ".htdigest", "shadow", "gshadow",
            "chap-secrets", "pap-secrets", "ipsec.secrets", "wpa_supplicant.conf",
            "password.txt", "db_password.txt",
            // Coffres et orchestrateurs
            ".vault_pass", ".vault-pass", ".vault_password", ".vault_pass.txt", "vault_pass.txt", ".vault-token",
            "kubeconfig", "kubeconfig.yaml", "kubeconfig.yml", "k3s.yaml",
            // Fichiers nommés d'après leur contenu
            "credentials", "credentials.json", "credentials.toml", "credentials.yml", "credentials.yaml",
            "credentials.xml", "credentials.properties", "credentials.ini", "credentials.csv",
            "credentials.tfrc.json", "rootkey.csv",
            "secrets.json", "secrets.yml", "secrets.yaml", "secrets.toml", "secrets.properties", "secrets.ini",
            "application-secrets.properties", "application-secrets.yml", "application-secrets.yaml");

    private static final List<String> SUFFIXES = List.of(
            // Clés et coffres
            ".pem", ".key", ".p8", ".p12", ".pfx", ".pkcs12", ".jks", ".jceks", ".bks", ".keystore",
            ".keytab", ".kdbx", ".1pif", ".ppk", ".private",
            // État et variables Terraform
            ".tfstate", ".tfvars", ".tfvars.json",
            // Connexions, jetons et comptes exportés
            ".env", ".token", ".htpasswd", ".kubeconfig", ".ovpn", ".nmconnection", ".publishsettings",
            "_credentials.csv", "_accesskeys.csv");

    /** Début de nom : le fichier et ses variantes accolées ({@code .env.local}, {@code wp-config.php.bak}). */
    private static final List<String> PREFIXES = List.of(".env.", ".env~", ".env-", ".env_", "wp-config.php");

    /** État Terraform sauvegardé : {@code terraform.tfstate.backup}, {@code terraform.tfstate.1700000000.backup}. */
    private static final String TERRAFORM_STATE_COPY = ".tfstate.";

    private static final String DOCKER_DIRECTORY = ".docker";
    private static final String DOCKER_CONFIGURATION = "config.json";
    private static final String SECRETS_DIRECTORY = "secrets";

    private SensitiveFiles() {
    }

    /** Vrai si {@code relativePath}, relatif à la racine du projet, désigne un fichier sensible. */
    static boolean contains(Path relativePath) {
        String fileName = lowerCase(relativePath.getFileName());
        return NAMES.contains(fileName)
                || SUFFIXES.stream().anyMatch(fileName::endsWith)
                || PREFIXES.stream().anyMatch(fileName::startsWith)
                || fileName.contains(TERRAFORM_STATE_COPY)
                || isDockerConfiguration(relativePath, fileName)
                || isBareSecret(relativePath, fileName);
    }

    private static boolean isDockerConfiguration(Path relativePath, String fileName) {
        Path parent = relativePath.getParent();
        return fileName.equals(DOCKER_CONFIGURATION)
                && parent != null
                && lowerCase(parent.getFileName()).equals(DOCKER_DIRECTORY);
    }

    /**
     * Valeur nue montée par Docker ou Jenkins : sous un répertoire {@code secrets}, un fichier sans
     * extension ou en {@code .txt}. Le code et la configuration rangés au même endroit restent indexés.
     */
    private static boolean isBareSecret(Path relativePath, String fileName) {
        Path parent = relativePath.getParent();
        if (parent == null || (fileName.lastIndexOf('.') > 0 && !fileName.endsWith(".txt"))) {
            return false;
        }
        for (Path segment : parent) {
            if (lowerCase(segment).equals(SECRETS_DIRECTORY)) {
                return true;
            }
        }
        return false;
    }

    private static String lowerCase(Path segment) {
        return segment.toString().toLowerCase(Locale.ROOT);
    }
}
