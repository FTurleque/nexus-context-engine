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
 * <p>Chaque règle s'applique au nom en minuscules, puis à ce nom privé de ses marques de copie. Aucun
 * fichier d'ignore ne réinclut un de ces fichiers.</p>
 */
final class SensitiveFiles {

    private static final Set<String> NAMES = Set.of(
            // Variables d'environnement et comptes de registres ou de services
            ".envrc", ".npmrc", ".pypirc", ".netrc", "_netrc", ".authinfo", ".git-credentials",
            ".cvspass", ".dockercfg", ".dockerconfigjson", ".msmtprc", ".fetchmailrc", ".erlang.cookie",
            "rclone.conf", ".rclone.conf", ".s3cfg", ".boto", ".terraformrc", "terraform.rc",
            ".passwd-s3fs", "passwd-s3fs", "sitemanager.xml", "recentservers.xml", "filezilla.xml", "settings-security.xml",
            // Clés privées
            "id_rsa", "id_dsa", "id_ecdsa", "id_ecdsa_sk", "id_ed25519", "id_ed25519_sk",
            "privatekey", "presharedkey", "encrypted_data_bag_secret", "key.properties",
            // Bases de données et mots de passe système
            ".pgpass", "pgpass.conf", ".my.cnf", ".mylogin.cnf", "htpasswd", ".htdigest",
            "shadow", "gshadow", "chap-secrets", "pap-secrets", "ipsec.secrets", "wpa_supplicant.conf",
            "password.txt", "db_password.txt",
            // Historiques de commandes
            ".bash_history", ".zsh_history", ".sh_history", ".psql_history", ".mysql_history", ".python_history",
            ".rediscli_history", "fish_history", ".sqlite_history", ".node_repl_history", ".irb_history",
            // Coffres et orchestrateurs
            ".vault_pass", ".vault-pass", ".vault_password", ".vault_pass.txt", "vault_pass.txt", ".vault-token",
            "kubeconfig", "k3s.yaml",
            // Fichiers nommés d'après leur contenu
            "credentials", "rootkey.csv", "application_default_credentials.json", "service-account.json",
            "local.settings.json");

    private static final List<String> SUFFIXES = List.of(
            // Clés et coffres
            ".pem", ".key", ".p8", ".p12", ".pfx", ".pkcs12", ".jks", ".jceks", ".bks", ".keystore",
            ".keytab", ".kdbx", ".1pif", ".ppk", ".private", ".agekey",
            // État et variables Terraform
            ".tfstate", ".tfvars", ".tfvars.json",
            // Connexions, jetons et comptes exportés
            ".env", ".token", ".htpasswd", ".kubeconfig", ".ovpn", ".nmconnection", ".publishsettings",
            "_credentials.csv", "_accesskeys.csv");

    /** {@code prod.env.local}, mais pas un fichier de code ou de documentation comme {@code vite.env.d.ts}. */
    private static final String NAMED_ENVIRONMENT = ".env.";

    /** Début de nom : le fichier et ses variantes accolées ({@code .env.local}, {@code wp-config.php.bak}). */
    private static final List<String> PREFIXES = List.of(NAMED_ENVIRONMENT, ".env~", ".env-", ".env_", "wp-config.php");

    /**
     * Nom qui annonce des secrets, avec une extension de données ou sans extension. {@code credentials-store}
     * reste indexé, {@code credentials-prod} non ; {@code kubeconfig-acme} est un cluster, donc exclu.
     */
    private static final Pattern NAMED_SECRETS = Pattern.compile(
            "(?!.*\\.schema\\.json$)(?:kubeconfig-[^.]*"
                    + "|(?:credentials|(?:application-)?secrets|kubeconfig)(?:_[^.]*"
                    + "|-(?:[^.]*[-_])?(?:prod|production|preprod|staging|stage|dev|development|test|qa|uat|int"
                    + "|integration|recette|sandbox|demo|local|live|ci|default)\\d*(?:[-_][^.]*)?"
                    + "|[-._](?:.*\\.)?(?:json|yml|yaml|toml|ini|properties|xml|csv|conf|txt)))");

    /**
     * Nom qui annonce des mots de passe, des jetons ou des identifiants : valeur nue ou export, données
     * nommées {@code passwords} ou {@code secret}, client OAuth et clé de compte de service.
     * {@code tokens.json} désigne le plus souvent des couleurs et des tailles : il reste indexé.
     */
    private static final Pattern NAMED_VALUES = Pattern.compile(
            "(?:passwords?|pwd|tokens?)(?:\\.(?:txt|csv))?"
                    + "|(?:passwords|secret)\\.(?:json|yml|yaml|toml|ini|properties|xml|csv|conf|txt)"
                    + "|client_secret.*\\.json"
                    + "|.*[-_]credentials\\.json");

    /** Liste fermée : {@code scan.rules} ne dépend pas de {@code SourceLanguage}. Un script peut porter des valeurs. */
    static final Set<String> CODE_EXTENSIONS = Set.of(
            ".adoc", ".c", ".cc", ".cpp", ".cs", ".css", ".cts", ".dart", ".ex", ".exs", ".fs", ".go", ".gradle",
            ".groovy", ".h", ".hpp", ".hs", ".html", ".java", ".js", ".jsx", ".kt", ".kts", ".lua", ".markdown",
            ".md", ".mdx", ".mjs", ".cjs", ".mts", ".php", ".py", ".pyi", ".rb", ".rs", ".rst", ".scala", ".scss",
            ".svelte", ".swift", ".ts", ".tsx", ".vue");

    /**
     * Marque de copie en fin de nom : {@code ~}, mot de copie et numéro ({@code _bak}, {@code " - copie"},
     * {@code " copy 2"}), {@code " (1)"}, numéro ou date.
     */
    private static final Pattern COPY_MARK = Pattern.compile("(?:[~-]"
            + "|[._ -]{1,3}(?:bak|backup|old|orig|original|save|sav|swp|swo|tmp|copy|copie|disabled|rpmsave|rpmnew"
            + "|dpkg-old|dpkg-dist)(?: ?\\d+)?"
            + "| ?\\(\\d+\\)"
            + "|[._-]\\d+(?:t\\d+z?)?)$");

    /** Marque de copie en début de nom : {@code "copie de "}, {@code "copy (2) of "}. */
    private static final Pattern COPY_PREFIX = Pattern.compile("^cop(?:ie|y)(?: ?\\(\\d+\\))? (?:de|of) ");

    /** Nombre maximal de marques de copie retirées d'un nom. */
    static final int MAX_COPY_MARKS = 16;

    /** Extensions d'une valeur nue sous un répertoire {@code secrets}. */
    private static final List<String> BARE_SECRET_SUFFIXES = List.of(
            ".txt", ".password", ".secret", ".token", ".pass");

    private static final List<String> GOOGLE_CLOUD_DIRECTORY = List.of(".config", "gcloud");
    private static final String AZURE_DIRECTORY = ".azure";
    private static final Pattern AZURE_STATE = Pattern.compile(
            "accesstokens\\.json|azureprofile\\.json|tokencache\\.dat|config"
                    + "|(?:azurermcontext|msal_token_cache|service_principal_entries).*"
                    + "|.*\\.(?:cache|bin)");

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
        return Collections.indexOfSubList(directories, GOOGLE_CLOUD_DIRECTORY) >= 0
                || namesWithoutCopyMarks(fileName).stream().anyMatch(name -> matches(directories, name));
    }

    private static boolean matches(List<String> directories, String fileName) {
        return NAMES.contains(fileName)
                || SUFFIXES.stream().anyMatch(fileName::endsWith)
                || PREFIXES.stream().anyMatch(fileName::startsWith)
                || NAMED_SECRETS.matcher(fileName).matches()
                || NAMED_VALUES.matcher(fileName).matches()
                || isNamedEnvironment(fileName)
                || fileName.contains(TERRAFORM_STATE_COPY)
                || endsWith(directories, fileName, DOCKER_CONFIGURATION)
                || endsWith(directories, fileName, GITHUB_CLI_HOSTS)
                || (directories.contains(AZURE_DIRECTORY) && AZURE_STATE.matcher(fileName).matches())
                || isBareSecret(directories, fileName);
    }

    private static boolean isNamedEnvironment(String fileName) {
        return fileName.contains(NAMED_ENVIRONMENT)
                && !CODE_EXTENSIONS.contains(fileName.substring(fileName.lastIndexOf('.')));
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
            if ((current.endsWith(".swp") || current.endsWith(".swo")) && stripped.length() > 1 && stripped.startsWith(".")) {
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
        String original = COPY_PREFIX.matcher(name).replaceFirst("");
        if (!original.equals(name)) {
            return original;
        }
        String stripped = COPY_MARK.matcher(name).replaceFirst("");
        int extension = name.lastIndexOf('.');
        if (!stripped.equals(name) || extension <= 0) {
            return stripped;
        }
        // Marque avant l'extension : credentials (1).json.
        return COPY_MARK.matcher(name.substring(0, extension)).replaceFirst("") + name.substring(extension);
    }

    private static boolean endsWith(List<String> directories, String fileName, List<String> pathEnd) {
        int parents = pathEnd.size() - 1;
        return fileName.equals(pathEnd.getLast())
                && directories.size() >= parents
                && directories.subList(directories.size() - parents, directories.size())
                        .equals(pathEnd.subList(0, parents));
    }

    /**
     * Valeur nue montée par Docker ou Jenkins sous un répertoire {@code secrets}. Le code et la
     * configuration rangés au même endroit restent indexés.
     */
    private static boolean isBareSecret(List<String> directories, String fileName) {
        return directories.contains(SECRETS_DIRECTORY)
                && (fileName.lastIndexOf('.') <= 0 || BARE_SECRET_SUFFIXES.stream().anyMatch(fileName::endsWith));
    }

    private static String lowerCase(Path segment) {
        return segment.toString().toLowerCase(Locale.ROOT);
    }
}
