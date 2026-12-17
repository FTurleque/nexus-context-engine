package com.nexus.security;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Scan linéaire des affectations sensibles, limité à une ligne et 4096 caractères par valeur.
 *
 * <p>Formes reconnues : clé non citée ou citée suivie de {@code :} ou {@code =}, clé placée en tête
 * d'une chaîne citée ({@code "POSTGRES_PASSWORD=…"}), clé camelCase, indice cité
 * ({@code config["password"] =}), second argument littéral de {@code put}, {@code setProperty} et
 * {@code setenv}, mot de passe littéral de {@code new PasswordAuthentication(…)}, et littéral SQL
 * après {@code IDENTIFIED BY} ou {@code PASSWORD}. Une valeur est un
 * scalaire, un littéral cité (simple ou triple), prolongé par chaque {@code + "littéral"} de sa ligne,
 * ou une expression entre parenthèses. Chaque position est examinée un nombre borné de fois.</p>
 */
final class SecretAssignmentScanner {
    private static final int MAX_SECRET_CHARS = 4096;
    private static final String REDACTED = "[REDACTED]";
    /**
     * Composants de clé sensibles. {@code account_key} et {@code shared_access_key} couvrent les
     * chaînes de connexion Azure ({@code AccountKey=}, {@code SharedAccessKey=}).
     */
    private static final String SENSITIVE_COMPONENTS = "api[_-]?key|access[_-]?token|auth[_-]?token|"
            + "client[_-]?secret|secret[_-]?access[_-]?key|shared[_-]?access[_-]?key|access[_-]?key|"
            + "account[_-]?key|private[_-]?key|secret[_-]?key|"
            + "pgpassword|password|passwd|pwd|pass|secret|token|auth|credentials|authorization";
    /**
     * Composant sensible compris comme segment entier délimité par {@code _ . -}, pour ne pas viser
     * {@code tokenizer}, {@code author} ou {@code max_tokens} : à toute position de la clé, comme
     * {@code password_hint}.
     */
    private static final Pattern SENSITIVE_KEY_COMPONENT = Pattern.compile(
            "(?i)(?:^|[_.-])(?:" + SENSITIVE_COMPONENTS + ")(?=$|[_.-])");
    /**
     * Composant sensible formé des derniers segments camelCase de la clé ({@code dbPassword},
     * {@code jwtSecret}, {@code awsSecretAccessKey}) : il commence à une transition d'une minuscule
     * vers une majuscule et se termine avec la clé ou avant un séparateur. Un composant suivi d'un
     * autre segment camelCase ({@code passwordHint}) ne rend pas la clé sensible, et une suite
     * majuscule ({@code DBPassword}) n'est pas une transition.
     */
    private static final Pattern CAMEL_KEY_COMPONENT = Pattern.compile(
            "(?<=[a-z])(?=[A-Z])(?i:(?:" + SENSITIVE_COMPONENTS + "))(?=$|[_.-])");
    /** Plus long nom d'appel reconnu pour le second argument ({@code setProperty}). */
    private static final int MAX_CALL_NAME = 11;
    private static final int MAX_BLANKS = 32;
    /** Longueur maximale d'un premier argument non littéral de {@code PasswordAuthentication}. */
    private static final int MAX_FIRST_ARGUMENT = 256;

    private SecretAssignmentScanner() { }

    static String redact(String content) {
        Scan scan = new Scan(content);
        StringBuilder output = new StringBuilder(content.length());
        int cursor = 0;
        int start;
        while ((start = scan.nextValueStart(cursor)) >= 0) {
            output.append(content, cursor, start);
            char first = start < content.length() ? content.charAt(start) : 0;
            if (first == '\'' || first == '"') {
                cursor = redactQuoted(content, start, first, output);
            } else if (first == '(') {
                cursor = redactParenthesized(content, start, scan.enclosingQuote, output);
            } else {
                cursor = redactScalar(content, start, scan.enclosingQuote, output);
            }
        }
        return output.append(content, cursor, content.length()).toString();
    }

    /** Masque une valeur non citée ; les blancs de fin restent visibles. Retourne la fin de la valeur. */
    private static int redactScalar(String content, int start, char enclosing, StringBuilder output) {
        int end = scalarEnd(content, start, enclosing);
        int trimmed = end;
        while (trimmed > start && horizontal(content.charAt(trimmed - 1))) trimmed--;
        output.append(REDACTED).append(content, trimmed, end);
        return end;
    }

    /**
     * Masque un littéral cité, simple ou triple, et les littéraux que {@code +} lui enchaîne sur la
     * ligne ; les délimiteurs du premier littéral sont conservés. Retourne la fin de l'expression.
     */
    private static int redactQuoted(String content, int start, char quote, StringBuilder output) {
        int open = content.startsWith(String.valueOf(quote).repeat(3), start) ? 3 : 1;
        String delimiter = String.valueOf(quote).repeat(open);
        int end = open == 3 ? tripleEnd(content, start, delimiter) : quotedEnd(content, start, quote);
        boolean closed = content.startsWith(delimiter, end);
        if (closed) end += open;
        while (closed) {
            int plus = skipHorizontal(content, end);
            if (plus >= content.length() || content.charAt(plus) != '+') break;
            int literal = skipHorizontal(content, plus + 1);
            char next = literal < content.length() ? content.charAt(literal) : 0;
            if (next != '\'' && next != '"') break;
            int literalEnd = quotedEnd(content, literal, next);
            requireWithinLimit(literalEnd - start);
            closed = literalEnd < content.length() && content.charAt(literalEnd) == next;
            end = closed ? literalEnd + 1 : literalEnd;
        }
        output.append(delimiter).append(REDACTED);
        if (closed) output.append(delimiter);
        return end;
    }

    /**
     * Masque une valeur ouverte par {@code (} jusqu'à la parenthèse correspondante de sa ligne, ou
     * jusqu'à la fin de la ligne ; les parenthèses d'ouverture et de fermeture sont conservées. Les
     * parenthèses des littéraux cités ne comptent pas. Quand la valeur non citée de la même position
     * se prolonge au-delà de la parenthèse ({@code password = (String) "x";}), toute cette étendue est
     * masquée, sans conserver les parenthèses : la zone masquée couvre toujours celle de la v11.
     */
    private static int redactParenthesized(String content, int start, char enclosing, StringBuilder output) {
        int depth = 1;
        int index = start + 1;
        boolean closed = false;
        while (index < content.length()) {
            char c = content.charAt(index);
            if (newline(c) || enclosing != 0 && c == enclosing && !escapedAt(content, start, index)) break;
            requireWithinLimit(index - start);
            if (c == '\'' || c == '"') {
                index = quotedEnd(content, index, c);
                if (index < content.length() && content.charAt(index) == c) index++;
                continue;
            }
            if (c == '(') {
                depth++;
            } else if (c == ')' && --depth == 0) {
                closed = true;
                break;
            }
            index++;
        }
        if (closed) index++;
        int tailEnd = scalarEnd(content, start, enclosing);
        if (tailEnd > index && hasMoreThanClosers(content, index, tailEnd)) {
            return redactScalar(content, start, enclosing, output);
        }
        output.append('(').append(REDACTED);
        if (closed) output.append(')');
        return index;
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
        private final Matcher sensitive;
        private final Matcher camel;
        /** Quote ouvrante de la chaîne qui encadre la clé de la dernière valeur trouvée, ou 0. */
        char enclosingQuote;
        /** Position d'une quote ouvrante dont la clé n'était pas refermée, pour la reprise. */
        private int reexamined = -1;
        private char reexaminedQuote;

        Scan(String text) {
            this.text = text;
            this.sensitive = SENSITIVE_KEY_COMPONENT.matcher(text);
            this.camel = CAMEL_KEY_COMPONENT.matcher(text);
        }

        /** Les noms composites sont parcourus sans répétition regex récursive ni copie de sous-chaîne. */
        int nextValueStart(int from) {
            int cursor = from;
            enclosingQuote = 0;
            while (cursor < text.length()) {
                char first = text.charAt(cursor);
                boolean quoted = first == '\'' || first == '"';
                if ((!quoted && !keyCharacter(first))
                        || (cursor > 0 && identifierCharacter(text.charAt(cursor - 1)))) {
                    cursor++;
                    continue;
                }
                int begin = quoted ? cursor + 1 : cursor;
                int end = begin;
                while (end < text.length() && keyCharacter(text.charAt(end))) end++;
                int afterKey = end;
                if (quoted) {
                    if (end >= text.length() || text.charAt(end) != first) {
                        // La quote n'entoure pas la clé : elle ouvre une chaîne dont la clé est le
                        // début. Elle est réexaminée comme clé non citée, une position plus loin.
                        reexamined = begin;
                        reexaminedQuote = first;
                        cursor++;
                        continue;
                    }
                    afterKey++;
                }
                boolean sensitiveKey = end > begin && isSensitive(begin, end);
                int value = quoted
                        ? (sensitiveKey ? quotedKeyValueStart(cursor, afterKey) : -1)
                        : unquotedKeyValueStart(begin, end, sensitiveKey);
                if (value >= 0) {
                    char enclosing = !quoted && begin == reexamined ? reexaminedQuote : 0;
                    if (enclosing != 0 && value < text.length() && text.charAt(value) == enclosing) {
                        // La chaîne se ferme juste après la clé ("Authorization: " + header) : valeur vide.
                        cursor = value;
                        continue;
                    }
                    enclosingQuote = enclosing;
                    return value;
                }
                cursor = Math.max(cursor + 1, afterKey);
            }
            return -1;
        }

        private boolean isSensitive(int begin, int end) {
            return sensitive.region(begin, end).find() || camel.region(begin, end).find();
        }

        /** Valeur après une clé non citée : {@code :} ou {@code =}, ou littéral SQL après un mot-clé. */
        private int unquotedKeyValueStart(int begin, int end, boolean sensitiveKey) {
            int separator = skipHorizontal(text, end);
            if (sensitiveKey && separator < text.length()
                    && (text.charAt(separator) == ':' || text.charAt(separator) == '=')) {
                return skipHorizontal(text, separator + 1);
            }
            if (sensitiveKey && end - begin == "password".length() && asciiEquals(begin, "password")) {
                return sqlLiteral(end);
            }
            if (end - begin == "PasswordAuthentication".length() && asciiEquals(begin, "PasswordAuthentication")) {
                return passwordAuthenticationSecret(end);
            }
            if (end - begin == "identified".length() && asciiEquals(begin, "identified")) {
                int by = skipHorizontal(text, end);
                if (by > end && asciiEquals(by, "by")) return sqlLiteral(by + 2);
            }
            return -1;
        }

        /**
         * Valeur après une clé citée sensible : {@code :} ou {@code =} ; {@code ]} puis {@code =} pour un
         * indice ({@code config["password"] = …}) ; second argument littéral d'un appel
         * {@code put}, {@code setProperty} ou {@code setenv} dont la clé est le premier argument.
         */
        private int quotedKeyValueStart(int quotePosition, int afterKey) {
            int separator = skipHorizontal(text, afterKey);
            if (separator >= text.length()) return -1;
            char c = text.charAt(separator);
            if (c == ':' || c == '=') return skipHorizontal(text, separator + 1);
            if (c == ']' && quotePosition > 0 && text.charAt(quotePosition - 1) == '[') {
                int equals = skipHorizontal(text, separator + 1);
                if (equals < text.length() && text.charAt(equals) == '=') return skipHorizontal(text, equals + 1);
                return -1;
            }
            if (c == ',' && isSecretCall(quotePosition)) {
                int second = skipHorizontal(text, separator + 1);
                char quote = second < text.length() ? text.charAt(second) : 0;
                return quote == '\'' || quote == '"' ? second : -1;
            }
            return -1;
        }

        /** Vrai quand la quote est le premier argument de {@code put(}, {@code setProperty(} ou {@code setenv(}. */
        private boolean isSecretCall(int quotePosition) {
            int index = quotePosition - 1;
            while (index >= 0 && horizontal(text.charAt(index)) && quotePosition - index <= MAX_BLANKS) index--;
            if (index < 0 || text.charAt(index) != '(') return false;
            int nameEnd = index;
            int nameStart = nameEnd;
            while (nameStart > 0 && nameEnd - nameStart <= MAX_CALL_NAME && asciiLetter(text.charAt(nameStart - 1))) {
                nameStart--;
            }
            int length = nameEnd - nameStart;
            if (nameStart > 0 && (Character.isLetterOrDigit(text.charAt(nameStart - 1)) || text.charAt(nameStart - 1) == '_')) {
                return false;
            }
            return length == 3 && asciiEquals(nameStart, "put")
                    || length == 6 && asciiEquals(nameStart, "setenv")
                    || length == 11 && asciiEquals(nameStart, "setProperty");
        }

        /**
         * Mot de passe littéral de {@code new PasswordAuthentication(utilisateur, "…".toCharArray())} :
         * second argument, quand c'est un littéral cité, derrière un premier argument littéral ou un
         * identifiant d'au plus 256 caractères ({@code MAX_FIRST_ARGUMENT}).
         */
        private int passwordAuthenticationSecret(int afterName) {
            int index = skipHorizontal(text, afterName);
            if (index >= text.length() || text.charAt(index) != '(') return -1;
            index = skipHorizontal(text, index + 1);
            if (index >= text.length()) return -1;
            char first = text.charAt(index);
            int argument = index;
            if (first == '\'' || first == '"') {
                int end = quotedEnd(text, index, first);
                if (end >= text.length() || text.charAt(end) != first) return -1;
                index = skipHorizontal(text, end + 1);
                if (index >= text.length() || text.charAt(index) != ',') index = -1;
            } else {
                index = -1;
            }
            if (index < 0) {
                index = firstArgumentEnd(argument);
                if (index < 0) return -1;
            }
            index = skipHorizontal(text, index);
            if (index >= text.length() || text.charAt(index) != ',') return -1;
            int second = skipHorizontal(text, index + 1);
            char quote = second < text.length() ? text.charAt(second) : 0;
            return quote == '\'' || quote == '"' ? second : -1;
        }

        /**
         * Fin d'un premier argument non littéral, appels imbriqués et littéraux compris, ou {@code -1} :
         * la virgule de premier niveau doit se trouver dans les {@code MAX_FIRST_ARGUMENT} caractères
         * de la ligne ; un littéral cité se referme dans cette même fenêtre.
         */
        private int firstArgumentEnd(int from) {
            int limit = Math.min(text.length(), from + MAX_FIRST_ARGUMENT);
            int depth = 0;
            int index = from;
            while (index < limit) {
                char c = text.charAt(index);
                if (newline(c)) return -1;
                if (c == '"' || c == '\'') {
                    int close = index + 1;
                    while (close < limit && text.charAt(close) != c && !newline(text.charAt(close))) close++;
                    if (close >= limit || text.charAt(close) != c) return -1;
                    index = close + 1;
                    continue;
                }
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    if (depth == 0) return index;
                    depth--;
                } else if (c == ',' && depth == 0) {
                    return index;
                }
                index++;
            }
            return index;
        }

        /** Littéral entre apostrophes séparé de {@code from} par au moins un blanc, ou {@code -1}. */
        private int sqlLiteral(int from) {
            int literal = skipHorizontal(text, from);
            return literal > from && literal < text.length() && text.charAt(literal) == '\'' ? literal : -1;
        }

        /** Comparaison ASCII sans tenir compte de la casse, comme {@code (?i)} sans {@code UNICODE_CASE}. */
        private boolean asciiEquals(int offset, String expected) {
            if (offset < 0 || offset + expected.length() > text.length()) return false;
            for (int i = 0; i < expected.length(); i++) {
                if (asciiLower(text.charAt(offset + i)) != asciiLower(expected.charAt(i))) return false;
            }
            return true;
        }
    }

    private static char asciiLower(char c) {
        return c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c;
    }

    private static boolean asciiLetter(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
    }

    private static int skipHorizontal(String text, int start) {
        int end = start;
        while (end < text.length() && end - start < MAX_BLANKS && horizontal(text.charAt(end))) end++;
        return end;
    }

    private static boolean keyCharacter(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                || c == '_' || c == '.' || c == '-';
    }

    private static boolean identifierCharacter(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '.' || c == '-';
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
                continue;
            }
            // Une apostrophe doublée reste dans une chaîne YAML entre apostrophes.
            if (enclosing == '\'' && c == '\'' && !escaped && end + 1 < text.length() && text.charAt(end + 1) == '\'') {
                requireWithinLimit(end + 2 - start);
                end += 2;
                continue;
            }
            if (newline(c) || c == ',' || c == '}' || c == ']' || c == ';'
                    || (c == '#' && (end == start || horizontal(text.charAt(end - 1))))
                    || (enclosing != 0 && c == enclosing && !escaped)) break;
            requireWithinLimit(end - start + 1);
            escaped = !escaped && c == '\\';
            end++;
        }
        return end;
    }

    private static boolean horizontal(char c) { return c == ' ' || c == '\t'; }

    private static boolean newline(char c) { return c == '\r' || c == '\n'; }

    private static void requireWithinLimit(int length) {
        if (length > MAX_SECRET_CHARS) {
            // Refuser le contenu entier évite de publier le suffixe d'un secret trop long.
            throw new OversizedSecretException();
        }
    }
}
