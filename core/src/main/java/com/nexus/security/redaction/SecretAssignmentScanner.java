package com.nexus.security.redaction;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Scan linéaire des affectations sensibles, limité à une ligne et 4096 caractères par valeur.
 *
 * <p>Formes reconnues : clé non citée ou citée suivie de {@code :} ou {@code =}, clé placée en tête
 * d'une chaîne citée ({@code "POSTGRES_PASSWORD=…"}), clé camelCase, indice cité
 * ({@code config["password"] =}), second argument littéral de {@code put}, {@code putIfAbsent},
 * {@code setProperty}, {@code setenv} et {@code Map.entry} derrière une clé citée ou une constante au
 * nom sensible, paire Kotlin {@code "clé" to "valeur"}, mot de passe littéral de
 * {@code new PasswordAuthentication(…)}, et littéral SQL après {@code IDENTIFIED BY}, {@code PASSWORD}
 * ou {@code SET PASSWORD FOR … =}. Une valeur est un scalaire, un appel {@code Nom(…)}, un littéral
 * cité (simple ou triple) prolongé par chaque littéral que {@code +} lui relie, ou une expression entre
 * parenthèses. Chaque position est examinée un nombre borné de fois.</p>
 */
final class SecretAssignmentScanner {
    static final int MAX_SECRET_CHARS = 4096;
    /** Marqueur posé à la place d'une valeur masquée. */
    static final String REDACTED = "[REDACTED]";
    private static final String KEY = "key";
    private static final String ACCESS = "access";
    private static final String SECRET = "secret";
    private static final String TOKEN = "token";
    private static final String AUTH = "auth";
    private static final String TOKENS = "tokens";
    private static final String PASSWORD = "password";
    /**
     * Composants de clé sensibles, mot par mot. Chaque jointure entre deux mots accepte rien, {@code _}
     * ou {@code -} ({@code api_key}, {@code apikey}, {@code api-key}). {@code account_key} et
     * {@code shared_access_key} couvrent les chaînes de connexion Azure ({@code AccountKey=},
     * {@code SharedAccessKey=}).
     */
    private static final String[][] COMPONENT_WORDS = {
        {"api", KEY}, {ACCESS, TOKEN}, {AUTH, TOKEN}, {"client", SECRET},
        {SECRET, ACCESS, KEY}, {"shared", ACCESS, KEY}, {ACCESS, KEY}, {"account", KEY},
        {"private", KEY}, {SECRET, KEY}, {"pgpassword"}, {PASSWORD}, {"passwd"}, {"pwd"}, {"pass"},
        {SECRET}, {TOKEN}, {AUTH}, {"credentials"}, {"authorization"},
        // Noms composés seulement : tokens et secrets isolés restent ordinaires.
        {"passphrase"}, {"encryption", KEY}, {"signing", KEY}, {"master", KEY}, {"passwords"},
        {"api", TOKENS}, {ACCESS, TOKENS}, {AUTH, TOKENS}};
    /**
     * Les composants développés en minuscules. Un composant est compris comme segment entier d'une clé
     * délimité par {@code _ . -}, pour ne pas viser {@code tokenizer}, {@code author} ou
     * {@code max_tokens} : à toute position de la clé, comme {@code password_hint}. Il peut aussi
     * commencer à une transition d'une minuscule vers une majuscule ({@code dbPassword},
     * {@code jwtSecret}, {@code awsSecretAccessKey}) et se terminer avec la clé ou avant un séparateur :
     * un composant suivi d'un autre segment camelCase ({@code passwordHint}) ne rend pas la clé
     * sensible, et une suite majuscule ({@code DBPassword}) n'est pas une transition.
     */
    private static final String[] COMPONENTS = components();
    /** Plus long nom d'appel reconnu pour le second argument ({@code setProperty}). */
    private static final int MAX_CALL_NAME = 11;
    private static final int MAX_BLANKS = 32;
    /** Ce qui précède une clé seule en tête de ligne : retrait, signe de diff, tiret de liste, mot-clé. */
    private static final Pattern HEAD_PREFIX =
            Pattern.compile("[ \\t]*+(?:[+-][ \\t]*+)?(?:-[ \\t]++)?(?:(?:export|ENV)[ \\t]++)?");
    private static final int MAX_HEAD_PREFIX = 64;
    /** Plus long nom de paire reconnu derrière un séparateur, et plus long indice de tableau. */
    private static final int MAX_PAIR_NAME = 128;
    private static final int MAX_INDEX = 64;
    private static final int TOO_LONG = -2;
    private static final String[] PLURAL_NAMES = {"passwords", "tokens"};
    /** Résultat de {@code literalArgumentEnd} pour un littéral non refermé. */
    private static final int UNCLOSED_LITERAL = -2;

    private SecretAssignmentScanner() { }

    static String redact(String content) {
        Scan scan = new Scan(content);
        StringBuilder output = new StringBuilder(content.length());
        int cursor = 0;
        int start;
        GroupDepth groups = new GroupDepth(content);
        while ((start = scan.nextValueStart(cursor)) >= 0) {
            output.append(content, cursor, start);
            boolean head = scan.enclosingQuote == 0 && scan.unquotedKey >= 0
                    && isHeadKey(content, scan.unquotedKey) && !groups.openBefore(scan.unquotedKey);
            cursor = appendMaskedValue(content, start, scan.enclosingQuote, head, output);
            // Une valeur masquée ne compte pas dans l'imbrication, sauf quand elle ouvre un groupe.
            if (head && start < content.length() && "{[(".indexOf(content.charAt(start)) < 0) {
                groups.skipTo(cursor);
            }
        }
        return output.append(content, cursor, content.length()).toString();
    }

    /** Écrit le masque de la valeur placée en {@code start}, dans la chaîne ouverte par {@code enclosing} (0 sans chaîne) ; retourne sa fin. */
    static int appendMaskedValue(String content, int start, char enclosing, StringBuilder output) {
        return appendMaskedValue(content, start, enclosing, false, output);
    }

    /** Variante qui connaît la valeur non citée d'une clé seule en tête de ligne ({@code head}). */
    private static int appendMaskedValue(
            String content, int start, char enclosing, boolean head, StringBuilder output) {
        char first = start < content.length() ? content.charAt(start) : 0;
        return switch (first) {
            case '\'', '"' -> redactQuoted(content, start, first, output);
            case '(' -> redactParenthesized(content, start, enclosing, output);
            case '[' -> enclosing != 0 || content.startsWith(REDACTED, start) || isCodeOrPattern(content, start)
                    ? redactScalar(content, start, enclosing, head, output)
                    : redactList(content, start, enclosing, head, output);
            case '{' -> enclosing == 0 && isLiteralBraceGroup(content, start)
                    ? redactList(content, start, enclosing, head, output)
                    : redactScalar(content, start, enclosing, head, output);
            case '`' -> enclosing != 0 || content.startsWith("```", start) || closesInlineCode(content, start)
                    ? redactScalar(content, start, enclosing, head, output)
                    : redactBacktick(content, start, head, output);
            default -> redactScalar(content, start, enclosing, head, output);
        };
    }

    /**
     * Masque une liste jusqu'à son crochet fermant, sur sa ligne ou plus loin, avec l'expression qui lui
     * est collée ; jusqu'à la fin de la ligne sans crochet fermant. Une liste vide reste visible.
     */
    private static int redactList(
            String content, int start, char enclosing, boolean head, StringBuilder output) {
        int end = listEnd(content, start);
        // Trop long sans être une liste de littéraux : lecture ordinaire de la valeur.
        if (end < 0) return redactScalar(content, start, enclosing, head, output);
        if (end == start + 2 && content.startsWith("[]", start)) {
            output.append("[]");
            return end;
        }
        return appendMaskedUpTo(content, start, head ? headScalarEnd(content, end) : end, output);
    }

    private static int appendMaskedUpTo(String content, int start, int end, StringBuilder output) {
        int trimmed = end;
        while (trimmed > start && horizontal(content.charAt(trimmed - 1))) trimmed--;
        output.append(REDACTED);
        MultilineSecretValue.appendNewlines(content, start, trimmed, output);
        output.append(content, trimmed, end);
        return end;
    }

    /** Caractères examinés par la lecture des groupes ouverts dans {@code content}, refus ignorés. */
    static long groupReadSteps(String content) {
        long[] steps = {0};
        for (int open = 0; open < content.length(); open++) {
            char c = content.charAt(open);
            if (c != '[' && c != '{') continue;
            afterFiller(content, open + 1, steps);
            try {
                closing(content, open, c, c == '{' ? '}' : ']', steps);
            } catch (OversizedSecretException refused) {
                // Seule la lecture est comptée.
            }
        }
        return steps[0];
    }

    /** Classe niée et quantifiée d'une expression rationnelle, ou {@code [`} à l'intérieur d'un code cité. */
    private static boolean isCodeOrPattern(String content, int start) {
        return content.startsWith("[^", start) && isQuantifiedClass(content, start)
                || content.startsWith("[`", start) && closesInlineCode(content, start);
    }

    /** {@code [^"]*} : sans quantificateur, {@code [^a,b]} peut être une liste de valeurs. */
    private static boolean isQuantifiedClass(String content, int start) {
        int limit = Math.min(content.length() - 1, start + MAX_INDEX);
        for (int index = start + 3; index < limit && !newline(content.charAt(index)); index++) {
            if (content.charAt(index) == ']') return "*+{?".indexOf(content.charAt(index + 1)) >= 0;
        }
        return false;
    }

    /** Accolades de littéraux affectées à un tableau déclaré ({@code x[16] = {"a"}}) ou à un nom au pluriel. */
    private static boolean isLiteralBraceGroup(String content, int start) {
        int first = afterFiller(content, start + 1, null);
        // Rien de lisible dans la borne : le doute fait refuser.
        boolean unread = first < content.length() && first - start > MAX_SECRET_CHARS;
        if (!unread && (first >= content.length() || !Scan.isQuote(content.charAt(first)))) return false;
        int before = start - 1;
        while (before >= 0 && start - before <= MAX_BLANKS && blank(content.charAt(before))) before--;
        if (before < 0 || content.charAt(before) != '=' && content.charAt(before) != ':') return false;
        before--;
        while (before >= 0 && start - before <= MAX_BLANKS
                && (blank(content.charAt(before)) || Scan.isQuote(content.charAt(before)))) before--;
        if (before < 0) return false;
        boolean literals = content.charAt(before) == ']';
        for (String plural : PLURAL_NAMES) {
            literals |= content.regionMatches(true, before + 1 - plural.length(), plural, 0, plural.length());
        }
        if (literals && unread) throw new OversizedSecretException();
        return literals;
    }

    /** Position après les blancs, fins de ligne et commentaires. */
    private static int afterFiller(String content, int from, long[] steps) {
        int limit = Math.min(content.length(), from + MAX_SECRET_CHARS);
        int index = from;
        while (index < limit) {
            char c = content.charAt(index);
            int next;
            if (blank(c) || newline(c)) next = index + 1;
            else if (content.startsWith("/*", index)) next = afterBlockComment(content, index, steps);
            else if (opensComment(content, index)) next = MultilineSecretValue.lineEnd(content, index, limit);
            else break;
            count(steps, next - index);
            index = next;
        }
        return index;
    }

    private static void count(long[] steps, int read) {
        if (steps != null) steps[0] += read;
    }

    private static int afterBlockComment(String content, int start, long[] steps) {
        int limit = Math.min(content.length(), start + MAX_SECRET_CHARS);
        for (int index = start + 2; index + 1 < limit; index++) {
            if (content.charAt(index) == '*' && content.charAt(index + 1) == '/') return index + 2;
        }
        count(steps, limit - start);
        return start + 2;
    }

    /**
     * Vrai pour la seule forme lue sans refus au-delà de la borne : un tableau de routes ou de fonctions
     * affecté à {@code auth}, dont le premier élément est un objet ou un nom suivi d'une virgule.
     */
    private static boolean isRouteList(String content, int open) {
        if (content.charAt(open) != '[') return false;
        int before = open - 1;
        while (before >= 0 && open - before <= MAX_BLANKS && blank(content.charAt(before))) before--;
        if (before < 0 || content.charAt(before) != '=' && content.charAt(before) != ':') return false;
        before--;
        while (before >= 0 && open - before <= MAX_BLANKS
                && (blank(content.charAt(before)) || Scan.isQuote(content.charAt(before)))) before--;
        int name = before + 1 - "auth".length();
        if (name < 0 || !content.regionMatches(true, name, "auth", 0, "auth".length())
                || name > 0 && isIdentifierCharacter(content.charAt(name - 1))) return false;
        int first = afterFiller(content, open + 1, null);
        if (first >= content.length()) return false;
        if (content.charAt(first) == '{') return true;
        int end = first;
        while (end < content.length() && end - first < MAX_SECRET_CHARS && isIdentifierCharacter(content.charAt(end))) end++;
        int after = afterFiller(content, end, null);
        return end > first && after < content.length() && content.charAt(after) == ',';
    }

    /**
     * Fin de la liste ouverte en {@code open} et de ce qui lui est collé, ou {@code -1} quand un tableau de
     * routes dépasse la borne.
     */
    private static int listEnd(String content, int open) {
        char opening = content.charAt(open);
        int close = closing(content, open, opening, opening == '{' ? '}' : ']', null);
        if (close == TOO_LONG) return -1;
        if (close < 0) return MultilineSecretValue.lineEnd(content, open);
        int end = operandEnd(content, close + 1, close + 1);
        if (end < content.length() && content.charAt(end) == '{') {
            int brace = closing(content, end, '{', '}', null);
            if (brace == TOO_LONG) return -1;
            if (brace >= 0) return brace + 1;
        }
        return end;
    }

    /**
     * Position du fermant du groupe ouvert en {@code open}, littéraux et commentaires passés, ou {@code -1}
     * en fin de contenu. Au-delà de {@code MAX_SECRET_CHARS} caractères, le contenu est refusé, sauf pour un
     * tableau de routes qui retourne {@code TOO_LONG}. Une quote sans fermeture sur sa ligne est un caractère
     * ordinaire ({@code hunter'2}).
     */
    private static int closing(String content, int open, char opening, char closer, long[] steps) {
        int depth = 0;
        int index = open;
        int unclosedSingle = 0;
        int unclosedDouble = 0;
        int bound = Math.min(content.length(), open + MAX_SECRET_CHARS);
        /* Une fois un {@code /*} resté sans fin, les suivants ne sont plus cherchés. */
        boolean unterminated = false;
        while (index < content.length()) {
            if (index - open >= MAX_SECRET_CHARS) {
                if (!isRouteList(content, open)) throw new OversizedSecretException();
                return TOO_LONG;
            }
            char c = content.charAt(index);
            if (Scan.isQuote(c) && index >= (c == '"' ? unclosedDouble : unclosedSingle)) {
                int end = index + 1;
                while (end < bound && content.charAt(end) != c && !newline(content.charAt(end))) {
                    end += content.charAt(end) == '\\' ? 2 : 1;
                }
                count(steps, end - index);
                if (end < bound && content.charAt(end) == c) {
                    index = end + 1;
                } else if (end >= bound && bound < content.length()) {
                    index = bound;
                } else {
                    if (c == '"') unclosedDouble = end;
                    else unclosedSingle = end;
                    index++;
                }
                continue;
            }
            if (!unterminated && content.startsWith("/*", index)) {
                int after = afterBlockComment(content, index, steps);
                unterminated = after == index + 2;
                count(steps, after - index);
                index = after;
                continue;
            }
            if (index > open && opensComment(content, index)) {
                int after = MultilineSecretValue.lineEnd(content, index, bound);
                count(steps, after - index);
                index = after;
                continue;
            }
            if (c == opening) depth++;
            if (c == closer && --depth == 0) return index;
            count(steps, 1);
            index++;
        }
        return -1;
    }

    /** {@code #} ou {@code //} précédé d'un blanc, d'une virgule, d'un ouvrant ou d'un début de ligne. */
    private static boolean opensComment(String content, int index) {
        if (content.charAt(index) != '#' && !content.startsWith("//", index)) return false;
        if (index == 0) return true;
        char before = content.charAt(index - 1);
        return blank(before) || before == ',' || before == '[' || before == '{';
    }

    /** Vrai quand un nombre impair d'accents graves précède sur la ligne : celui-ci ferme un extrait cité. */
    private static boolean closesInlineCode(String content, int start) {
        int count = 0;
        for (int i = start - 1; i >= 0 && start - i <= MAX_SECRET_CHARS && !newline(content.charAt(i)); i--) {
            if (content.charAt(i) == '`') count++;
        }
        return (count & 1) == 1;
    }

    /**
     * Masque un littéral entre accents graves jusqu'à sa fermeture non échappée, sur sa ligne ou plus loin ;
     * jusqu'à la fin de la ligne sans fermeture dans le contenu.
     */
    private static int redactBacktick(String content, int start, boolean head, StringBuilder output) {
        int index = start + 1;
        while (index < content.length() && content.charAt(index) != '`') {
            if (index - start > MAX_SECRET_CHARS) {
                if (content.indexOf('`', index) >= 0) throw new OversizedSecretException();
                index = content.length();
                break;
            }
            index += content.charAt(index) == '\\' ? 2 : 1;
        }
        int end = index < content.length()
                ? index + 1 : MultilineSecretValue.lineEnd(content, start);
        int tail = head ? headScalarEnd(content, end) : scalarEnd(content, end, (char) 0);
        return appendMaskedUpTo(content, start, tail, output);
    }

    /** Fin d'une valeur non citée ; la règle de tête de ligne ne masque jamais moins que la lecture ordinaire. */
    private static int unquotedEnd(String content, int start, char enclosing, boolean head) {
        int end = scalarEnd(content, start, enclosing);
        return head ? Math.max(end, headScalarEnd(content, start)) : end;
    }

    /**
     * Fin d'une valeur non citée en tête de ligne : fin de ligne, commentaire, ou virgule et
     * point-virgule qui finissent la ligne ou précèdent une autre paire nom et séparateur.
     */
    private static int headScalarEnd(String text, int start) {
        int end = text.startsWith(REDACTED, start) ? start + REDACTED.length() : start;
        while (end < text.length()) {
            char c = text.charAt(end);
            if (newline(c) || end > start && horizontal(text.charAt(end - 1)) && startsLineComment(text, end)
                    || c == '#' && end == start
                    || (c == ',' || c == ';') && endsHeadValue(text, end + 1)) {
                return end;
            }
            requireWithinLimit(end - start + 1);
            end++;
        }
        return end;
    }

    private static boolean startsLineComment(String text, int index) {
        return text.charAt(index) == '#' || text.startsWith("//", index);
    }

    private static boolean endsHeadValue(String text, int from) {
        int index = skipHorizontal(text, from);
        if (index >= text.length() || newline(text.charAt(index)) || startsLineComment(text, index)) return true;
        char quote = Scan.isQuote(text.charAt(index)) ? text.charAt(index++) : 0;
        int name = index;
        while (index < text.length() && index - name < MAX_PAIR_NAME && Scan.keyCharacter(text.charAt(index))) index++;
        if (index == name) return false;
        if (quote != 0) {
            if (index >= text.length() || text.charAt(index) != quote) return false;
            index++;
        }
        index = skipHorizontal(text, index);
        return index < text.length() && (text.charAt(index) == '=' || text.charAt(index) == ':');
    }

    /** Vrai quand la clé non citée placée en {@code key} est seule en tête de sa ligne. */
    static boolean isHeadKey(String content, int key) {
        int start = key;
        while (start > 0 && key - start <= MAX_HEAD_PREFIX && !newline(content.charAt(start - 1))) start--;
        return key - start <= MAX_HEAD_PREFIX && HEAD_PREFIX.matcher(content).region(start, key).matches();
    }

    /** Vrai quand {@code [begin, end)}, formé de caractères de clé, porte un composant sensible. */
    static boolean isSensitiveKey(String content, int begin, int end) {
        return end > begin && new Scan(content).isSensitive(begin, end);
    }

    /** Fin de la clé placée en {@code begin}, ou {@code begin} quand aucune clé n'y commence. */
    static int keyEnd(String content, int begin) {
        int end = begin;
        if (begin > 0 && Scan.identifierCharacter(content.charAt(begin - 1))) return begin;
        while (end < content.length() && Scan.keyCharacter(content.charAt(end))) end++;
        return end;
    }

    static boolean isQuote(char c) {
        return Scan.isQuote(c);
    }

    static boolean isKeyCharacter(char c) {
        return Scan.keyCharacter(c);
    }

    static boolean isIdentifierCharacter(char c) {
        return Scan.identifierCharacter(c);
    }

    /** Vrai quand {@code expected} se trouve en {@code offset}, casse ASCII ignorée. */
    static boolean asciiEquals(String content, int offset, String expected) {
        return new Scan(content).asciiEquals(offset, expected);
    }

    /**
     * Vrai quand la valeur sans quote englobante placée en {@code start} court jusqu'à {@code lineEnd} ;
     * {@code head} est celle d'une clé seule en tête de ligne.
     */
    static boolean reachesLineEnd(String content, int start, int lineEnd, boolean head) {
        boolean quoted = start < lineEnd && Scan.isQuote(content.charAt(start));
        int end;
        if (quoted) end = quotedEnd(content, start, content.charAt(start));
        else end = unquotedEnd(content, start, (char) 0, head);
        return end >= lineEnd;
    }

    /**
     * Masque une valeur non citée ; les blancs de fin restent visibles. Un appel {@code Nom(…)} ou un
     * transtypage qui porte un littéral cité est masqué avec les littéraux que {@code +} lui relie. Une
     * valeur ouverte en tête de chaîne se prolonge dans les littéraux que {@code +} relie à cette
     * chaîne. Les séparateurs de lignes sont conservés. Retourne la fin de la valeur.
     */
    private static int redactScalar(
            String content, int start, char enclosing, boolean head, StringBuilder output) {
        int literalEnd = content.startsWith("(", start)
                ? castEnd(content, start, enclosing) : literalCallEnd(content, start, enclosing);
        // Conversion Go : password := []byte("…").
        int list = content.startsWith("=", start) ? skipHorizontal(content, start + 1) : -1;
        if (enclosing == 0 && list >= 0 && content.startsWith("[", list) && !content.startsWith(REDACTED, list)
                && !isCodeOrPattern(content, list)) {
            literalEnd = Math.max(literalEnd, listEnd(content, list));
        }
        int end = Math.max(unquotedEnd(content, start, enclosing, head), literalEnd);
        int trimmed = end;
        while (trimmed > start && horizontal(content.charAt(trimmed - 1))) trimmed--;
        output.append(REDACTED);
        MultilineSecretValue.appendNewlines(content, start, trimmed, output);
        output.append(content, trimmed, end);
        if (enclosing == 0 || end >= content.length() || content.charAt(end) != enclosing) return end;
        int chainEnd = concatenationEnd(content, start, end + 1);
        if (chainEnd == end + 1) return end;
        output.append(enclosing);
        appendNewlines(content, end + 1, chainEnd, output);
        return chainEnd;
    }

    /** Fin d'un transtypage suivi d'un littéral cité et de ceux que {@code +} lui relie ; {@code -1} sinon. */
    private static int castEnd(String content, int start, char enclosing) {
        if (enclosing != 0) return -1;
        int end = operandEnd(content, start, start);
        return containsQuote(content, start, end) && !gluedText(content, end)
                ? concatenationEnd(content, start, end) : -1;
    }

    /** Vrai quand un nom est collé derrière la quote qui précède {@code end} : les quotes sont mal appariées. */
    private static boolean gluedText(String content, int end) {
        return end < content.length() && Scan.isQuote(content.charAt(end - 1))
                && (Scan.identifierCharacter(content.charAt(end)) || content.charAt(end) == '$');
    }

    /**
     * Fin de l'appel {@code Nom(…)}, {@code new Nom(…)} ou {@code await Nom(…)} placé en {@code start} quand un de ses
     * arguments contient un littéral cité, parenthèse fermante comprise ; {@code -1} sinon. Une suite
     * de la valeur derrière cette parenthèse ({@code f("a", "b") + "c"}) en fait partie. Le nom peut
     * être générique ({@code Foo<>}), qualifié par {@code ::} et séparé de sa parenthèse par des blancs.
     */
    private static int literalCallEnd(String content, int start, char enclosing) {
        int name = afterCallPrefix(content, start);
        int open = name;
        while (open < content.length() && callNameCharacter(content.charAt(open))) {
            requireWithinLimit(open - start);
            open++;
        }
        if (open == name) return -1;
        open = skipHorizontal(content, open);
        if (open >= content.length() || content.charAt(open) != '(') return -1;
        int stop = parenthesisStop(content, open, enclosing);
        if (!containsQuote(content, open, stop)) return -1;
        if (stop >= content.length() || content.charAt(stop) != ')') return enclosing == 0 ? stop : -1;
        int tailEnd = scalarEnd(content, stop + 1, enclosing);
        int end = hasMoreThanClosers(content, stop + 1, tailEnd) ? tailEnd : stop + 1;
        return enclosing == 0 ? Math.max(end, concatenationEnd(content, start, stop + 1)) : end;
    }

    /** Position après {@code new} ou {@code await} et leurs blancs, ou {@code start}. */
    private static int afterCallPrefix(String content, int start) {
        if (content.startsWith("new ", start)) return skipHorizontal(content, start + 4);
        return content.startsWith("await ", start) ? skipHorizontal(content, start + 6) : start;
    }

    private static boolean callNameCharacter(char c) {
        return operandCharacter(c) || c == ':' || c == '<' || c == '>';
    }

    /**
     * Masque un littéral cité, simple ou triple, et tout ce qui le sépare du dernier littéral que
     * {@code +} lui enchaîne ; les délimiteurs du premier littéral et les séparateurs de lignes sont
     * conservés. Le délimiteur fermant manque au rendu quand le dernier littéral n'est pas refermé.
     * Retourne la fin de l'expression masquée.
     */
    private static int redactQuoted(String content, int start, char quote, StringBuilder output) {
        int open = content.startsWith(String.valueOf(quote).repeat(3), start) ? 3 : 1;
        String delimiter = String.valueOf(quote).repeat(open);
        int end = open == 3 ? tripleEnd(content, start, delimiter) : quotedEnd(content, start, quote);
        boolean closed = content.startsWith(delimiter, end);
        output.append(delimiter).append(REDACTED);
        if (!closed) return end;
        end += open;
        int chainEnd = concatenationEnd(content, start, end);
        if (literalsAreClosed(content, end, chainEnd)) output.append(delimiter);
        appendNewlines(content, end, chainEnd, output);
        return chainEnd;
    }

    /**
     * Fin du dernier opérande porteur d'un littéral cité que {@code +} enchaîne après {@code end}, ou
     * {@code end} sans un tel opérande. Des appels de méthode peuvent suivre {@code end}. Un {@code +}
     * peut finir une ligne ou ouvrir la suivante. Une expression de plus de {@code MAX_SECRET_CHARS}
     * caractères, ou qui contient plus de {@code MAX_BLANKS} blancs de suite sur une ligne, est refusée plutôt que laissée en clair.
     */
    private static int concatenationEnd(String content, int start, int end) {
        int operandEnd = memberCallsEnd(content, start, end);
        if (operandEnd > end && gluedText(content, operandEnd)) return end;
        int last = containsQuote(content, end, operandEnd) ? operandEnd : end;
        boolean overflow = false;
        int plus;
        while (isConcatenation(content, plus = operatorGap(content, operandEnd))) {
            int operand = operatorGap(content, plus + 1);
            int next = operandEnd(content, start, operand);
            boolean opensLine = containsNewline(content, operandEnd, plus);
            if (next == operand || opensAssignment(content, operand, next, opensLine)) return last;
            overflow |= tooManyBlanks(content, operandEnd, plus) || tooManyBlanks(content, plus + 1, operand);
            operandEnd = next;
            if (containsQuote(content, operand, next)) {
                if (overflow) throw new OversizedSecretException();
                requireWithinLimit(next - start - 1);
                last = next;
            }
        }
        return last;
    }

    /** Fin des appels de méthode ({@code .trim()}) placés en {@code end}, ou {@code end} sans appel. */
    private static int memberCallsEnd(String content, int start, int end) {
        boolean member = end + 1 < content.length() && content.charAt(end) == '.'
                && Character.isLetter(content.charAt(end + 1));
        return member ? operandEnd(content, start, end) : end;
    }

    /**
     * Vrai quand l'opérande {@code [from, to)} est la clé d'une autre affectation, comme sur la ligne
     * ajoutée d'un diff ({@code +  "password": "…"}). Un {@code :} ne compte que derrière un {@code +}
     * en tête de ligne ou une clé sensible : il peut sinon finir la branche d'un ternaire.
     */
    private static boolean opensAssignment(String content, int from, int to, boolean opensLine) {
        int separator = skipHorizontal(content, to);
        if (separator >= content.length()) return false;
        char c = content.charAt(separator);
        if (c == '=') return opensLine || !content.startsWith("==", separator);
        return c == ':' && (opensLine || new Scan(content).isSensitiveLiteral(from, to));
    }

    private static boolean containsNewline(String text, int from, int to) {
        for (int i = from; i < to; i++) {
            if (newline(text.charAt(i))) return true;
        }
        return false;
    }

    /** Vrai quand un {@code +} binaire se trouve en {@code index} ({@code ++} et {@code +=} exclus). */
    private static boolean isConcatenation(String content, int index) {
        if (index >= content.length() || content.charAt(index) != '+') return false;
        char next = index + 1 < content.length() ? content.charAt(index + 1) : 0;
        return next != '+' && next != '=';
    }

    /** Position après les blancs, un séparateur de lignes au plus et l'indentation qui le suit. */
    private static int operatorGap(String content, int from) {
        int end = skipHorizontal(content, from);
        int afterNewline = skipNewline(content, end);
        return afterNewline == end ? end : skipHorizontal(content, afterNewline);
    }

    private static boolean tooManyBlanks(String content, int from, int to) {
        return to - from > MAX_BLANKS && skipHorizontal(content, from) == to;
    }

    /**
     * Fin de l'opérande placé en {@code from} : suite de littéraux cités, de noms, et de groupes entre
     * parenthèses ou crochets. Des blancs ne sont admis qu'après {@code new} ou {@code await}, derrière
     * un transtypage et entre un nom et sa parenthèse. Un nom suivi de {@code ://} est le schéma d'une URL, que
     * le masquage des URL doit retrouver entier : il n'en fait pas partie. Retourne {@code from} quand
     * rien ne s'y trouve.
     */
    private static int operandEnd(String content, int start, int from) {
        int first = afterCallPrefix(content, from);
        int end = first;
        int next;
        while (end < content.length() && (next = afterOperandPart(content, first, end)) > end) {
            end = next;
            boolean lineEnd = end >= content.length() || newline(content.charAt(end));
            if (!lineEnd) requireWithinLimit(end - start - 1);
        }
        if (content.startsWith("://", end)) {
            while (end > from && operandCharacter(content.charAt(end - 1))) end--;
        }
        return end;
    }

    /** Position après l'élément d'opérande placé en {@code index}, ou {@code index} quand l'opérande finit là. */
    private static int afterOperandPart(String content, int first, int index) {
        char c = content.charAt(index);
        if (Scan.isQuote(c)) {
            boolean separateLiteral = index > first && closesGroup(content.charAt(index - 1));
            return separateLiteral ? index : afterQuoted(content, index, c);
        }
        if (c == '(' || c == '[') return afterGroup(content, first, index);
        if (operandCharacter(c)) {
            boolean separateName = c != '.' && index > first && closesOperand(content.charAt(index - 1));
            return separateName ? index : index + 1;
        }
        if (!horizontal(c) || index == first || !operandCharacter(content.charAt(index - 1))) return index;
        int open = skipHorizontal(content, index);
        return content.startsWith("(", open) ? open : index;
    }

    /** Position après le groupe ouvert en {@code index}, blancs compris derrière un transtypage, ou fin de sa ligne. */
    private static int afterGroup(String content, int first, int index) {
        int stop = groupStop(content, index);
        if (stop >= content.length() || newline(content.charAt(stop))) return stop;
        boolean cast = index == first && !containsQuote(content, index, stop);
        return cast ? skipHorizontal(content, stop + 1) : stop + 1;
    }

    /** Position du fermant du groupe ouvert en {@code start}, ou de la fin de sa ligne. */
    private static int groupStop(String content, int start) {
        int depth = 0;
        int index = start;
        while (index < content.length() && !newline(content.charAt(index))) {
            requireWithinLimit(index - start);
            char c = content.charAt(index);
            if (Scan.isQuote(c)) {
                index = afterQuoted(content, index, c);
                continue;
            }
            if (c == '(' || c == '[') depth++;
            if ((c == ')' || c == ']') && --depth == 0) return index;
            index++;
        }
        return index;
    }

    /** Un nom collé derrière un littéral ou un groupe n'en est pas la suite : il peut ouvrir une affectation. */
    private static boolean closesOperand(char c) {
        return Scan.isQuote(c) || closesGroup(c);
    }

    private static boolean closesGroup(char c) {
        return c == ')' || c == ']';
    }

    private static boolean operandCharacter(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$' || c == '.';
    }

    private static boolean containsQuote(String text, int from, int to) {
        for (int i = from; i < to; i++) {
            if (Scan.isQuote(text.charAt(i))) return true;
        }
        return false;
    }

    private static boolean literalsAreClosed(String content, int from, int to) {
        int index = from;
        while (index < to) {
            char c = content.charAt(index);
            if (Scan.isQuote(c)) {
                index = quotedEnd(content, index, c);
                if (index >= to) return false;
            }
            index++;
        }
        return true;
    }

    /** Recopie les seuls séparateurs de lignes de {@code [from, to)} : les ranges persistés ne bougent pas. */
    private static void appendNewlines(String text, int from, int to, StringBuilder output) {
        for (int i = from; i < to; i++) {
            if (newline(text.charAt(i))) output.append(text.charAt(i));
        }
    }

    /**
     * Masque une valeur ouverte par {@code (} jusqu'à la parenthèse correspondante de sa ligne, ou
     * jusqu'à la fin de la ligne ; les parenthèses d'ouverture et de fermeture sont conservées. Les
     * parenthèses des littéraux cités ne comptent pas. Quand la valeur non citée de la même position
     * se prolonge au-delà de la parenthèse ({@code password = (String) "x";}), toute cette étendue est
     * masquée, sans conserver les parenthèses : la zone masquée couvre toujours celle de la v11. Les
     * littéraux que {@code +} relie à la parenthèse fermante sont masqués avec elle.
     */
    private static int redactParenthesized(String content, int start, char enclosing, StringBuilder output) {
        int stop = parenthesisStop(content, start, enclosing);
        boolean closed = stop < content.length() && content.charAt(stop) == ')';
        int index = closed ? stop + 1 : stop;
        int tailEnd = scalarEnd(content, start, enclosing);
        if (tailEnd > index && hasMoreThanClosers(content, index, tailEnd)) {
            return redactScalar(content, start, enclosing, false, output);
        }
        output.append('(').append(REDACTED);
        if (closed) output.append(')');
        if (!closed || enclosing != 0) return index;
        int chainEnd = concatenationEnd(content, start, index);
        appendNewlines(content, index, chainEnd, output);
        return chainEnd;
    }

    /**
     * Position de la {@code )} qui ferme la parenthèse ouverte en {@code start}, ou de l'arrêt (fin de
     * ligne, quote englobante, fin du texte) quand elle n'est pas refermée. Les parenthèses des
     * littéraux cités ne comptent pas.
     */
    private static int parenthesisStop(String content, int start, char enclosing) {
        int depth = 1;
        int index = start + 1;
        while (index < content.length() && !endsParenthesizedValue(content, start, index, enclosing)) {
            requireWithinLimit(index - start);
            char c = content.charAt(index);
            if (Scan.isQuote(c)) {
                index = afterQuoted(content, index, c);
            } else if (c == ')' && depth == 1) {
                return index;
            } else {
                if (c == '(') depth++;
                else if (c == ')') depth--;
                index++;
            }
        }
        return index;
    }

    private static boolean endsParenthesizedValue(String content, int start, int index, char enclosing) {
        char c = content.charAt(index);
        return newline(c) || enclosing != 0 && c == enclosing && !escapedAt(content, start, index);
    }

    /** Fin d'un littéral cité, délimiteur fermant compris quand la ligne le contient. */
    private static int afterQuoted(String content, int start, char quote) {
        int end = quotedEnd(content, start, quote);
        return end < content.length() && content.charAt(end) == quote ? end + 1 : end;
    }

    /** Vrai quand {@code [from, to)} contient autre chose que des blancs et des parenthèses fermantes. */
    private static boolean hasMoreThanClosers(String text, int from, int to) {
        for (int i = from; i < to; i++) {
            char c = text.charAt(i);
            if (c != ')' && !horizontal(c)) return true;
        }
        return false;
    }

    /** Vrai quand un nombre impair de barres obliques inverses précède {@code index} dans la valeur. */
    private static boolean escapedAt(String text, int start, int index) {
        int slashes = 0;
        for (int i = index - 1; i > start && text.charAt(i) == '\\'; i--) slashes++;
        return (slashes & 1) == 1;
    }

    /** Position de lecture du texte : clés, séparateurs et formes d'appel, sans regex récursive. */
    private static final class Scan {
        private final String text;
        /** Quote ouvrante de la chaîne qui encadre la clé de la dernière valeur trouvée, ou 0. */
        char enclosingQuote;
        /** Position d'une quote ouvrante dont la clé n'était pas refermée, pour la reprise. */
        private int reexamined = -1;
        private char reexaminedQuote;
        /** Position à examiner ensuite, mise à jour par {@link #examine(int)}. */
        private int next;
        /** Vrai quand une suite de blancs de la forme examinée dépasse {@code MAX_BLANKS}. */
        private boolean blankOverflow;
        /** Début de la clé non citée de la dernière valeur trouvée derrière {@code :} ou {@code =}, sinon -1. */
        int unquotedKey = -1;

        Scan(String text) {
            this.text = text;
        }

        /** Les noms composites sont parcourus sans répétition regex récursive ni copie de sous-chaîne. */
        int nextValueStart(int from) {
            enclosingQuote = 0;
            unquotedKey = -1;
            next = from;
            while (next < text.length()) {
                int value = examine(next);
                if (value >= 0) return value;
            }
            return -1;
        }

        /**
         * Examine la position {@code cursor} : retourne le début d'une valeur sensible, ou {@code -1} en
         * fixant {@code next} à la position suivante.
         */
        private int examine(int cursor) {
            blankOverflow = false;
            char first = text.charAt(cursor);
            boolean quoted = isQuote(first);
            if (!startsKey(cursor, first, quoted)) {
                next = cursor + 1;
                return -1;
            }
            int begin = quoted ? cursor + 1 : cursor;
            int end = keyEnd(begin);
            if (quoted && (end >= text.length() || text.charAt(end) != first)) {
                // La quote n'entoure pas la clé : elle ouvre une chaîne dont la clé est le
                // début. Elle est réexaminée comme clé non citée, une position plus loin.
                reexamined = begin;
                reexaminedQuote = first;
                next = cursor + 1;
                return -1;
            }
            int afterKey = quoted ? end + 1 : end;
            next = Math.max(cursor + 1, afterKey);
            int value = valueStart(cursor, quoted, begin, end);
            if (value < 0) return -1;
            if (blankOverflow) {
                // Une forme reconnue séparée de sa clé par plus de MAX_BLANKS blancs : refuser le contenu
                // plutôt que laisser la valeur en clair, sauf si la valeur est vide. Une valeur vide
                // derrière trop de blancs n'est pas masquée : la sortie reste inchangée, donc stable à
                // une seconde passe (un marqueur ajouté serait lu comme une valeur au second passage).
                if (!emptyValueAt(quoted, begin, value)) throw new OversizedSecretException();
                next = value;
                return -1;
            }
            return acceptValue(quoted, begin, value);
        }

        /**
         * Vrai quand la valeur est vide : fin du texte, fin de ligne, commentaire {@code #} précédé d'un
         * blanc (comme {@code endsScalar}) ou quote qui referme la chaîne englobant la clé.
         */
        private boolean emptyValueAt(boolean quoted, int begin, int value) {
            if (value >= text.length() || newline(text.charAt(value))) return true;
            char c = text.charAt(value);
            if (c == '#') return value > 0 && horizontal(text.charAt(value - 1));
            return !quoted && begin == reexamined && c == reexaminedQuote;
        }

        /** Vrai quand {@code cursor} peut commencer une clé : quote ou caractère de clé, hors milieu d'identifiant. */
        private boolean startsKey(int cursor, char first, boolean quoted) {
            if (!quoted && !keyCharacter(first)) return false;
            return cursor == 0 || !identifierCharacter(text.charAt(cursor - 1));
        }

        /** Début de la valeur de la clé {@code [begin, end)}, ou {@code -1}. */
        private int valueStart(int cursor, boolean quoted, int begin, int end) {
            boolean sensitiveKey = end > begin && isSensitive(begin, end);
            if (!quoted) {
                int constant = constantKeyValueStart(begin, end);
                return constant >= 0 ? constant : unquotedKeyValueStart(begin, end, sensitiveKey);
            }
            return sensitiveKey ? quotedKeyValueStart(cursor, end + 1) : -1;
        }

        /**
         * Suite de blancs d'une forme reconnue, sans plafond : une suite de plus de {@code MAX_BLANKS}
         * blancs est signalée par {@code blankOverflow}, qui fait refuser la forme si elle se confirme.
         */
        private int structuralBlanks(int from) {
            int end = from;
            while (end < text.length() && horizontal(text.charAt(end))) end++;
            if (end - from > MAX_BLANKS) blankOverflow = true;
            return end;
        }

        /** Valeur trouvée : vide (chaîne refermée juste après la clé) ou à masquer. */
        private int acceptValue(boolean quoted, int begin, int value) {
            char enclosing = !quoted && begin == reexamined ? reexaminedQuote : 0;
            if (enclosing != 0 && value < text.length() && text.charAt(value) == enclosing) {
                // La chaîne se ferme juste après la clé ("Authorization: " + header) : valeur vide.
                next = value;
                return -1;
            }
            enclosingQuote = enclosing;
            return value;
        }

        private int keyEnd(int begin) {
            int end = begin;
            while (end < text.length() && keyCharacter(text.charAt(end))) end++;
            return end;
        }

        /**
         * Vrai quand la clé {@code [begin, end)} contient un composant sensible comme segment entier
         * (début de clé ou séparateur avant, fin de clé ou séparateur après) ou comme derniers segments
         * camelCase (transition d'une minuscule vers une majuscule avant).
         */
        private boolean isSensitive(int begin, int end) {
            for (int position = begin; position < end; position++) {
                boolean segmentStart = position == begin || isSeparator(text.charAt(position - 1));
                if ((segmentStart || camelTransition(begin, position)) && componentAt(position, end)) return true;
            }
            return false;
        }

        private boolean camelTransition(int begin, int position) {
            if (position <= begin) return false;
            char before = text.charAt(position - 1);
            char at = text.charAt(position);
            return before >= 'a' && before <= 'z' && at >= 'A' && at <= 'Z';
        }

        private boolean componentAt(int position, int end) {
            for (String component : COMPONENTS) {
                int stop = position + component.length();
                if (stop <= end && (stop == end || isSeparator(text.charAt(stop))) && asciiEquals(position, component)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Second argument littéral d'un appel reconnu dont le premier argument est une constante
         * ({@code PASSWORD_KEY}, {@code Constants.DB_PASSWORD}) au dernier segment sensible, ou {@code -1}.
         */
        private int constantKeyValueStart(int begin, int end) {
            int comma = skipHorizontal(text, end);
            if (comma >= text.length() || text.charAt(comma) != ',') return -1;
            int segment = end;
            while (segment > begin && text.charAt(segment - 1) != '.') segment--;
            if (!isSensitive(segment, end) || !isSecretCall(begin)) return -1;
            structuralBlanks(end);
            return literalValue(argumentStart(comma + 1));
        }

        /** Début d'un argument sur la ligne de sa virgule ou sur la suivante, dont l'indentation est libre. */
        private int argumentStart(int from) {
            int end = structuralBlanks(from);
            int afterNewline = skipNewline(text, end);
            return afterNewline == end ? end : skipHorizontal(text, afterNewline);
        }

        /**
         * Vrai pour le préfixe d'espace de noms d'un élément fermé sur sa ligne
         * ({@code <token:Name>x</token:Name>}) : ce n'est pas une affectation.
         */
        private boolean isPrefixOfElementName(int begin, int colon) {
            boolean closingTag = begin >= 2 && text.startsWith("</", begin - 2);
            if (text.charAt(colon) != ':' || !closingTag && (begin == 0 || text.charAt(begin - 1) != '<')) return false;
            // Seul l'élément Name garde son préfixe : la règle ne distingue pas un nom d'élément d'une valeur.
            int end = colon + 5;
            if (!text.startsWith("Name>", colon + 1)) return false;
            if (closingTag) return true;
            int lineEnd = MultilineSecretValue.lineEnd(text, end);
            String closing = "</" + text.substring(begin, end + 1);
            return end - begin <= MAX_PAIR_NAME && text.substring(end + 1, Math.min(lineEnd, end + 1 + MAX_SECRET_CHARS))
                    .contains(closing);
        }

        /** Valeur après une clé non citée : {@code :} ou {@code =}, ou littéral SQL après un mot-clé. */
        private int unquotedKeyValueStart(int begin, int end, boolean sensitiveKey) {
            int separator = structuralBlanks(end);
            if (sensitiveKey && separator < text.length()
                    && (text.charAt(separator) == ':' || text.charAt(separator) == '=')) {
                if (isPrefixOfElementName(begin, separator)) return -1;
                unquotedKey = begin;
                return structuralBlanks(separator + 1);
            }
            int declared = sensitiveKey ? declaredValueStart(begin, end, separator) : -1;
            if (declared >= 0) {
                return declared;
            }
            if (sensitiveKey && end - begin == PASSWORD.length() && asciiEquals(begin, PASSWORD)) {
                int literal = sqlLiteral(end);
                return literal >= 0 ? literal : setPasswordValue(begin, end);
            }
            if (end - begin == "PasswordAuthentication".length() && asciiEquals(begin, "PasswordAuthentication")) {
                return passwordAuthenticationSecret(end);
            }
            if (end - begin == "identified".length() && asciiEquals(begin, "identified")) {
                int by = structuralBlanks(end);
                if (by > end && asciiEquals(by, "by")) return sqlLiteral(by + 2);
            }
            return -1;
        }

        /**
         * Littéral cité affecté par {@code =} derrière un indice de tableau ({@code password[16] = "…"}) ou
         * un type d'un mot ({@code password string = "…"}), ou {@code -1}.
         */
        private int declaredValueStart(int begin, int end, int separator) {
            // Un nom d'élément XML suivi d'un attribut n'est pas une déclaration.
            int open = begin;
            while (open > 0 && begin - open < MAX_PAIR_NAME
                    && (keyCharacter(text.charAt(open - 1)) || text.charAt(open - 1) == ':')) {
                open--;
            }
            if (open > 0 && text.charAt(open - 1) == '<') return -1;
            int index = separator;
            if (index < text.length() && text.charAt(index) == '[') {
                while (index < text.length() && index - separator <= MAX_INDEX && text.charAt(index) != ']'
                        && !newline(text.charAt(index))) index++;
                if (index >= text.length() || text.charAt(index) != ']') return -1;
                index++;
            } else if (separator > end) {
                while (index < text.length() && index - separator <= MAX_INDEX
                        && (text.charAt(index) == '*' || text.charAt(index) == '&')) index++;
                if (index >= text.length() || !asciiLetter(text.charAt(index))) return -1;
            } else {
                return -1;
            }
            // Type d'un mot, seul ou derrière [] ({@code []string}).
            while (index < text.length() && index - separator <= MAX_INDEX && keyCharacter(text.charAt(index))) index++;
            int equals = skipHorizontal(text, index);
            if (equals >= text.length() || text.charAt(equals) != '=' || text.startsWith("==", equals)) return -1;
            int value = skipHorizontal(text, equals + 1);
            if (value < text.length() && (text.charAt(value) == '`' || text.startsWith("[]", value)
                    || text.charAt(value) == '{' && quoteAt(skipHorizontal(text, value + 1)) >= 0)) {
                return value;
            }
            return quoteAt(value);
        }

        /**
         * Valeur après une clé citée sensible : {@code :} ou {@code =} ; {@code ]} puis {@code =} pour un
         * indice ({@code config["password"] = …}) ; second argument littéral d'un appel reconnu par
         * {@link #isSecretCall} dont la clé est le premier argument ; littéral après l'infixe Kotlin {@code to}.
         */
        private int quotedKeyValueStart(int quotePosition, int afterKey) {
            int separator = structuralBlanks(afterKey);
            if (separator >= text.length()) return -1;
            char c = text.charAt(separator);
            if (c == ':' || c == '=') return structuralBlanks(separator + 1);
            if (c == ']' && quotePosition > 0 && text.charAt(quotePosition - 1) == '[') {
                int equals = structuralBlanks(separator + 1);
                return equals < text.length() && text.charAt(equals) == '=' ? structuralBlanks(equals + 1) : -1;
            }
            if (c == ',' && isSecretCall(quotePosition)) {
                return literalValue(argumentStart(separator + 1));
            }
            if (separator > afterKey && text.startsWith("to", separator)) {
                int literal = structuralBlanks(separator + 2);
                return literal > separator + 2 ? literalValue(literal) : -1;
            }
            return -1;
        }

        /** {@code index} quand un littéral cité s'y trouve et n'est pas lui-même une clé, sinon {@code -1}. */
        private int literalValue(int index) {
            if (quoteAt(index) < 0) return -1;
            int separator = skipHorizontal(text, afterQuoted(text, index, text.charAt(index)));
            boolean key = separator < text.length()
                    && (text.charAt(separator) == ':' || text.charAt(separator) == '=');
            return key ? -1 : index;
        }

        /** {@code index} quand une quote s'y trouve, sinon {@code -1}. */
        private int quoteAt(int index) {
            return index < text.length() && isQuote(text.charAt(index)) ? index : -1;
        }

        /**
         * Vrai quand l'argument est le premier de {@code put(}, {@code putIfAbsent(}, {@code setProperty(},
         * {@code setenv(} ou {@code Map.entry(}.
         */
        private boolean isSecretCall(int argumentPosition) {
            int index = argumentPosition - 1;
            while (index >= 0 && horizontal(text.charAt(index))) index--;
            if (index < 0 || text.charAt(index) != '(') return false;
            if (argumentPosition - index - 1 > MAX_BLANKS) blankOverflow = true;
            int nameEnd = index;
            int nameStart = nameEnd;
            while (nameStart > 0 && nameEnd - nameStart <= MAX_CALL_NAME && asciiLetter(text.charAt(nameStart - 1))) {
                nameStart--;
            }
            if (nameStart > 0 && (Character.isLetterOrDigit(text.charAt(nameStart - 1)) || text.charAt(nameStart - 1) == '_')) {
                return false;
            }
            return isSecretCallName(nameStart, nameEnd - nameStart);
        }

        private boolean isSecretCallName(int start, int length) {
            return switch (length) {
                case 3 -> asciiEquals(start, "put");
                case 5 -> asciiEquals(start - 4, "Map.entry");
                case 6 -> asciiEquals(start, "setenv");
                case 11 -> asciiEquals(start, "setProperty") || asciiEquals(start, "putIfAbsent");
                default -> false;
            };
        }

        /**
         * Mot de passe littéral de {@code new PasswordAuthentication(utilisateur, "…".toCharArray())} :
         * second argument, quand c'est un littéral cité, derrière un premier argument littéral ou un
         * identifiant d'au plus {@code MAX_SECRET_CHARS} caractères (au-delà, le contenu est refusé).
         */
        private int passwordAuthenticationSecret(int afterName) {
            int open = structuralBlanks(afterName);
            if (open >= text.length() || text.charAt(open) != '(') return -1;
            int argument = structuralBlanks(open + 1);
            if (argument >= text.length()) return -1;
            int end = literalArgumentEnd(argument);
            if (end == UNCLOSED_LITERAL) return -1;
            if (end < 0) end = firstArgumentEnd(argument);
            if (end < 0) return -1;
            int comma = structuralBlanks(end);
            if (comma >= text.length() || text.charAt(comma) != ',') return -1;
            return quoteAt(structuralBlanks(comma + 1));
        }

        /**
         * Fin d'un premier argument littéral suivi d'une virgule (position de la virgule), {@code -1}
         * sans littéral ou sans virgule, {@code UNCLOSED_LITERAL} quand le littéral n'est pas refermé.
         */
        private int literalArgumentEnd(int argument) {
            char first = text.charAt(argument);
            if (!isQuote(first)) return -1;
            int end = quotedEnd(text, argument, first);
            if (end >= text.length() || text.charAt(end) != first) return UNCLOSED_LITERAL;
            int comma = structuralBlanks(end + 1);
            return comma < text.length() && text.charAt(comma) == ',' ? comma : -1;
        }

        /**
         * Fin d'un premier argument non littéral, appels imbriqués et littéraux compris, ou {@code -1} :
         * la virgule de premier niveau doit se trouver sur la ligne, dans les {@code MAX_SECRET_CHARS}
         * caractères de l'argument ; un littéral cité se referme dans cette même fenêtre. Un argument
         * plus long est refusé ({@link OversizedSecretException}), jamais laissé en clair.
         */
        private int firstArgumentEnd(int from) {
            int limit = Math.min(text.length(), from + MAX_SECRET_CHARS + 1);
            int depth = 0;
            int index = from;
            while (index >= 0 && index < limit) {
                char c = text.charAt(index);
                if (newline(c)) return -1;
                if (isQuote(c)) {
                    index = afterLiteral(index, limit);
                } else if (depth == 0 && (c == ',' || c == ')')) {
                    return index;
                } else {
                    depth += nesting(c);
                    index++;
                }
            }
            requireWindowNotExceeded(index, limit);
            return index < 0 || index >= limit ? -1 : index;
        }

        private static int nesting(char c) {
            if (c == '(') return 1;
            return c == ')' ? -1 : 0;
        }

        /**
         * Position après le littéral qui commence en {@code index} dans la fenêtre {@code limit}, ou
         * {@code -1} ; le littéral qui dépasse la fenêtre fait refuser le contenu.
         */
        private int afterLiteral(int index, int limit) {
            char quote = text.charAt(index);
            int close = index + 1;
            while (close < limit && text.charAt(close) != quote && !newline(text.charAt(close))) close++;
            requireWindowNotExceeded(close, limit);
            return close < limit && text.charAt(close) == quote ? close + 1 : -1;
        }

        /** Refuse le contenu quand la fenêtre de {@code MAX_SECRET_CHARS + 1} caractères est épuisée avant la fin du texte. */
        private void requireWindowNotExceeded(int index, int limit) {
            if (index >= limit && limit < text.length()) throw new OversizedSecretException();
        }

        /**
         * Littéral entre apostrophes séparé de {@code from} par au moins un blanc, préfixe PostgreSQL
         * {@code E} admis, ou {@code -1}.
         */
        private int sqlLiteral(int from) {
            int literal = structuralBlanks(from);
            if (literal == from) return -1;
            if (asciiEquals(literal, "E'")) return gluedLiteral(literal + 1) ? -1 : literalValue(literal + 1);
            return literal < text.length() && text.charAt(literal) == '\'' ? literal : -1;
        }

        /**
         * Valeur littérale, ou appel qui en porte une ({@code PASSWORD('…')}), derrière le {@code =} de
         * {@code SET PASSWORD FOR compte = …} ; {@code -1} pour toute autre suite du mot {@code PASSWORD}.
         */
        private int setPasswordValue(int begin, int end) {
            int account = structuralBlanks(end);
            int name = skipHorizontal(text, account + 3);
            if (account == end || name == account + 3 || !asciiEquals(account, "for") || !followsSet(begin)) return -1;
            int equals = accountEnd(name);
            if (equals < 0) return -1;
            int value = structuralBlanks(equals + 1);
            if (asciiEquals(value, "E'")) value++;
            if (quoteAt(value) >= 0) return gluedLiteral(value) ? -1 : literalValue(value);
            return literalCallEnd(text, value, (char) 0) >= 0 ? value : -1;
        }

        private boolean gluedLiteral(int literal) {
            return gluedText(text, afterQuoted(text, literal, text.charAt(literal)));
        }

        /** Vrai quand le mot {@code SET} précède {@code begin} sur la ligne. */
        private boolean followsSet(int begin) {
            int index = begin;
            while (index > 0 && horizontal(text.charAt(index - 1))) index--;
            return index < begin && asciiEquals(index - 3, "set")
                    && (index == 3 || !identifierCharacter(text.charAt(index - 4)));
        }

        /**
         * Position du {@code =} qui suit un compte SQL ({@code nom}, {@code 'nom'@'hôte'},
         * {@code CURRENT_USER()}) sur sa ligne, ou {@code -1}. Un nom de clé sensible collé au {@code =}
         * est une affectation, que le balayage ordinaire masque en entier. Tout autre texte est rendu au balayage
         * ordinaire, qui y cherche ses propres affectations.
         */
        private int accountEnd(int from) {
            int name = skipHorizontal(text, from);
            int index = accountName(name, from);
            if (index < 0) return -1;
            boolean sensitiveName = isSensitiveName(name, index);
            if (text.startsWith("()", index)) index += 2;
            index = skipHorizontal(text, index);
            if (index < text.length() && text.charAt(index) == '@') {
                name = skipHorizontal(text, index + 1);
                index = accountName(name, from);
                if (index < 0) return -1;
                sensitiveName = isSensitiveName(name, index);
                index = skipHorizontal(text, index);
            }
            if (sensitiveName) return -1;
            return index < text.length() && text.charAt(index) == '=' ? index : -1;
        }

        /**
         * Fin du nom, cité ou non, placé en {@code start}, ou {@code -1} sans nom. Un nom cité qui
         * contient {@code =}, ou {@code :} hors d'une adresse IPv6, peut porter une affectation : refusé.
         */
        private int accountName(int start, int from) {
            if (start >= text.length()) return -1;
            char quote = text.charAt(start);
            if (isQuote(quote)) {
                int end = quotedEnd(text, start, quote);
                requireWithinLimit(end - from);
                boolean closed = end < text.length() && text.charAt(end) == quote;
                return closed && !mayHoldAssignment(start + 1, end) ? end + 1 : -1;
            }
            int end = start;
            while (end < text.length() && accountCharacter(text.charAt(end))) {
                requireWithinLimit(end - from);
                end++;
            }
            return end == start ? -1 : end;
        }

        /** Vrai quand le nom, cité ou non, est une clé sensible. */
        private boolean isSensitiveName(int start, int end) {
            return isQuote(text.charAt(start)) ? isSensitive(start + 1, end - 1) : isSensitive(start, end);
        }

        /** Vrai quand {@code [start, end)} est un seul littéral cité, au contenu de clé sensible. */
        private boolean isSensitiveLiteral(int start, int end) {
            char quote = text.charAt(start);
            return isQuote(quote) && quotedEnd(text, start, quote) == end - 1 && isSensitive(start + 1, end - 1);
        }

        private boolean mayHoldAssignment(int from, int to) {
            boolean colon = false;
            boolean address = true;
            for (int i = from; i < to; i++) {
                char c = text.charAt(i);
                if (c == '=') return true;
                colon |= c == ':';
                address &= c == ':' || c == '.' || c == '%' || Character.digit(c, 16) >= 0;
            }
            return colon && !address;
        }

        private static boolean accountCharacter(char c) {
            return identifierCharacter(c) || c == '$' || c == '%' || c == '`';
        }

        /** Comparaison ASCII sans tenir compte de la casse, comme {@code (?i)} sans {@code UNICODE_CASE}. */
        private boolean asciiEquals(int offset, String expected) {
            if (offset < 0 || offset + expected.length() > text.length()) return false;
            for (int i = 0; i < expected.length(); i++) {
                if (asciiLower(text.charAt(offset + i)) != asciiLower(expected.charAt(i))) return false;
            }
            return true;
        }

        static boolean isQuote(char c) {
            return c == '\'' || c == '"';
        }

        private static boolean isSeparator(char c) {
            return c == '_' || c == '.' || c == '-';
        }

        private static char asciiLower(char c) {
            return c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c;
        }

        private static boolean asciiLetter(char c) {
            return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
        }

        private static boolean keyCharacter(char c) {
            return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || isSeparator(c);
        }

        private static boolean identifierCharacter(char c) {
            return Character.isLetterOrDigit(c) || isSeparator(c);
        }
    }

    /**
     * Groupes {@code {}, {@code [} et {@code (} ouverts avant une position, comptés en une seule passe vers
     * l'avant. Littéraux et commentaires sont passés ; un doute compte comme un groupe ouvert.
     */
    static final class GroupDepth {
        private final String text;
        private int position;
        private int depth;
        /** Fin de la ligne où une apostrophe, puis un guillemet, n'a trouvé aucune fermeture. */
        private int unclosedSingle;
        private int unclosedDouble;
        /** Caractères examinés, pour vérifier que le coût reste linéaire. */
        long steps;

        GroupDepth(String text) {
            this.text = text;
        }

        boolean openBefore(int limit) {
            while (position < limit) {
                advance();
            }
            return depth > 0;
        }

        void skipTo(int index) {
            position = Math.max(position, index);
        }

        private void advance() {
            char c = text.charAt(position);
            steps++;
            if (Scan.isQuote(c) && position >= (c == '"' ? unclosedDouble : unclosedSingle)
                    && (position == 0 || !Character.isLetterOrDigit(text.charAt(position - 1)))) {
                int close = position + 1;
                while (close < text.length() && text.charAt(close) != c && !newline(text.charAt(close))) {
                    close += text.charAt(close) == '\\' ? 2 : 1;
                    steps++;
                }
                if (close < text.length() && text.charAt(close) == c) {
                    position = close + 1;
                    return;
                }
                // Les quotes suivantes de la ligne sont échappées : les relire serait quadratique.
                if (c == '"') unclosedDouble = close;
                else unclosedSingle = close;
            } else if (opensComment(text, position)) {
                position = MultilineSecretValue.lineEnd(text, position);
                return;
            }
            if (c == '{' || c == '[' || c == '(') depth++;
            else if ((c == '}' || c == ']' || c == ')') && depth > 0) depth--;
            position++;
        }
    }

    private static String[] components() {
        List<String> result = new ArrayList<>();
        for (String[] words : COMPONENT_WORDS) {
            join(words, 1, words[0], result);
        }
        return result.toArray(new String[0]);
    }

    /** Ajoute chaque écriture d'un composant : rien, {@code _} ou {@code -} entre deux mots. */
    private static void join(String[] words, int next, String prefix, List<String> result) {
        if (next == words.length) {
            result.add(prefix);
            return;
        }
        for (String separator : new String[] {"", "_", "-"}) {
            join(words, next + 1, prefix + separator + words[next], result);
        }
    }

    static int skipHorizontal(String text, int start) {
        int end = start;
        while (end < text.length() && horizontal(text.charAt(end))) end++;
        return end;
    }

    /** Position après le séparateur de lignes ({@code LF}, {@code CRLF} ou {@code CR}) placé en {@code index}, sinon {@code index}. */
    static int skipNewline(String text, int index) {
        if (index >= text.length() || !newline(text.charAt(index))) return index;
        return text.startsWith("\r\n", index) ? index + 2 : index + 1;
    }

    private static int quotedEnd(String text, int start, char quote) {
        boolean escaped = false;
        int end = start + 1;
        while (end < text.length()) {
            char c = text.charAt(end);
            if (newline(c)) return end;
            if (!escaped && c == quote) {
                // YAML représente également une apostrophe par deux apostrophes.
                if (quote != '\'' || end + 1 == text.length() || text.charAt(end + 1) != '\'') return end;
                requireWithinLimit(end + 1 - start);
                end += 2;
                continue;
            }
            requireWithinLimit(end - start);
            escaped = !escaped && c == '\\';
            end++;
        }
        return end;
    }

    /** Fin d'un littéral triple-quoté : le même délimiteur non échappé de la ligne, sinon la fin de ligne. */
    private static int tripleEnd(String text, int start, String delimiter) {
        boolean escaped = false;
        int end = start + delimiter.length();
        while (end < text.length()) {
            char c = text.charAt(end);
            if (newline(c)) return end;
            if (!escaped && text.startsWith(delimiter, end)) return end;
            requireWithinLimit(end - start);
            escaped = !escaped && c == '\\';
            end++;
        }
        return end;
    }

    /**
     * Fin d'une valeur non citée : virgule, accolade, crochet, point-virgule, commentaire ou fin de
     * ligne, et, pour une clé trouvée en tête d'une chaîne, la quote non échappée qui la ferme
     * (une apostrophe doublée ne ferme pas une chaîne entre apostrophes). Un {@code [REDACTED]} déjà
     * posé est traversé en entier.
     */
    private static int scalarEnd(String text, int start, char enclosing) {
        int end = text.startsWith(REDACTED, start) ? start + REDACTED.length() : start;
        boolean escaped = false;
        while (end < text.length()) {
            char c = text.charAt(end);
            if (c == '[' && text.startsWith(REDACTED, end)) {
                // Une valeur déjà masquée par une passe précédente reste un bloc : son ] ne termine pas la valeur.
                end += REDACTED.length();
                escaped = false;
            } else if (isDoubledApostrophe(text, end, enclosing, escaped)) {
                // Une apostrophe doublée reste dans une chaîne YAML entre apostrophes.
                requireWithinLimit(end + 2 - start);
                end += 2;
            } else if (endsScalar(text, start, end, enclosing, escaped)) {
                return end;
            } else {
                requireWithinLimit(end - start + 1);
                escaped = !escaped && c == '\\';
                end++;
            }
        }
        return end;
    }

    private static boolean isDoubledApostrophe(String text, int index, char enclosing, boolean escaped) {
        return enclosing == '\'' && text.charAt(index) == '\'' && !escaped
                && index + 1 < text.length() && text.charAt(index + 1) == '\'';
    }

    private static boolean endsScalar(String text, int start, int index, char enclosing, boolean escaped) {
        char c = text.charAt(index);
        if (newline(c) || c == ',' || c == '}' || c == ']' || c == ';') return true;
        if (c == '#' && (index == start || horizontal(text.charAt(index - 1)))) return true;
        return enclosing != 0 && c == enclosing && !escaped;
    }

    static boolean horizontal(char c) { return c == ' ' || c == '\t'; }

    /** Blanc horizontal ou séparateur de lignes. */
    static boolean blank(char c) { return horizontal(c) || newline(c); }

    static boolean newline(char c) { return c == '\r' || c == '\n'; }

    static void requireWithinLimit(int length) {
        if (length > MAX_SECRET_CHARS) {
            // Refuser le contenu entier évite de publier le suffixe d'un secret trop long.
            throw new OversizedSecretException();
        }
    }
}
