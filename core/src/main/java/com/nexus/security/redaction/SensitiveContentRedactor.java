package com.nexus.security.redaction;

import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Redaction conservatrice de secrets à forte confiance avant qu'un contenu source ne quitte
 * la frontière locale de confiance ou ne soit renvoyé comme contexte à un client.
 *
 * <p>La détection privilégie les formats fortement structurés afin d'éviter de transformer
 * arbitrairement le code utilisateur. Elle ne remplace pas un scanner de secrets spécialisé,
 * mais empêche les fuites accidentelles les plus courantes (clés privées, tokens structurés,
 * mots de passe/secrets littéraux et credentials dans une URI). Les redactions multilignes
 * préservent les séparateurs de lignes afin de ne jamais décaler les ranges source persistés.</p>
 */
public final class SensitiveContentRedactor {

    /** Version persistée dans les index dérivés ; toute évolution impose leur reconstruction. */
    public static final String POLICY_VERSION = "secret-redaction-v15";

    /** Passes au plus de {@link #redactMarked} : au moins les deux que chaque index dérivé recevait, plus une de marge. */
    private static final int MAX_MARKED_PASSES = 3;

    private static final String REDACTED = SecretAssignmentScanner.REDACTED;
    /** Tirets d'ouverture et de fin d'un marqueur de clé privée. */
    private static final String MARKER_DASHES = "-----";
    /** Longueur de {@code -----BEGIN } : tirets, mot {@code BEGIN} et un blanc. */
    private static final int PRIVATE_KEY_BEGIN_LENGTH = 11;
    private static final String PRIVATE_KEY_SUFFIX = "PRIVATE KEY";
    private static final String PGP_PRIVATE_KEY_SUFFIX = "PRIVATE KEY BLOCK";
    /** Espace insécable (U+00A0), blanc admis dans un marqueur de clé privée. */
    private static final char NO_BREAK_SPACE = (char) 0x00A0;
    private static final int MAX_SECRET_CHARS = 4096;
    /** Marqueurs d'un fichier de clé PuTTY : en-tête, début des lignes privées, MAC qui les clôt. */
    private static final String PUTTY_HEADER = "PuTTY-User-Key-File-";
    private static final String PUTTY_PRIVATE_LINES = "Private-Lines:";
    private static final String PUTTY_PRIVATE_MAC = "Private-MAC:";
    private static final int MAX_URI_USER_CHARS = 1024;
    /** Classe du corps et des gardes d'un jeton à tirets ({@code sk-}, {@code xox?-}, {@code glpat-}). */
    private static final String DASH_TOKEN_CHAR = "[A-Za-z0-9_-]";

    /**
     * Composants d'un nom d'option ou d'élément XML qui portent une valeur sensible. Ce nom et ceux
     * qui suivent ne servent que dans des motifs {@code (?i)} : leurs classes s'écrivent en minuscules.
     */
    private static final String SENSITIVE_NAME = "(?:password|passwd|pwd|token|secret|api[_-]?key"
            + "|client[_-]?secret|access[_-]?key|access[_-]?token|private[_-]?key|passphrase|passwords"
            + "|encryption[_-]?key|signing[_-]?key|master[_-]?key|api[_-]?tokens|access[_-]?tokens"
            + "|auth[_-]?tokens)";
    /**
     * Nom d'option ({@code --password}, {@code --db-password}, {@code --api-key}, {@code -token}) : le
     * nom est consommé en entier sans retour arrière, puis un lookbehind de longueur bornée vérifie
     * qu'il se termine par une clé sensible précédée d'un {@code -}.
     */
    static final String OPTION_NAME = "(?<![\\w-])--?+[a-z0-9_-]++(?<=-" + SENSITIVE_NAME + ")";
    /**
     * Début d'une valeur d'option non citée. Un séparateur isolé ({@code -token = "…"}, ligne supprimée
     * d'un diff) annonce une affectation, que {@link SecretAssignmentScanner} masque.
     */
    private static final String UNQUOTED_OPTION_VALUE_START = "(?![-\\s\"'`]|[:=]{1,2}+>?+[ \\t])";
    /**
     * Nom d'élément XML qui se termine par une clé sensible placée en début de nom ou après
     * {@code .}, {@code -}, {@code _} ou {@code :} ({@code wsse:Password}, {@code db.password}, {@code db-password}, {@code api_key}),
     * puis ses attributs. Même construction que {@link #OPTION_NAME} : nom possessif, lookbehind borné.
     */
    private static final String XML_OPEN = "<([a-z0-9._:-]++(?<=[<._:-]" + SENSITIVE_NAME + "))"
            + "(?:[ \\t][^<>\\r\\n]{0,256}+)?+>";

    /**
     * Chemin d'une URL de webhook Slack : le motif ne remplace que ce qui suit
     * {@code hooks.slack.com/services/} (barres obliques éventuellement échappées en JSON), pour les
     * caractères d'un identifiant, de barre oblique et de barre oblique inverse ; l'hôte reste visible.
     */
    private static final String SLACK_WEBHOOK_PREFIX = "(?<=hooks\\.slack\\.com\\\\?/services\\\\?/)";
    private static final String SLACK_WEBHOOK_CHAR = "[A-Za-z0-9_/\\\\-]";
    private static final String SLACK_WEBHOOK_PATH = SLACK_WEBHOOK_PREFIX + SLACK_WEBHOOK_CHAR
            + "{1," + MAX_SECRET_CHARS + "}+";
    /** Quantificateur d'un corps de jeton un caractère au-delà de sa borne de masquage (255). */
    private static final String ABOVE_TOKEN_BOUND = "{256}";
    /** Corps d'un jeton d'accès Google {@code ya29.} : le point en fait partie ({@code ya29.c.…}). */
    private static final String GOOGLE_TOKEN_CHAR = "[A-Za-z0-9._-]";

    /** Corps d'un jeton GitLab : le point sépare les parties d'un jeton routable. */
    private static final String GITLAB_TOKEN_CHAR = "[A-Za-z0-9_.-]";
    /** Corps d'un secret de webhook, éventuellement en base64. */
    private static final String WEBHOOK_SECRET_CHAR = "[A-Za-z0-9_+/=-]";
    /** Chemin d'un webhook Discord : l'hôte reste visible. */
    private static final String DISCORD_WEBHOOK_PREFIX =
            "(?<=(?i:discord(?:app)?\\.com)\\\\?/api(?:\\\\?/v\\d{1,2}+)?\\\\?/webhooks\\\\?/)";
    private static final String DISCORD_WEBHOOK_CHAR = "[A-Za-z0-9_./\\\\-]";
    /** Signature d'une URL, paramètre {@code sig}. */
    private static final String URL_SIGNATURE_PREFIX = "(?<=(?:[?&]|&amp;)(?i:sig)=)";
    private static final String URL_SIGNATURE_CHAR = "[A-Za-z0-9%+/=_.~-]";

    private static final Pattern DISCORD_WEBHOOK =
            Pattern.compile(DISCORD_WEBHOOK_PREFIX + DISCORD_WEBHOOK_CHAR + "{1," + MAX_SECRET_CHARS + "}+");
    private static final Pattern URL_SIGNATURE =
            Pattern.compile(URL_SIGNATURE_PREFIX + URL_SIGNATURE_CHAR + "{1," + MAX_SECRET_CHARS + "}+");

    /**
     * Jetons à préfixe fixe, un motif par famille. {@code sk-}, {@code xox?-}, {@code glpat-} et
     * {@code AIza} incluent {@code -} et ne commencent ni ne finissent au milieu d'un identifiant à
     * tirets ; GitHub, AWS, npm et Stripe ont une classe de caractères sans {@code -} et finissent
     * sur une frontière de mot. Chaque motif borne sa longueur et reste possessif ; le corps d'une
     * famille bornée utilise la classe de sa garde de fin et de {@link #OVERSIZED_TOKENS}.
     *
     * <p>Les motifs s'appliquent l'un après l'autre, familles à tirets d'abord : un jeton à
     * frontière de mot peut figurer après un {@code -} dans le corps d'un jeton à tirets, qui est
     * alors masqué en entier. Aucun motif ne commence dans le corps d'un autre ni juste après lui,
     * donc l'ordre ne change pas le résultat au-delà de ce cas.</p>
     *
     * <p>Les {@link #EARLY_TOKEN_COUNT} premiers motifs, déjà présents en {@code secret-redaction-v11},
     * s'appliquent avant les passes {@code Bearer}, option, XML, affectation et URL. Les suivants
     * ({@code ya29.}, {@code SG.}, {@code hf_} et le chemin de webhook Slack) s'appliquent après
     * elles, en dernier : placés avant, leur {@code [REDACTED]} couperait une valeur que la v11 masquait en
     * entier ({@code Authorization: Bearer hf_…-suite}, {@code password = a hf_… b}).</p>
     */
    private static final List<Pattern> STRUCTURED_TOKENS = List.of(
            dashToken("sk-(?:proj-|ant-)?+" + DASH_TOKEN_CHAR + "{20,255}+"),
            dashToken("xox[abposr]-" + DASH_TOKEN_CHAR + "{10,255}+"),
            dashToken("AIza" + DASH_TOKEN_CHAR + "{35}"),
            classToken("glpat-", GITLAB_TOKEN_CHAR),
            wordToken("gh[pousr]_\\w{20,255}+"),
            wordToken("github_pat_\\w{20,255}+"),
            wordToken("(?:AKIA|ASIA)[0-9A-Z]{16}"),
            wordToken("npm_[A-Za-z0-9]{36}"),
            wordToken("(?:sk|rk)_(?:live|test)_\\w{16,255}+"),
            Pattern.compile(notAfterDashToken() + "ya29\\." + GOOGLE_TOKEN_CHAR + "{20,255}+(?!" + GOOGLE_TOKEN_CHAR + ")"),
            dashToken("SG\\." + DASH_TOKEN_CHAR + "{22}\\." + DASH_TOKEN_CHAR + "{43}"),
            wordToken("hf_\\w{20,255}+"),
            Pattern.compile(SLACK_WEBHOOK_PATH),
            classToken("gldt-", GITLAB_TOKEN_CHAR),
            classToken("glrt-", GITLAB_TOKEN_CHAR),
            classToken("hvs\\.", DASH_TOKEN_CHAR),
            wordToken("dop_v1_\\w{20,255}+"),
            wordToken("shpat_\\w{20,255}+"),
            classToken("pypi-AgE", DASH_TOKEN_CHAR),
            classToken("xapp-\\d-", DASH_TOKEN_CHAR),
            classToken("whsec_", WEBHOOK_SECRET_CHAR),
            classToken("GOCSPX-", DASH_TOKEN_CHAR),
            classToken("dckr_pat_", DASH_TOKEN_CHAR));
    /** Nombre de motifs de {@link #STRUCTURED_TOKENS} appliqués avant les autres passes. */
    private static final int EARLY_TOKEN_COUNT = 9;
    /**
     * Préfixes littéraux de chaque motif de {@link #STRUCTURED_TOKENS}, dans le même ordre : un motif
     * ne peut réussir que si le contenu contient l'un d'eux, donc sa passe est sautée sinon, sans
     * changer le résultat. {@code [REDACTED]} ne contient aucun de ces préfixes.
     */
    private static final List<List<String>> STRUCTURED_TOKEN_PREFIXES = List.of(
            List.of("sk-"), List.of("xox"), List.of("AIza"), List.of("glpat-"),
            List.of("ghp_", "gho_", "ghu_", "ghs_", "ghr_"),
            List.of("github_pat_"), List.of("AKIA", "ASIA"), List.of("npm_"), List.of("sk_", "rk_"),
            List.of("ya29."), List.of("SG."), List.of("hf_"), List.of("hooks.slack.com"),
            List.of("gldt-"), List.of("glrt-"), List.of("hvs."), List.of("dop_v1_"), List.of("shpat_"),
            List.of("pypi-AgE"), List.of("xapp-"), List.of("whsec_"), List.of("GOCSPX-"), List.of("dckr_pat_"));
    /** Schéma {@code Bearer} d'un en-tête HTTP, quelle que soit la clé qui le porte. */
    private static final Pattern BEARER = Pattern.compile(
            "(?i)\\b(Bearer[ \\t]++)[A-Za-z0-9._~+/-]{16," + MAX_SECRET_CHARS + "}+=*+");
    /**
     * Option de ligne de commande suivie de sa valeur, séparée par des espaces : citée, ou non citée
     * jusqu'au prochain blanc, quotes intérieures comprises, pour qu'aucun suffixe ne reste en clair.
     */
    private static final Pattern PASSWORD_OPTION = Pattern.compile(
            "(?i)(" + OPTION_NAME + "[ \\t]++)(?:\"[^\"\\r\\n]{1," + MAX_SECRET_CHARS + "}+\""
                    + "|'[^'\\r\\n]{1," + MAX_SECRET_CHARS + "}+'"
                    + "|" + UNQUOTED_OPTION_VALUE_START + "\\S{1," + MAX_SECRET_CHARS + "}+)");
    /** Ouverture d'un élément XML sensible ; le groupe 1 est le nom. */
    private static final Pattern XML_SECRET_OPEN = Pattern.compile("(?i)" + XML_OPEN);
    private static final String CDATA_OPEN = "<![CDATA[";
    private static final String CDATA_CLOSE = "]]>";
    /**
     * Élément XML dont le nom est une clé sensible, valeur ou CDATA sur une seule ligne. Appliqué
     * par {@link #redactXmlSecretElements(String)}, qui évalue l'alternative CDATA sans regex.
     */
    private static final Pattern XML_SECRET_ELEMENT = Pattern.compile(
            "(?i)(" + XML_OPEN + ")(?:<!\\[CDATA\\[[^\\]\\r\\n]{1," + MAX_SECRET_CHARS + "}+]]>"
                    + "|[^<\\r\\n]{1," + MAX_SECRET_CHARS + "}+)(</\\2>)");
    /** Jeton placé seul dans la partie utilisateur d'une URL ({@code https://<jeton>@hôte}). */
    private static final Pattern URI_TOKEN_USER = Pattern.compile(
            "(?i)(\\b[a-z][a-z0-9+.-]{0,31}+://)[A-Za-z0-9_-]{20," + MAX_URI_USER_CHARS + "}+(@)");
    /** JWT ; appliqué par {@link #redactJwts(String)}, qui ne retente pas une même suite base64url. */
    private static final Pattern JWT = Pattern.compile(
            "\\beyJ[A-Za-z0-9_-]{10," + MAX_SECRET_CHARS + "}+\\."
                    + "[A-Za-z0-9_-]{10," + MAX_SECRET_CHARS + "}+\\."
                    + "[A-Za-z0-9_-]{10," + MAX_SECRET_CHARS + "}+\\b");
    private static final Pattern WORD_BOUNDARY = Pattern.compile("\\b");
    private static final String JWT_PREFIX = "eyJ";
    private static final int MIN_JWT_SEGMENT_CHARS = 10;
    /**
     * Mot de passe d'une URL, dont l'utilisateur peut être vide ({@code redis://:…@}) : de 1 caractère jusqu'au dernier
     * {@code @} de l'autorité, que terminent le premier {@code /}, {@code ?}, {@code #}, blanc, quote ou chevron (un JSON
     * ou un XML minifié ne prolonge pas le mot de passe jusqu'à un autre {@code @}). Le quantificateur n'est pas
     * possessif pour que le mot de passe puisse contenir des {@code @} ; sa borne de 4096 limite le retour arrière.
     */
    private static final Pattern URI_CREDENTIAL = Pattern.compile(
            "(?i)(\\b[a-z][a-z0-9+.-]{0,31}+://[^\\s/:@]{0," + MAX_URI_USER_CHARS + "}+:)"
                    + "([^\\s/?#\"'`<>]{1," + MAX_SECRET_CHARS + "})(@)");
    /**
     * Forme {@code secret-redaction-v11} du mot de passe d'URL, conservée en second passage : un mot de
     * passe qui contient {@code ?} ou {@code #} reste masqué, comme avant.
     */
    private static final Pattern URI_CREDENTIAL_LEGACY = Pattern.compile(
            "(?i)(\\b[a-z][a-z0-9+.-]{0,31}+://[^\\s/:@]{0," + MAX_URI_USER_CHARS + "}+:)"
                    + "([^\\s/@]{3," + MAX_SECRET_CHARS + "}+)(@)");

    /**
     * Valeur d'une forme ci-dessus qui dépasse sa borne : la redaction refuse le contenu entier,
     * comme {@link SecretAssignmentScanner}, plutôt que de laisser passer la valeur en clair.
     */
    private static final Pattern OVERSIZED_VALUE = Pattern.compile(
            "(?i)\\bBearer[ \\t]++[A-Za-z0-9._~+/-]{" + (MAX_SECRET_CHARS + 1) + "}"
                    + "|" + OPTION_NAME + "[ \\t]++(?:\"[^\"\\r\\n]{" + (MAX_SECRET_CHARS + 1) + "}"
                    + "|'[^'\\r\\n]{" + (MAX_SECRET_CHARS + 1) + "}"
                    + "|" + UNQUOTED_OPTION_VALUE_START + "\\S{" + (MAX_SECRET_CHARS + 1) + "})"
                    + "|" + XML_OPEN + "(?:<!\\[CDATA\\[[^<\\]\\r\\n]{" + (MAX_SECRET_CHARS + 1) + "}"
                    + "|[^<\\r\\n]{" + (MAX_SECRET_CHARS + 1) + "})");
    /** Partie utilisateur ou mot de passe d'une URL au-delà de sa borne. */
    private static final Pattern OVERSIZED_URI = Pattern.compile(
            "(?i)\\b[a-z][a-z0-9+.-]{0,31}+://(?:[A-Za-z0-9_-]{" + (MAX_URI_USER_CHARS + 1) + ",}+@"
                    + "|[^\\s/:@]{" + (MAX_URI_USER_CHARS + 1) + ",}+:[^\\s/@]++@"
                    + "|[^\\s/:@]{0," + MAX_URI_USER_CHARS + "}+:(?:[^\\s/@]{" + (MAX_SECRET_CHARS + 1) + ",}+@"
                    + "|[^\\s/?#]{" + (MAX_SECRET_CHARS + 1) + ",}@))");
    /**
     * Jeton structuré plus long que sa borne : refusé, jamais tronqué ni publié en clair. Pour
     * chaque famille bornée de {@link #STRUCTURED_TOKENS}, la borne de refus vaut la borne de
     * masquage plus un, sur le même corps, la même classe de caractères et le même ancrage :
     * {@code \w} après {@code gh?_}, {@code github_pat_}, {@code hf_}, {@code sk_} et {@code rk_} ;
     * {@code [A-Za-z0-9_-]} après {@code sk-}, {@code glpat-} et {@code xox?-}, dont le corps est
     * compté, pour {@code sk-}, après le préfixe {@code proj-} ou {@code ant-} optionnel consommé
     * de façon possessive ; {@code [A-Za-z0-9._-]} après {@code ya29.}.
     */
    private static final List<Pattern> OVERSIZED_TOKENS = List.of(
            Pattern.compile("\\b(?:gh[pousr]_|github_pat_|hf_|(?:sk|rk)_(?:live|test)_)\\w" + ABOVE_TOKEN_BOUND),
            Pattern.compile(notAfterDashToken() + "sk-(?:proj-|ant-)?+" + DASH_TOKEN_CHAR + ABOVE_TOKEN_BOUND),
            Pattern.compile(notAfterDashToken() + "xox[abposr]-" + DASH_TOKEN_CHAR + ABOVE_TOKEN_BOUND),
            Pattern.compile(notAfterDashToken() + "(?:glpat|gldt|glrt)-" + GITLAB_TOKEN_CHAR + ABOVE_TOKEN_BOUND),
            Pattern.compile(notAfterDashToken() + "(?:hvs\\.|pypi-AgE|xapp-\\d-|GOCSPX-|dckr_pat_)"
                    + DASH_TOKEN_CHAR + ABOVE_TOKEN_BOUND),
            Pattern.compile(notAfterDashToken() + "whsec_" + WEBHOOK_SECRET_CHAR + ABOVE_TOKEN_BOUND),
            Pattern.compile("\\b(?:dop_v1_|shpat_)\\w" + ABOVE_TOKEN_BOUND),
            Pattern.compile(DISCORD_WEBHOOK_PREFIX + DISCORD_WEBHOOK_CHAR + "{" + (MAX_SECRET_CHARS + 1) + "}"),
            Pattern.compile(URL_SIGNATURE_PREFIX + URL_SIGNATURE_CHAR + "{" + (MAX_SECRET_CHARS + 1) + "}"),
            Pattern.compile(notAfterDashToken() + "ya29\\." + GOOGLE_TOKEN_CHAR + ABOVE_TOKEN_BOUND),
            // Un chemin de webhook de plus de MAX_SECRET_CHARS caractères serait tronqué : refus du contenu.
            Pattern.compile(SLACK_WEBHOOK_PREFIX + SLACK_WEBHOOK_CHAR + "{" + (MAX_SECRET_CHARS + 1) + "}"));

    /** Sous-chaînes sans lesquelles le motif d'{@link #OVERSIZED_TOKENS} de même rang ne peut rien trouver. */
    private static final List<List<String>> OVERSIZED_TOKEN_PREFIXES = List.of(
            List.of("gh", "github_pat_", "hf_", "k_live_", "k_test_"), List.of("sk-"), List.of("xox"),
            List.of("glpat-", "gldt-", "glrt-"),
            List.of("hvs.", "pypi-AgE", "xapp-", "GOCSPX-", "dckr_pat_"), List.of("whsec_"),
            List.of("dop_v1_", "shpat_"), List.of("webhooks"), List.of("="), List.of("ya29."),
            List.of("hooks.slack.com"));

    private SensitiveContentRedactor() {
    }

    public static String redact(String content) {
        Objects.requireNonNull(content, "content");
        // Le refus lit le même texte que le masquage : un jeton collé à un bloc de clé privée y a
        // le même voisinage dans les deux contrôles.
        String redacted = replacePuttyPrivateLines(replacePrivateKeyBlocks(content));
        // Les motifs d'URL ne tournent que sur un contenu qui contient un schéma.
        boolean uri = redacted.contains("://");
        if (containsOversizedToken(redacted) || OVERSIZED_VALUE.matcher(redacted).find()
                || uri && OVERSIZED_URI.matcher(redacted).find()) {
            throw new OversizedSecretException();
        }
        // L'indicateur qui ouvre une valeur multiligne disparaît au masquage de sa ligne : le repérage le lit avant.
        List<MultilineSecretScanner.MaskedLine> maskedLines = MultilineSecretScanner.find(redacted);
        redacted = redactStructuredTokens(redacted, 0, EARLY_TOKEN_COUNT);
        redacted = redactJwts(redacted);
        redacted = BEARER.matcher(redacted).replaceAll("$1" + REDACTED);
        redacted = PASSWORD_OPTION.matcher(redacted).replaceAll("$1" + REDACTED);
        redacted = redactXmlSecretElements(redacted);
        redacted = SecretAssignmentScanner.redact(redacted);
        if (uri) {
            redacted = URI_TOKEN_USER.matcher(redacted).replaceAll("$1" + REDACTED + "$2");
            redacted = URI_CREDENTIAL.matcher(redacted).replaceAll("$1" + REDACTED + "$3");
            redacted = URI_CREDENTIAL_LEGACY.matcher(redacted).replaceAll("$1" + REDACTED + "$3");
        }
        // Les familles ajoutées en v12 passent en dernier : leur [REDACTED] ne doit couper aucune valeur
        // que les passes précédentes masquaient en entier.
        redacted = redactStructuredTokens(redacted, EARLY_TOKEN_COUNT, STRUCTURED_TOKENS.size());
        return redactConfigurationForms(MultilineSecretScanner.apply(redacted, maskedLines));
    }

    /**
     * Formes des fichiers de configuration, de déploiement et de script. Ces passes lisent le texte que
     * les précédentes ont masqué et n'y remplacent que des valeurs : aucune valeur masquée ne redevient visible.
     */
    private static String redactConfigurationForms(String content) {
        String redacted = ListOptionSecretScanner.redact(content);
        redacted = NamedValueSecretScanner.redact(redacted);
        redacted = DeploymentSecretScanner.redact(redacted);
        redacted = CommandSecretScanner.redact(redacted);
        // Les secrets d'URL passent après les commandes : leur [REDACTED] ne doit en cacher aucune.
        if (redacted.contains("webhooks")) {
            redacted = DISCORD_WEBHOOK.matcher(redacted).replaceAll(REDACTED);
        }
        return redacted.contains("=") ? URL_SIGNATURE.matcher(redacted).replaceAll(REDACTED) : redacted;
    }

    private static String redactStructuredTokens(String content, int from, int to) {
        String redacted = content;
        for (int index = from; index < to; index++) {
            if (containsAny(redacted, STRUCTURED_TOKEN_PREFIXES.get(index))) {
                redacted = STRUCTURED_TOKENS.get(index).matcher(redacted).replaceAll(REDACTED);
            }
        }
        return redacted;
    }

    /**
     * Redige {@code content}, repasse la redaction sur son résultat tant qu'il change (au plus
     * {@link #MAX_MARKED_PASSES} passes) et marque le texte obtenu de {@link #POLICY_VERSION}. Seul
     * point de construction d'un {@link RedactedText} : les index dérivés s'en servent pour ne pas
     * redire un contenu déjà redigé par l'indexation.
     *
     * <p>La politique n'est pas idempotente sur quelques formes (valeur entre parenthèses, jeton à préfixe
     * collé devant une clé) : une seconde passe masque ce que la première laisse. Avant la session
     * unique, l'éditeur redigeait une fois et chaque index dérivé redigeait de nouveau ce texte, soit
     * {@code redact²} par index et trois appels par fichier. Le texte marqué masque au moins autant :
     * il égale {@code redact³}, qui vaut {@code redact²} dès que la redaction se stabilise. Un
     * contenu sans secret ne coûte qu'un appel (la passe qui ne change rien arrête la boucle), un
     * contenu masqué deux. Le plafond de trois passes ne garantit pas un point fixe : une forme rare
     * peut encore changer à la quatrième passe.</p>
     */
    public static RedactedText redactMarked(String content) {
        String current = content;
        for (int pass = 0; pass < MAX_MARKED_PASSES; pass++) {
            String next = redact(current);
            if (next.equals(current)) {
                break;
            }
            current = next;
        }
        return new RedactedText(current, POLICY_VERSION);
    }

    /**
     * Redaction d'un champ court de sortie publique (signature, nom qualifié, identifiant) : un champ
     * que la redaction refuse devient {@code [REDACTED]} en entier, sans faire échouer la réponse.
     */
    public static String redactField(String value) {
        if (value == null) {
            return null;
        }
        try {
            return redact(value);
        } catch (OversizedSecretException exception) {
            return REDACTED;
        }
    }

    /**
     * Applique {@link #JWT} comme {@code replaceAll}, sans retenter les débuts qui ne peuvent pas
     * réussir. Tous les {@code eyJ} d'une même suite de caractères base64url partagent la fin de leur
     * premier segment : si elle ne mène pas à un {@code .} dans la borne, ou si les segments suivants
     * échouent, aucun autre début de la suite ne réussit, sauf, pour une suite trop longue, un début
     * situé à moins de {@link #MAX_SECRET_CHARS} caractères de sa fin. Chaque caractère est donc
     * balayé un nombre borné de fois, et le résultat est celui du motif seul.
     */
    private static String redactJwts(String content) {
        int candidate = content.indexOf(JWT_PREFIX);
        if (candidate < 0) {
            return content;
        }
        Matcher jwt = JWT.matcher(content).useTransparentBounds(true).useAnchoringBounds(false);
        Matcher boundary = WORD_BOUNDARY.matcher(content).useTransparentBounds(true).useAnchoringBounds(false);
        StringBuilder output = new StringBuilder(content.length());
        int copied = 0;
        int runEnd = -1;
        while (candidate >= 0) {
            if (candidate >= runEnd) {
                runEnd = base64UrlRunEnd(content, candidate + JWT_PREFIX.length());
            }
            int next;
            if (!boundary.region(candidate, content.length()).lookingAt()) {
                // Un début collé à un caractère de mot échoue seul : le suivant peut suivre un tiret.
                next = candidate + 1;
            } else {
                next = jwtSkipTarget(content, candidate, runEnd);
                if (next < 0 && jwt.region(candidate, content.length()).lookingAt()) {
                    output.append(content, copied, candidate).append(REDACTED);
                    copied = jwt.end();
                    next = copied;
                } else if (next < 0) {
                    next = runEnd;
                }
            }
            candidate = content.indexOf(JWT_PREFIX, next);
        }
        return copied == 0 ? content : output.append(content, copied, content.length()).toString();
    }

    /**
     * Position de reprise quand le premier segment d'un début de JWT ne peut pas réussir, ou
     * {@code -1} quand le motif doit être tenté : premier segment de 10 à {@link #MAX_SECRET_CHARS}
     * caractères suivi d'un {@code .}.
     */
    private static int jwtSkipTarget(String content, int candidate, int runEnd) {
        int firstSegment = runEnd - candidate - JWT_PREFIX.length();
        boolean dot = runEnd < content.length() && content.charAt(runEnd) == '.';
        if (!dot || firstSegment < MIN_JWT_SEGMENT_CHARS) {
            return runEnd;
        }
        if (firstSegment > MAX_SECRET_CHARS) {
            return Math.max(candidate + 1, runEnd - MAX_SECRET_CHARS - JWT_PREFIX.length());
        }
        return -1;
    }

    private static int base64UrlRunEnd(String content, int from) {
        int index = from;
        while (index < content.length() && isBase64Url(content.charAt(index))) {
            index++;
        }
        return index;
    }

    private static boolean isBase64Url(char character) {
        boolean letter = character >= 'A' && character <= 'Z' || character >= 'a' && character <= 'z';
        boolean digit = character >= '0' && character <= '9';
        return letter || digit || character == '_' || character == '-';
    }

    /**
     * Applique {@link #XML_SECRET_ELEMENT} comme {@code replaceAll}. Après une ouverture suivie de
     * {@code <![CDATA[}, l'alternative de valeur simple échoue sur le {@code <} : seule l'alternative
     * CDATA peut réussir, et elle est évaluée sans regex. La fin du corps CDATA (premier {@code ]}, CR
     * ou LF) est mémorisée par un pointeur qui ne recule jamais : les ouvertures comprises dans un
     * même corps la partagent sans le rebalayer. Les autres ouvertures passent par le motif.
     */
    private static String redactXmlSecretElements(String content) {
        Matcher open = XML_SECRET_OPEN.matcher(content);
        if (!open.find()) {
            return content;
        }
        Matcher element = XML_SECRET_ELEMENT.matcher(content).useTransparentBounds(true).useAnchoringBounds(false);
        StringBuilder output = new StringBuilder(content.length());
        int copied = 0;
        int cdataBodyEnd = -1;
        int from;
        do {
            int start = open.start();
            int openEnd = open.end();
            int matchEnd;
            int closeStart;
            if (asciiRegionMatchesIgnoreCase(content, openEnd, CDATA_OPEN)) {
                int bodyStart = openEnd + CDATA_OPEN.length();
                if (cdataBodyEnd < bodyStart) {
                    cdataBodyEnd = cdataBodyEnd(content, bodyStart);
                }
                closeStart = cdataBodyEnd + CDATA_CLOSE.length();
                matchEnd = cdataElementEnd(content, bodyStart, cdataBodyEnd, open.group(1));
            } else if (element.region(start, content.length()).lookingAt()) {
                closeStart = element.start(3);
                matchEnd = element.end();
            } else {
                closeStart = -1;
                matchEnd = -1;
            }
            if (matchEnd < 0) {
                from = start + 1;
            } else {
                output.append(content, copied, openEnd).append(REDACTED).append(content, closeStart, matchEnd);
                copied = matchEnd;
                from = matchEnd;
            }
        } while (from < content.length() && open.find(from));
        return copied == 0 ? content : output.append(content, copied, content.length()).toString();
    }

    /**
     * Fin de l'élément pour l'alternative CDATA de {@link #XML_SECRET_ELEMENT}, ou {@code -1} : corps
     * de 1 à {@link #MAX_SECRET_CHARS} caractères terminé par {@code ]]>}, puis fermeture du même nom,
     * casse ignorée comme la référence {@code </\2>} du motif.
     */
    private static int cdataElementEnd(String content, int bodyStart, int bodyEnd, String name) {
        int closeStart = bodyEnd + CDATA_CLOSE.length();
        int nameEnd = closeStart + 2 + name.length();
        boolean body = bodyEnd > bodyStart && bodyEnd - bodyStart <= MAX_SECRET_CHARS
                && content.startsWith(CDATA_CLOSE, bodyEnd);
        boolean closing = content.startsWith("</", closeStart)
                && asciiRegionMatchesIgnoreCase(content, closeStart + 2, name)
                && content.startsWith(">", nameEnd);
        return body && closing ? nameEnd + 1 : -1;
    }

    /**
     * Compare {@code expected} au contenu en {@code offset}, casse ignorée pour les seules lettres
     * ASCII, comme {@code (?i)} sans {@code UNICODE_CASE} : {@code ſ} ou le signe Kelvin ne valent
     * ni {@code s} ni {@code k}.
     */
    private static boolean asciiRegionMatchesIgnoreCase(String content, int offset, String expected) {
        if (offset < 0 || offset + expected.length() > content.length()) {
            return false;
        }
        for (int index = 0; index < expected.length(); index++) {
            if (asciiLower(content.charAt(offset + index)) != asciiLower(expected.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    private static char asciiLower(char character) {
        return character >= 'A' && character <= 'Z' ? (char) (character + ('a' - 'A')) : character;
    }

    private static int cdataBodyEnd(String content, int from) {
        int index = from;
        while (index < content.length()) {
            char character = content.charAt(index);
            if (character == ']' || character == '\r' || character == '\n') {
                break;
            }
            index++;
        }
        return index;
    }

    /** Jeton à tirets : ni précédé ni suivi d'un caractère de sa classe. */
    private static Pattern dashToken(String token) {
        return Pattern.compile(notAfterDashToken() + token + "(?!" + DASH_TOKEN_CHAR + ")");
    }

    /** Jeton sans tiret : entre deux frontières de mot. */
    private static Pattern wordToken(String token) {
        return Pattern.compile("\\b" + token + "\\b");
    }

    /** Famille bornée dont le corps a sa propre classe : ni précédée d'un jeton à tirets ni suivie de sa classe. */
    private static Pattern classToken(String prefix, String body) {
        return Pattern.compile(notAfterDashToken() + prefix + body + "{20,255}+(?!" + body + ")");
    }

    private static String notAfterDashToken() {
        return "(?<!" + DASH_TOKEN_CHAR + ")";
    }

    private static boolean containsAny(String content, List<String> literals) {
        for (String literal : literals) {
            if (content.contains(literal)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsOversizedToken(String content) {
        for (int index = 0; index < OVERSIZED_TOKENS.size(); index++) {
            if (containsAny(content, OVERSIZED_TOKEN_PREFIXES.get(index))
                    && OVERSIZED_TOKENS.get(index).matcher(content).find()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Remplace chaque bloc de clé privée par {@code [REDACTED]} en conservant ses CR et LF.
     *
     * <p>Les tirets de fin d'un marqueur {@code -----BEGIN } sont cherchés sur sa ligne seulement : un
     * marqueur dont la fin n'est pas avant le premier CR ou LF n'ouvre pas de clé. Quand un marqueur
     * n'ouvre pas de clé, la recherche reprend juste après son {@code -----BEGIN } : les tirets de fin
     * d'un marqueur d'un autre type peuvent ouvrir le marqueur suivant
     * ({@code -----BEGIN CERTIFICATE-----BEGIN RSA PRIVATE KEY-----}), et aucun {@code -----BEGIN }
     * situé après ce point n'est sauté. Entre ce point et les tirets trouvés il n'y a aucun
     * {@code -----} : chaque zone est balayée un nombre borné de fois et le coût reste linéaire.</p>
     *
     * <p>Les mots {@code BEGIN}, {@code END} et le type se comparent sans tenir compte de la casse ASCII,
     * et toute suite d'espaces, de tabulations ou d'espaces insécables (U+00A0) vaut un seul blanc :
     * après {@code BEGIN} ou {@code END}, et entre les mots du type. Le marqueur {@code -----END} porte
     * le même type, à la casse et aux blancs près. S'il commence sa ligne, précédé au plus de blancs ou
     * de tirets, le bloc s'arrête après ses tirets ; sinon il s'arrête à la fin de la ligne du marqueur.
     * Dans les deux cas, un {@code -----BEGIN } de clé privée placé après le {@code -----END} sur sa
     * ligne arrête le bloc avant lui et ouvre le bloc suivant. Sans marqueur {@code -----END}, le bloc
     * court jusqu'à la fin du contenu.</p>
     */
    private static String replacePrivateKeyBlocks(String content) {
        StringBuilder output = new StringBuilder(content.length());
        int cursor = 0;
        while (cursor < content.length()) {
            int begin = nextMarker(content, cursor, "BEGIN");
            if (begin < 0) {
                output.append(content, cursor, content.length());
                break;
            }

            int afterBegin = begin + PRIVATE_KEY_BEGIN_LENGTH;
            int closingDashes = closingDashesOnMarkerLine(content, afterBegin);
            String type = closingDashes < 0 ? "" : normalizedType(content, afterBegin, closingDashes);
            if (!isPrivateKeyType(type)) {
                output.append(content, cursor, afterBegin);
                cursor = afterBegin;
                continue;
            }

            int end = endOfMatchingEndMarker(content, closingDashes + MARKER_DASHES.length(), type);
            if (end < 0) {
                output.append(content, cursor, begin).append(REDACTED);
                appendLineSeparators(output, content, begin, content.length());
                cursor = content.length();
                continue;
            }

            output.append(content, cursor, begin).append(REDACTED);
            appendLineSeparators(output, content, begin, end);
            cursor = end;
        }
        return output.toString();
    }

    /**
     * Remplace les lignes privées d'un fichier de clé PuTTY ({@code .ppk}) par {@code [REDACTED]} : de
     * {@code Private-Lines:} jusqu'à la fin de la ligne {@code Private-MAC:} qui suit, ou jusqu'à la fin
     * du contenu sans cette ligne, en conservant chaque CR et LF. Le contenu doit porter
     * {@code PuTTY-User-Key-File-} : une ligne {@code Private-Lines:} isolée n'est pas masquée. Les
     * recherches avancent toujours vers la fin, donc le coût reste linéaire.
     */
    private static String replacePuttyPrivateLines(String content) {
        if (!content.contains(PUTTY_HEADER)) {
            return content;
        }
        StringBuilder output = new StringBuilder(content.length());
        int cursor = 0;
        int begin;
        while ((begin = content.indexOf(PUTTY_PRIVATE_LINES, cursor)) >= 0) {
            int mac = content.indexOf(PUTTY_PRIVATE_MAC, begin + PUTTY_PRIVATE_LINES.length());
            int end = mac < 0 ? content.length() : endOfLine(content, mac + PUTTY_PRIVATE_MAC.length());
            output.append(content, cursor, begin).append(REDACTED);
            appendLineSeparators(output, content, begin, end);
            cursor = end;
        }
        return output.append(content, cursor, content.length()).toString();
    }

    private static int endOfLine(String content, int from) {
        int index = from;
        while (index < content.length() && content.charAt(index) != '\r' && content.charAt(index) != '\n') {
            index++;
        }
        return index;
    }

    /**
     * Position du prochain {@code -----<mot><blanc>} à partir de {@code from}, ou {@code -1}. Chaque
     * occurrence de {@code -----} est examinée en temps constant, puis la recherche avance d'un caractère.
     */
    private static int nextMarker(String content, int from, String word) {
        int position = from;
        while (true) {
            int dashes = content.indexOf(MARKER_DASHES, position);
            if (dashes < 0) {
                return -1;
            }
            int wordStart = dashes + MARKER_DASHES.length();
            if (regionEqualsIgnoreAsciiCase(content, wordStart, word)
                    && wordStart + word.length() < content.length()
                    && isMarkerBlank(content.charAt(wordStart + word.length()))) {
                return dashes;
            }
            position = dashes + 1;
        }
    }

    /**
     * Type {@code content[from, to)} normalisé : blancs de tête retirés, chaque suite de blancs réduite
     * à une espace, lettres ASCII en majuscules. Un blanc final est conservé.
     */
    private static String normalizedType(String content, int from, int to) {
        StringBuilder type = new StringBuilder(to - from);
        boolean pendingBlank = false;
        for (int index = from; index < to; index++) {
            char character = content.charAt(index);
            if (isMarkerBlank(character)) {
                pendingBlank = !type.isEmpty();
                continue;
            }
            if (pendingBlank) {
                type.append(' ');
                pendingBlank = false;
            }
            type.append(asciiUpper(character));
        }
        if (pendingBlank) {
            type.append(' ');
        }
        return type.toString();
    }

    /** Le type normalisé se termine par {@code PRIVATE KEY} ou {@code PRIVATE KEY BLOCK}. */
    private static boolean isPrivateKeyType(String normalizedType) {
        return normalizedType.endsWith(PRIVATE_KEY_SUFFIX) || normalizedType.endsWith(PGP_PRIVATE_KEY_SUFFIX);
    }

    /**
     * Fin du bloc fermé par le premier {@code -----END <type>-----} qui suit {@code from} et porte le
     * type normalisé {@code type}, ou {@code -1}. Un marqueur qui commence sa ligne (seuls des blancs ou
     * des tirets le précèdent) ferme le bloc après ses tirets ; un marqueur au milieu d'une ligne le
     * ferme à la fin de cette ligne (premier CR ou LF, exclu), pour qu'aucun texte collé au marqueur ne
     * sorte en clair.
     *
     * <p>Quand un marqueur {@code -----BEGIN } qui ouvre une clé privée suit le {@code -----END} sur sa
     * ligne, le bloc s'arrête avant ce marqueur : l'ouverture du second bloc n'est pas avalée. Les tirets
     * qui suivent le type du {@code END} forment une seule suite : quand les cinq derniers ouvrent ce
     * marqueur ({@code -----END X-----BEGIN Y-----}, ou six à neuf tirets entre {@code X} et
     * {@code BEGIN}), le bloc s'arrête avant ces cinq tirets.</p>
     *
     * <p>La partie comparée d'une candidate ne contient aucun {@code -----} et chaque caractère du type
     * normalisé consomme au moins un caractère de la candidate : le balayage reste linéaire. La recherche
     * du {@code BEGIN} s'arrête à celui-ci ou à la fin de la ligne, sans chercher la fin de ligne
     * d'abord : une longue ligne de blocs successifs resterait sinon quadratique.</p>
     */
    private static int endOfMatchingEndMarker(String content, int from, String type) {
        int position = from;
        while (true) {
            int candidate = nextMarker(content, position, "END");
            if (candidate < 0) {
                return -1;
            }
            int typeEnd = endOfNormalizedType(content, candidate + MARKER_DASHES.length() + "END".length(), type);
            if (typeEnd >= 0 && content.startsWith(MARKER_DASHES, typeEnd)) {
                return endOfBlockClosedBy(content, candidate, typeEnd);
            }
            position = candidate + 1;
        }
    }

    /**
     * Fin du bloc fermé par le marqueur {@code -----END} placé en {@code candidate}, dont le type se
     * termine en {@code typeEnd}, sur des tirets. Les tirets qui suivent le type forment une seule
     * suite : si ses cinq derniers ouvrent un {@code -----BEGIN } de clé privée, le bloc s'arrête avant
     * eux. Sinon il s'arrête après les tirets du marqueur s'il commence sa ligne, et à la fin de sa ligne
     * ou avant un {@code -----BEGIN } de clé privée placé plus loin sur cette ligne dans le cas contraire.
     */
    private static int endOfBlockClosedBy(String content, int candidate, int typeEnd) {
        int dashRunEnd = typeEnd;
        while (dashRunEnd < content.length() && content.charAt(dashRunEnd) == '-') {
            dashRunEnd++;
        }
        int sharedBegin = dashRunEnd - MARKER_DASHES.length();
        if (opensPrivateKeyAt(content, sharedBegin)) {
            return sharedBegin;
        }
        int markerEnd = typeEnd + MARKER_DASHES.length();
        return startsItsLine(content, candidate) ? markerEnd : endOfLineOrPrivateKeyBegin(content, markerEnd);
    }

    /**
     * Position du premier CR ou LF à partir de {@code from}, ou la longueur du contenu, ou celle d'un
     * {@code -----BEGIN } qui ouvre une clé privée s'il vient avant. Un seul balayage ; chaque candidat
     * est examiné jusqu'aux premiers tirets qui le suivent, sur sa ligne.
     */
    private static int endOfLineOrPrivateKeyBegin(String content, int from) {
        int index = from;
        while (index < content.length()) {
            char character = content.charAt(index);
            if (character == '\r' || character == '\n') {
                return index;
            }
            if (character == '-' && opensPrivateKeyAt(content, index)) {
                return index;
            }
            index++;
        }
        return index;
    }

    /**
     * {@code position} porte un {@code -----BEGIN } dont les tirets de fin sont sur sa ligne et dont le
     * type est celui d'une clé privée.
     */
    private static boolean opensPrivateKeyAt(String content, int position) {
        int wordStart = position + MARKER_DASHES.length();
        // Le blanc qui suit BEGIN est le dernier caractère de -----BEGIN .
        int wordEnd = position + PRIVATE_KEY_BEGIN_LENGTH - 1;
        if (!content.startsWith(MARKER_DASHES, position) || !regionEqualsIgnoreAsciiCase(content, wordStart, "BEGIN")
                || wordEnd >= content.length() || !isMarkerBlank(content.charAt(wordEnd))) {
            return false;
        }
        int afterBegin = position + PRIVATE_KEY_BEGIN_LENGTH;
        int closingDashes = closingDashesOnMarkerLine(content, afterBegin);
        return closingDashes >= 0 && isPrivateKeyType(normalizedType(content, afterBegin, closingDashes));
    }

    /** Seuls des blancs ou des tirets précèdent {@code position} sur sa ligne. */
    private static boolean startsItsLine(String content, int position) {
        for (int index = position - 1; index >= 0; index--) {
            char character = content.charAt(index);
            if (character == '\r' || character == '\n') {
                return true;
            }
            if (character != '-' && !isMarkerBlank(character)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Fin du type lu à partir de {@code from} s'il vaut le type normalisé {@code type} (blancs de tête
     * ignorés, suite de blancs pour une espace, casse ASCII ignorée), ou {@code -1}.
     */
    private static int endOfNormalizedType(String content, int from, String type) {
        int index = skipMarkerBlanks(content, from);
        for (int position = 0; position < type.length(); position++) {
            char expected = type.charAt(position);
            if (expected == ' ') {
                if (index >= content.length() || !isMarkerBlank(content.charAt(index))) {
                    return -1;
                }
                index = skipMarkerBlanks(content, index);
            } else {
                if (index >= content.length() || asciiUpper(content.charAt(index)) != expected) {
                    return -1;
                }
                index++;
            }
        }
        return index;
    }

    private static int skipMarkerBlanks(String content, int from) {
        int index = from;
        while (index < content.length() && isMarkerBlank(content.charAt(index))) {
            index++;
        }
        return index;
    }

    private static boolean regionEqualsIgnoreAsciiCase(String content, int from, String word) {
        if (from + word.length() > content.length()) {
            return false;
        }
        for (int index = 0; index < word.length(); index++) {
            if (asciiUpper(content.charAt(from + index)) != asciiUpper(word.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isMarkerBlank(char character) {
        return character == ' ' || character == '\t' || character == NO_BREAK_SPACE;
    }

    private static char asciiUpper(char character) {
        return character >= 'a' && character <= 'z' ? (char) (character - ('a' - 'A')) : character;
    }

    /**
     * Position des premiers {@code -----} à partir de {@code from}, ou {@code -1} si un CR, un LF ou
     * la fin du contenu vient avant. Un seul balayage, qui s'arrête au premier des deux.
     */
    private static int closingDashesOnMarkerLine(String content, int from) {
        for (int index = from; index < content.length(); index++) {
            char character = content.charAt(index);
            if (character == '\r' || character == '\n') {
                return -1;
            }
            if (character == '-' && content.startsWith(MARKER_DASHES, index)) {
                return index;
            }
        }
        return -1;
    }

    private static void appendLineSeparators(StringBuilder output, String content, int begin, int end) {
        for (int index = begin; index < end; index++) {
            char character = content.charAt(index);
            if (character == '\r' || character == '\n') {
                output.append(character);
            }
        }
    }

}
