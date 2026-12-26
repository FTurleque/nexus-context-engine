package com.nexus.security;

import java.util.HashSet;
import java.util.Set;

import static com.nexus.security.MultilineSecretValue.lineEnd;
import static com.nexus.security.SecretAssignmentScanner.isKeyCharacter;
import static com.nexus.security.SecretAssignmentScanner.isSensitiveKey;
import static com.nexus.security.SecretAssignmentScanner.newline;
import static com.nexus.security.SecretAssignmentScanner.skipHorizontal;

/**
 * Paires nom et valeur : quand une entrée {@code name} ou {@code key} porte une clé sensible, la valeur de
 * l'entrée {@code value} du même objet, de la même entrée de liste ou du même élément XML est masquée,
 * dans les deux ordres. La passe lit un texte déjà redigé et ne fait que le masquer davantage. Le texte
 * entre deux entrées successives n'est lu qu'une fois.
 */
final class NamedValueSecretScanner {
    private static final String VALUE = "value";
    /** Caractères qui peuvent précéder une clé en tête de ligne : retrait, signe de diff, tiret de liste, ouvrants, quote. */
    private static final String LEADING_CHARACTERS = " \t+-{[,\"'";

    /**
     * Entrée {@code name}, {@code key} ou {@code value} : clé en {@code key}, valeur dans
     * {@code [value, end)}. {@code column} vaut {@code -1} quand la clé n'ouvre pas sa ligne ;
     * {@code item} signale un tiret de liste devant elle, {@code tag} une balise XML ouverte.
     */
    private record Entry(String keyword, int key, int value, int end, int column, boolean item,
            boolean quotedKey, boolean tag) {
        boolean holdsValue() {
            return VALUE.equals(keyword);
        }
    }

    private final String text;
    private final StringBuilder output;
    private final MultilineSecretValue values;
    private int copied;
    /** Vrai entre {@code <nom} et {@code >}. */
    private boolean insideTag;
    private int lineStart;
    /** Vrai tant que seuls des caractères de tête ont été lus sur la ligne. */
    private boolean leading = true;
    /** Mots-clés de nom déjà lus dans l'objet courant : un second {@code name} ouvre un autre objet. */
    private final Set<String> names = new HashSet<>();
    /** Vrai quand un nom de l'objet courant est sensible. */
    private boolean secret;
    /** Dernière valeur de l'objet courant, tant qu'elle n'est pas masquée. */
    private Entry unmaskedValue;
    /** Fin des lignes où une apostrophe, puis un guillemet, n'a plus de fermeture. */
    private int unclosedApostrophe;
    private int unclosedQuote;

    private NamedValueSecretScanner(String text) {
        this.text = text;
        this.output = new StringBuilder(text.length());
        this.values = new MultilineSecretValue(text);
    }

    static String redact(String text) {
        return new NamedValueSecretScanner(text).scan();
    }

    private String scan() {
        Entry previous = null;
        int cursor = 0;
        while (cursor < text.length()) {
            Entry entry = entryAt(cursor);
            if (entry == null) {
                trackPosition(cursor);
                cursor++;
                continue;
            }
            leading = false;
            join(previous, entry);
            previous = entry;
            cursor = Math.max(entry.key() + 1, entry.value());
        }
        return copied == 0 ? text : output.append(text, copied, text.length()).toString();
    }

    /** Rattache l'entrée à l'objet courant, ou en ouvre un, puis masque la valeur de l'objet si son nom est sensible. */
    private void join(Entry previous, Entry entry) {
        boolean repeated = previous != null && names.contains(entry.keyword());
        if (previous == null || repeated || !sameObject(previous, entry)) {
            names.clear();
            secret = false;
            unmaskedValue = null;
        }
        if (entry.holdsValue()) {
            unmaskedValue = entry;
        } else {
            names.add(entry.keyword());
            secret |= namesSecret(entry);
        }
        if (secret && unmaskedValue != null) {
            mask(unmaskedValue);
            unmaskedValue = null;
        }
    }

    private void trackPosition(int index) {
        char c = text.charAt(index);
        if (newline(c)) {
            lineStart = index + 1;
            leading = true;
        } else {
            leading &= LEADING_CHARACTERS.indexOf(c) >= 0;
        }
        if (c == '>') insideTag = false;
        if (c == '<' && index + 1 < text.length() && Character.isLetter(text.charAt(index + 1))) insideTag = true;
    }

    /** Entrée dont la clé commence en {@code index}, ou {@code null}. Une valeur vide ne forme pas d'entrée. */
    private Entry entryAt(int index) {
        String keyword = keywordAt(index);
        if (keyword == null) return null;
        int end = index + keyword.length();
        boolean quotedKey = index > 0 && isQuote(text.charAt(index - 1));
        if (quotedKey) {
            if (end >= text.length() || text.charAt(end) != text.charAt(index - 1)) return null;
            end++;
        }
        int separator = skipHorizontal(text, end);
        if (separator >= text.length() || text.charAt(separator) != ':' && text.charAt(separator) != '=') return null;
        int value = skipHorizontal(text, separator + 1);
        if (value >= text.length() || newline(text.charAt(value)) || text.charAt(value) == '#') return null;
        int column = leading ? index - lineStart : -1;
        return new Entry(keyword, index, value, valueEnd(value), column,
                column >= 0 && isListItem(index), quotedKey, insideTag && text.charAt(separator) == '=');
    }

    /** Mot {@code name}, {@code key} ou {@code value} isolé en {@code index}, ou {@code null}. */
    private String keywordAt(int index) {
        String keyword = switch (text.charAt(index)) {
            case 'n', 'N' -> "name";
            case 'k', 'K' -> "key";
            case 'v', 'V' -> VALUE;
            default -> null;
        };
        if (keyword == null || !SecretAssignmentScanner.asciiEquals(text, index, keyword)) return null;
        int end = index + keyword.length();
        boolean isolated = end >= text.length() || !isKeyCharacter(text.charAt(end));
        boolean diffSign = index == lineStart + 1 && text.charAt(lineStart) == '-';
        boolean starts = index == 0 || diffSign || !SecretAssignmentScanner.isIdentifierCharacter(text.charAt(index - 1));
        return isolated && starts ? keyword : null;
    }

    /**
     * Vrai quand un tiret de liste précède la clé. Un {@code -} en première colonne suivi de deux blancs
     * ou plus est le signe d'une ligne supprimée d'un diff.
     */
    private boolean isListItem(int key) {
        int from = lineStart;
        boolean sign = text.startsWith("-  ", from) || text.startsWith("+", from);
        if (sign) from++;
        for (int index = from; index + 1 < key; index++) {
            if (text.charAt(index) == '-' && SecretAssignmentScanner.horizontal(text.charAt(index + 1))) return true;
        }
        return false;
    }

    /** Fin de la valeur, sans borne de longueur : elle ne sert qu'à lire le nom et le texte qui sépare deux entrées. */
    private int valueEnd(int value) {
        char first = text.charAt(value);
        if (isQuote(first)) return afterLiteral(value);
        int end = value;
        while (end < text.length() && !SecretAssignmentScanner.blank(text.charAt(end))
                && ",;{}[]<>".indexOf(text.charAt(end)) < 0) end++;
        return end;
    }

    /**
     * Position après le littéral ouvert en {@code start}, ou {@code start + 1} quand sa ligne ne le referme
     * pas. Une ligne sans fermeture n'est pas relue pour les quotes suivantes de même sorte.
     */
    private int afterLiteral(int start) {
        char quote = text.charAt(start);
        if (start < (quote == '"' ? unclosedQuote : unclosedApostrophe)) return start + 1;
        boolean escaped = false;
        int index = start + 1;
        while (index < text.length() && !newline(text.charAt(index))) {
            char c = text.charAt(index);
            if (c == quote && !escaped) return index + 1;
            escaped = !escaped && c == '\\';
            index++;
        }
        if (quote == '"') unclosedQuote = index;
        else unclosedApostrophe = index;
        return start + 1;
    }

    /**
     * Vrai quand la valeur du nom est une clé sensible, comme {@code DB_PASSWORD} ou {@code /app/db_password} ;
     * un texte à plusieurs mots n'est pas une clé.
     */
    private boolean namesSecret(Entry name) {
        boolean quoted = isQuote(text.charAt(name.value()));
        int from = quoted ? name.value() + 1 : name.value();
        int to = quoted && name.end() > from ? name.end() - 1 : name.end();
        for (int index = from; index < to; index++) {
            if (SecretAssignmentScanner.blank(text.charAt(index))) return false;
        }
        int key = to;
        while (key > from && isKeyCharacter(text.charAt(key - 1))) key--;
        return isSensitiveKey(text, key, to);
    }

    /**
     * Vrai quand les deux entrées successives appartiennent au même objet : aucun crochet ni accolade ne
     * se ferme ou ne reste ouvert entre elles et, si elles sont sur des lignes différentes, elles sont dans
     * la même balise, dans un objet JSON, ou au même retrait dans la même entrée de liste.
     */
    private boolean sameObject(Entry first, Entry second) {
        int depth = 0;
        int shallowest = Integer.MAX_VALUE;
        boolean markup = false;
        boolean lines = false;
        int index = first.end();
        while (index < second.key()) {
            char c = text.charAt(index);
            if (isQuote(c)) {
                index = Math.min(second.key(), afterLiteral(index));
                continue;
            }
            if (newline(c)) {
                lines = true;
                shallowest = Math.min(shallowest, indentation(index + 1));
            }
            markup |= c == '<' || c == '>';
            depth += nesting(c);
            if (depth < 0) return false;
            index++;
        }
        if (depth != 0) return false;
        if (first.tag() || !lines) return !markup;
        if (second.item()) return false;
        boolean flow = text.startsWith(",", skipHorizontal(text, first.end()));
        return flow || first.column() >= 0 && first.column() == second.column() && shallowest >= first.column();
    }

    private static int nesting(char c) {
        if (c == '{' || c == '[' || c == '(') return 1;
        return c == '}' || c == ']' || c == ')' ? -1 : 0;
    }

    /** Retrait de la ligne placée en {@code from}, signe de diff compris ; une ligne vide n'a pas de retrait. */
    private int indentation(int from) {
        int first = skipHorizontal(text, MultilineSecretValue.afterDiffSign(text, from));
        boolean empty = first >= text.length() || newline(text.charAt(first));
        return empty ? Integer.MAX_VALUE : first - from;
    }

    private void mask(Entry entry) {
        // Déjà couverte par le masque d'une valeur précédente.
        if (entry.value() < copied) return;
        output.append(text, copied, entry.value());
        if (isBlockScalar(entry)) {
            output.append("[REDACTED]");
            copied = scalarLineEnd(entry.value());
            SecretAssignmentScanner.requireWithinLimit(copied - entry.value());
            return;
        }
        int column = entry.column() >= 0 ? entry.column() : Integer.MAX_VALUE;
        copied = DeploymentSecretScanner.appendMaskedValue(text, entry.value(), column, values, output);
    }

    /** Scalaire YAML non cité, seul sur sa ligne : virgules et crochets en font partie. */
    private boolean isBlockScalar(Entry entry) {
        if (entry.column() < 0 || entry.quotedKey() || values.bodyAt(entry.value(), entry.column()) != null) return false;
        boolean flow = text.substring(lineStartOf(entry), entry.key()).indexOf('{') >= 0;
        boolean yaml = text.charAt(skipHorizontal(text, entry.key() + VALUE.length())) == ':';
        return yaml && !flow && !isQuote(text.charAt(entry.value()));
    }

    private static int lineStartOf(Entry entry) {
        return entry.key() - entry.column();
    }

    /** Fin de ligne ou début du commentaire, blancs de fin exclus. */
    private int scalarLineEnd(int value) {
        int end = value;
        int lineEnd = lineEnd(text, value);
        while (end < lineEnd && !(text.charAt(end) == '#' && SecretAssignmentScanner.horizontal(text.charAt(end - 1)))) end++;
        while (end > value && SecretAssignmentScanner.horizontal(text.charAt(end - 1))) end--;
        return end;
    }

    private static boolean isQuote(char c) {
        return c == '"' || c == '\'';
    }
}
