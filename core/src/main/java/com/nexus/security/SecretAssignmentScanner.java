package com.nexus.security;

import java.util.ArrayList;
import java.util.List;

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
    private static final String KEY = "key";
    private static final String ACCESS = "access";
    private static final String SECRET = "secret";
    private static final String TOKEN = "token";
    private static final String AUTH = "auth";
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
        {SECRET}, {TOKEN}, {AUTH}, {"credentials"}, {"authorization"}};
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
    /** Résultat de {@code literalArgumentEnd} pour un littéral non refermé. */
    private static final int UNCLOSED_LITERAL = -2;

    private SecretAssignmentScanner() { }

    static String redact(String content) {
        Scan scan = new Scan(content);
        StringBuilder output = new StringBuilder(content.length());
        int cursor = 0;
        int start;
        while ((start = scan.nextValueStart(cursor)) >= 0) {
            output.append(content, cursor, start);
            char first = start < content.length() ? content.charAt(start) : 0;
            cursor = switch (first) {
                case '\'', '"' -> redactQuoted(content, start, first, output);
                case '(' -> redactParenthesized(content, start, scan.enclosingQuote, output);
                default -> redactScalar(content, start, scan.enclosingQuote, output);
            };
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
        int literal;
        while (closed && (literal = concatenatedLiteral(content, end)) >= 0) {
            char next = content.charAt(literal);
            int literalEnd = quotedEnd(content, literal, next);
            requireWithinLimit(literalEnd - start);
            closed = literalEnd < content.length() && content.charAt(literalEnd) == next;
            end = closed ? literalEnd + 1 : literalEnd;
        }
        output.append(delimiter).append(REDACTED);
        if (closed) output.append(delimiter);
        return end;
    }

    /** Début du littéral cité qu'un {@code +} de la ligne enchaîne après {@code end}, ou {@code -1}. */
    private static int concatenatedLiteral(String content, int end) {
        int plus = skipHorizontal(content, end);
        if (plus >= content.length() || content.charAt(plus) != '+') return -1;
        int literal = skipHorizontal(content, plus + 1);
        if (literal >= content.length() || !Scan.isQuote(content.charAt(literal))) return -1;
        // Une concaténation séparée par plus de MAX_BLANKS blancs est refusée plutôt que laissée en clair.
        if (plus - end > MAX_BLANKS || literal - plus - 1 > MAX_BLANKS) throw new OversizedSecretException();
        return literal;
    }

    /**
     * Masque une valeur ouverte par {@code (} jusqu'à la parenthèse correspondante de sa ligne, ou
     * jusqu'à la fin de la ligne ; les parenthèses d'ouverture et de fermeture sont conservées. Les
     * parenthèses des littéraux cités ne comptent pas. Quand la valeur non citée de la même position
     * se prolonge au-delà de la parenthèse ({@code password = (String) "x";}), toute cette étendue est
     * masquée, sans conserver les parenthèses : la zone masquée couvre toujours celle de la v11.
     */
    private static int redactParenthesized(String content, int start, char enclosing, StringBuilder output) {
        int stop = parenthesisStop(content, start, enclosing);
        boolean closed = stop < content.length() && content.charAt(stop) == ')';
        int index = closed ? stop + 1 : stop;
        int tailEnd = scalarEnd(content, start, enclosing);
        if (tailEnd > index && hasMoreThanClosers(content, index, tailEnd)) {
            return redactScalar(content, start, enclosing, output);
        }
        output.append('(').append(REDACTED);
        if (closed) output.append(')');
        return index;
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

        Scan(String text) {
            this.text = text;
        }

        /** Les noms composites sont parcourus sans répétition regex récursive ni copie de sous-chaîne. */
        int nextValueStart(int from) {
            enclosingQuote = 0;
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
                // plutôt que laisser la valeur en clair.
                throw new OversizedSecretException();
            }
            return acceptValue(quoted, begin, value);
        }

        /** Vrai quand {@code cursor} peut commencer une clé : quote ou caractère de clé, hors milieu d'identifiant. */
        private boolean startsKey(int cursor, char first, boolean quoted) {
            if (!quoted && !keyCharacter(first)) return false;
            return cursor == 0 || !identifierCharacter(text.charAt(cursor - 1));
        }

        /** Début de la valeur de la clé {@code [begin, end)}, ou {@code -1}. */
        private int valueStart(int cursor, boolean quoted, int begin, int end) {
            boolean sensitiveKey = end > begin && isSensitive(begin, end);
            if (!quoted) return unquotedKeyValueStart(begin, end, sensitiveKey);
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

        /** Valeur après une clé non citée : {@code :} ou {@code =}, ou littéral SQL après un mot-clé. */
        private int unquotedKeyValueStart(int begin, int end, boolean sensitiveKey) {
            int separator = structuralBlanks(end);
            if (sensitiveKey && separator < text.length()
                    && (text.charAt(separator) == ':' || text.charAt(separator) == '=')) {
                return structuralBlanks(separator + 1);
            }
            if (sensitiveKey && end - begin == PASSWORD.length() && asciiEquals(begin, PASSWORD)) {
                return sqlLiteral(end);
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
         * Valeur après une clé citée sensible : {@code :} ou {@code =} ; {@code ]} puis {@code =} pour un
         * indice ({@code config["password"] = …}) ; second argument littéral d'un appel
         * {@code put}, {@code setProperty} ou {@code setenv} dont la clé est le premier argument.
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
                return quoteAt(structuralBlanks(separator + 1));
            }
            return -1;
        }

        /** {@code index} quand une quote s'y trouve, sinon {@code -1}. */
        private int quoteAt(int index) {
            return index < text.length() && isQuote(text.charAt(index)) ? index : -1;
        }

        /** Vrai quand la quote est le premier argument de {@code put(}, {@code setProperty(} ou {@code setenv(}. */
        private boolean isSecretCall(int quotePosition) {
            int index = quotePosition - 1;
            while (index >= 0 && horizontal(text.charAt(index))) index--;
            if (index < 0 || text.charAt(index) != '(') return false;
            if (quotePosition - index - 1 > MAX_BLANKS) blankOverflow = true;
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

        /** Littéral entre apostrophes séparé de {@code from} par au moins un blanc, ou {@code -1}. */
        private int sqlLiteral(int from) {
            int literal = structuralBlanks(from);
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

    private static int skipHorizontal(String text, int start) {
        int end = start;
        while (end < text.length() && horizontal(text.charAt(end))) end++;
        return end;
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
            } else if (opensNestedLiteral(text, start, end)) {
                // Une quote qui suit « = » ou « : » ouvre une valeur citée : elle ne ferme pas la chaîne
                // englobante et ses virgules, « # » et « ; » ne terminent pas le scalaire.
                end = afterNestedLiteral(text, end);
                requireWithinLimit(end - start);
                escaped = false;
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

    /**
     * Vrai quand la quote en {@code index} ouvre une valeur citée à l'intérieur d'un scalaire : elle suit
     * {@code =} (qui n'est pas la seconde d'un {@code ==}) ou {@code :}, éventuellement après des blancs,
     * et soit ces blancs la séparent du séparateur, soit la même quote se retrouve plus loin sur la ligne.
     * Une quote collée à son séparateur et sans pendant sur la ligne ferme une chaîne ({@code abc=="}).
     */
    private static boolean opensNestedLiteral(String text, int start, int index) {
        char quote = text.charAt(index);
        if (!Scan.isQuote(quote) || index <= start) return false;
        int before = index - 1;
        while (before > start && horizontal(text.charAt(before))) before--;
        char separator = text.charAt(before);
        boolean separated = (separator == '=' && !(before > start && text.charAt(before - 1) == '='))
                || separator == ':';
        if (!separated || before < start) return false;
        if (before < index - 1) return true;
        return quotedEnd(text, index, quote) < text.length() && text.charAt(quotedEnd(text, index, quote)) == quote;
    }

    /** Fin d'un littéral cité qui s'ouvre en {@code index}, guillemet fermant compris quand la ligne le contient. */
    private static int afterNestedLiteral(String text, int index) {
        int end = quotedEnd(text, index, text.charAt(index));
        return end < text.length() && text.charAt(end) == text.charAt(index) ? end + 1 : end;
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

    private static boolean horizontal(char c) { return c == ' ' || c == '\t'; }

    private static boolean newline(char c) { return c == '\r' || c == '\n'; }

    private static void requireWithinLimit(int length) {
        if (length > MAX_SECRET_CHARS) {
            // Refuser le contenu entier évite de publier le suffixe d'un secret trop long.
            throw new OversizedSecretException();
        }
    }
}
