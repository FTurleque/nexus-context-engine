package com.nexus.scan.rules;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Fichiers porteurs de secrets, reconnus par leur chemin seul et jamais ouverts (BE-0096).
 *
 * <p>Les entrées sont en minuscules : le nom du fichier est mis en minuscules avant comparaison. Aucune
 * règle de {@code .gitignore} ou de {@code .nexusignore} ne réinclut un de ces fichiers.</p>
 *
 * <p>Une copie d'un fichier sensible l'est aussi : chaque règle s'applique au nom et à ce nom privé de ses
 * marques de copie ({@code .bak}, {@code ~}, {@code #…#}, numéro ou date).</p>
 */
final class SensitiveFiles {

    private static final Set<String> NAMES = Set.of(
            // Variables d'environnement et comptes de registres ou de services
            ".env", ".envrc", ".npmrc", ".pypirc", ".netrc", "_netrc", ".authinfo", ".git-credentials",
            ".cvspass", ".dockercfg", ".dockerconfigjson", ".msmtprc", ".fetchmailrc", ".erlang.cookie",
            "rclone.conf", ".rclone.conf", ".s3cfg", ".boto", ".terraformrc", "terraform.rc", ".passwd-s3fs", "passwd-s3fs", "sitemanager.xml",
            "recentservers.xml", "filezilla.xml", "settings-security.xml",
            // Clés privées
            "id_rsa", "id_dsa", "id_ecdsa", "id_ecdsa_sk", "id_ed25519", "id_ed25519_sk",
            "privatekey", "presharedkey", "encrypted_data_bag_secret", "key.properties",
            // Bases de données et mots de passe système
            ".pgpass", "pgpass.conf", ".my.cnf", ".mylogin.cnf", ".htpasswd", "htpasswd", ".htdigest", "shadow", "gshadow",
            "chap-secrets", "pap-secrets", "ipsec.secrets", "wpa_supplicant.conf",
            "password.txt", "db_password.txt",
            // Historiques de commandes
            ".bash_history", ".zsh_history", ".sh_history", ".psql_history", ".mysql_history", ".python_history",
            // Coffres et orchestrateurs
            ".vault_pass", ".vault-pass", ".vault_password", ".vault_pass.txt", "vault_pass.txt", ".vault-token",
            "kubeconfig", "kubeconfig.yaml", "kubeconfig.yml", "k3s.yaml",
            // Fichiers nommés d'après leur contenu
            "credentials", "rootkey.csv", "application_default_credentials.json", "service-account.json",
            "local.settings.json", "application-secrets.properties", "application-secrets.yml", "application-secrets.yaml");

    private static final List<String> SUFFIXES = List.of(
            // Clés et coffres
            ".pem", ".key", ".p8", ".p12", ".pfx", ".pkcs12", ".jks", ".jceks", ".bks", ".keystore",
            ".keytab", ".kdbx", ".1pif", ".ppk", ".private", ".agekey",
            // État et variables Terraform
            ".tfstate", ".tfvars", ".tfvars.json",
            // Connexions, jetons et comptes exportés
            ".env", ".token", ".htpasswd", ".kubeconfig", ".ovpn", ".nmconnection", ".publishsettings",
            "_credentials.csv", "_accesskeys.csv");

    /** Début de nom : le fichier et ses variantes accolées ({@code .env.local}, {@code wp-config.php.bak}). */
    private static final List<String> PREFIXES = List.of(".env.", ".env~", ".env-", ".env_", "wp-config.php");

    /** Début de nom qui annonce des secrets quand l'extension est celle d'un fichier de données, ou absente. */
    private static final Pattern NAMED_SECRETS = Pattern.compile(
            "(?:credentials|secrets|kubeconfig)(?:[-_][^.]*"
                    + "|[-._](?:.*\\.)?(?:json|yml|yaml|toml|ini|properties|xml|csv|conf|txt))");

    /** Environnement nommé puis décliné : {@code prod.env.local}. */
    private static final String NAMED_ENVIRONMENT = ".env.";

    private static final List<String> COPY_SUFFIXES = List.of(
            "~", "-", ".bak", ".backup", ".old", ".orig", ".save", ".swp", ".tmp", ".copy", ".disabled");

    /** Numéro ou élément de date en fin de nom : {@code .1}, {@code -2024}, {@code _20240131t235959z}. */
    private static final Pattern COPY_NUMBER = Pattern.compile("[._-][0-9]+(?:t[0-9]+z?)?$");

    /** Marques de copie retirées d'un nom au plus ; au-delà, le nom n'est plus celui d'une copie usuelle. */
    static final int MAX_COPY_MARKS = 16;

    /** Extensions d'une valeur nue sous un répertoire {@code secrets}. */
    private static final List<String> BARE_SECRET_SUFFIXES = List.of(
            ".txt", ".password", ".secret", ".token", ".pass");

    /** Répertoires d'état d'un outil en ligne de commande, sensibles quel que soit le nom du fichier. */
    private static final List<List<String>> DIRECTORIES = List.of(
            List.of(".azure"), List.of(".config", "gcloud"));

    /** État Terraform sauvegardé : {@code terraform.tfstate.backup}, {@code terraform.tfstate.1700000000.backup}. */
    private static final String TERRAFORM_STATE_COPY = ".tfstate.";

    private static final List<String> DOCKER_CONFIGURATION = List.of(".docker", "config.json");
    private static final List<String> GITHUB_CLI_HOSTS = List.of(".config", "gh", "hosts.yml");
    private static final String SECRETS_DIRECTORY = "secrets";

    private SensitiveFiles() {
    }

    /** Vrai si {@code relativePath}, relatif à la racine du projet, désigne un fichier sensible. */
    static boolean contains(Path relativePath) {
        List<String> directories = new ArrayList<>();
        for (Path segment : relativePath) {
            directories.add(lowerCase(segment));
        }
        String fileName = directories.removeLast();
        return isUnderSensitiveDirectory(directories)
                || namesWithoutCopyMarks(fileName).stream().anyMatch(name -> matches(directories, name));
    }

    private static boolean matches(List<String> directories, String fileName) {
        return NAMES.contains(fileName)
                || SUFFIXES.stream().anyMatch(fileName::endsWith)
                || PREFIXES.stream().anyMatch(fileName::startsWith)
                || NAMED_SECRETS.matcher(fileName).matches()
                || fileName.contains(NAMED_ENVIRONMENT)
                || fileName.contains(TERRAFORM_STATE_COPY)
                || endsWith(directories, fileName, DOCKER_CONFIGURATION)
                || endsWith(directories, fileName, GITHUB_CLI_HOSTS)
                || isBareSecret(directories, fileName);
    }

    /** Le nom, puis ce nom privé une à une de ses marques de copie. */
    private static List<String> namesWithoutCopyMarks(String fileName) {
        List<String> names = new ArrayList<>(List.of(fileName));
        String current = fileName;
        for (int mark = 0; mark < MAX_COPY_MARKS; mark++) {
            String stripped = withoutLastCopyMark(current);
            if (stripped.isEmpty() || stripped.equals(current)) {
                break;
            }
            names.add(stripped);
            if (current.endsWith(".swp") && stripped.length() > 1 && stripped.startsWith(".")) {
                // Vim préfixe d'un point le nom de son fichier d'échange : .id_rsa.swp.
                names.add(stripped.substring(1));
            }
            current = stripped;
        }
        return names;
    }

    private static String withoutLastCopyMark(String name) {
        if (name.length() > 2 && name.startsWith("#") && name.endsWith("#")) {
            return name.substring(1, name.length() - 1);
        }
        for (String suffix : COPY_SUFFIXES) {
            if (name.endsWith(suffix)) {
                return name.substring(0, name.length() - suffix.length());
            }
        }
        return COPY_NUMBER.matcher(name).replaceFirst("");
    }

    private static boolean isUnderSensitiveDirectory(List<String> directories) {
        return DIRECTORIES.stream()
                .anyMatch(sequence -> Collections.indexOfSubList(directories, sequence) >= 0);
    }

    private static boolean endsWith(List<String> directories, String fileName, List<String> pathEnd) {
        int parents = pathEnd.size() - 1;
        return fileName.equals(pathEnd.getLast())
                && directories.size() >= parents
                && directories.subList(directories.size() - parents, directories.size())
                        .equals(pathEnd.subList(0, parents));
    }

    /**
     * Valeur nue montée par Docker ou Jenkins : sous un répertoire {@code secrets}, un fichier sans
     * extension ou dont l'extension annonce une valeur. Le code et la configuration rangés au même endroit
     * restent indexés.
     */
    private static boolean isBareSecret(List<String> directories, String fileName) {
        return directories.contains(SECRETS_DIRECTORY)
                && (fileName.lastIndexOf('.') <= 0 || BARE_SECRET_SUFFIXES.stream().anyMatch(fileName::endsWith));
    }

    private static String lowerCase(Path segment) {
        return segment.toString().toLowerCase(Locale.ROOT);
    }
}
