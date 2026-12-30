package com.nexus.security.redaction;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.nexus.security.redaction.ConfigurationScope.Kind;
import com.nexus.security.redaction.NamedValueObject.Entry;

import static com.nexus.security.redaction.MultilineSecretValue.lineEnd;
import static com.nexus.security.redaction.MultilineSecretValue.nextLine;
import static com.nexus.security.redaction.SecretAssignmentScanner.REDACTED;
import static com.nexus.security.redaction.SecretAssignmentScanner.blank;
import static com.nexus.security.redaction.SecretAssignmentScanner.horizontal;
import static com.nexus.security.redaction.SecretAssignmentScanner.isIdentifierCharacter;
import static com.nexus.security.redaction.SecretAssignmentScanner.isKeyCharacter;
import static com.nexus.security.redaction.SecretAssignmentScanner.isQuote;
import static com.nexus.security.redaction.SecretAssignmentScanner.newline;
import static com.nexus.security.redaction.SecretAssignmentScanner.skipHorizontal;

/**
 * Paires nom et valeur : quand une entrée {@code name} ou {@code key} porte une clé sensible, la valeur de
 * chaque entrée {@code value} du même objet est masquée, dans les deux ordres.
 *
 * <p>La passe lit une fois, de gauche à droite, un texte déjà redigé et tient la pile des portées
 * ouvertes ({@link ConfigurationScope}). Un commentaire, une chaîne ou un objet imbriqué a sa portée : placé
 * entre un nom et sa valeur, il ne les sépare pas et n'apporte pas son propre nom. Des lignes de
 * commentaire qui se suivent ont en plus leur lecture, sans leur marque : une paire commentée y est lue
 * comme une autre.</p>
 */
final class NamedValueSecretScanner {
    /**
     * Portées ouvertes à la fois dans le contenu, ou dans un même commentaire, littéral ou scalaire. Au-delà,
     * le contenu est refusé si cette zone porte un nom sensible : ses paires ne sont plus attribuables.
     */
    private static final int MAX_NESTING = 128;
    /** Longueur lue d'un nom ou d'une clé YAML : au-delà, ce n'est pas une clé. */
    private static final int MAX_NAME_CHARS = 256;
    /** Étiquette et ancre YAML admises devant un nom ({@code !!str}, {@code &nom}). */
    private static final int MAX_NODE_PROPERTIES = 2;
    /** Caractères qui peuvent précéder une clé en tête de ligne : retrait, signe de diff, tiret de liste, ouvrants. */
    private static final String LEADING_CHARACTERS = " \t+-{[,";
    /** Caractères qui terminent un nom non cité, avec un blanc. */
    private static final String NAME_TERMINATORS = ",;={}[]()<>&\"'";

    private final String text;
    private final MultilineSecretValue values;
    private final ConfigurationLexer lexer;
    private final List<Entry> masked = new ArrayList<>();
    private ConfigurationScope top = ConfigurationScope.root();
    /** Vrai quand un nom sensible a été lu. */
    private boolean secretName;
    private int lineStart;
    /** Vrai tant que seuls des caractères de tête ont été lus sur la ligne. */
    private boolean leading;
    /** Vrai quand la ligne s'ouvre par un tiret de liste. */
    private boolean item;
    /** Début du scalaire YAML non cité de la ligne, ou {@code -1} ; {@code plainEntry} : il est la valeur d'une entrée. */
    private int plainStart;
    private boolean plainEntry;
    /** Colonne de la clé d'un scalaire de bloc, puis mot de fin d'un heredoc, dont le corps s'ouvre à la ligne suivante. */
    private int blockColumn = -1;
    private String heredocTerminator;

    private NamedValueSecretScanner(String text) {
        this.text = text;
        this.values = new MultilineSecretValue(text);
        this.lexer = new ConfigurationLexer(text, values);
    }

    static String redact(String text) {
        return redactPairs(redactCommentedLines(text));
    }

    /** Masque les paires de chaque suite d'au moins deux lignes de commentaire. */
    private static String redactCommentedLines(String text) {
        StringBuilder output = new StringBuilder();
        int copied = 0;
        int line = 0;
        while (line < text.length()) {
            int start = line;
            int lines = 0;
            StringBuilder uncommented = new StringBuilder();
            int marker = commentMarkerEnd(text, line);
            while (marker >= 0) {
                int next = nextLine(text, lineEnd(text, marker));
                uncommented.append(text, line, marker);
                int mark = uncommented.length() - 1;
                while (mark >= 0 && "#/".indexOf(uncommented.charAt(mark)) >= 0) uncommented.setCharAt(mark--, ' ');
                uncommented.append(text, marker, next);
                lines++;
                line = next;
                marker = line < text.length() ? commentMarkerEnd(text, line) : -1;
            }
            if (lines == 0) line = nextLine(text, lineEnd(text, line));
            if (lines < 2) continue;
            String content = uncommented.toString();
            String redacted = redactPairs(content);
            if (redacted.equals(content)) continue;
            output.append(text, copied, start);
            appendCommented(text, start, redacted, output);
            copied = line;
        }
        return copied == 0 ? text : output.append(text, copied, text.length()).toString();
    }

    /** Position après les {@code #} ou le {@code //} qui ouvrent la ligne placée en {@code line}, ou {@code -1}. */
    private static int commentMarkerEnd(String text, int line) {
        int first = skipHorizontal(text, MultilineSecretValue.afterDiffSign(text, line));
        if (text.startsWith("//", first)) return first + 2;
        int end = first;
        while (text.startsWith("#", end)) end++;
        return end > first ? end : -1;
    }

    /** Écrit {@code redacted} en rendant à chaque ligne la marque de commentaire de {@code text}, lu depuis {@code start}. */
    private static void appendCommented(String text, int start, String redacted, StringBuilder output) {
        int original = start;
        int line = 0;
        while (line < redacted.length()) {
            int end = lineEnd(redacted, line);
            int next = nextLine(redacted, end);
            int marker = commentMarkerEnd(text, original);
            int from = line;
            while (from < end && from - line < marker - original && horizontalOrSign(redacted.charAt(from))) from++;
            output.append(text, original, marker).append(redacted, from, next);
            original = nextLine(text, lineEnd(text, marker));
            line = next;
        }
    }

    private static boolean horizontalOrSign(char c) {
        return horizontal(c) || c == '+' || c == '-';
    }

    private static String redactPairs(String text) {
        NamedValueSecretScanner scanner = new NamedValueSecretScanner(text);
        scanner.scan();
        return scanner.masked.isEmpty() ? text : scanner.render();
    }

    private void scan() {
        int cursor = 0;
        startLine(0);
        while (cursor < text.length()) {
            top = top.at(cursor);
            if (top.nesting() > MAX_NESTING) {
                cursor = skipDeepZone(cursor);
                continue;
            }
            if (newline(text.charAt(cursor))) {
                cursor = nextLine(text, cursor);
                startLine(cursor);
                continue;
            }
            if (cursor == plainStart) top = top.plainScalar(cursor, lineEnd(text, cursor), plainEntry);
            Entry entry = entryAt(cursor);
            if (entry == null) {
                cursor = readCharacter(cursor);
            } else {
                join(entry, cursor);
                leading = false;
                cursor = entry.value();
            }
        }
    }

    /**
     * Passe la zone limitée, ou la suite du contenu, dont l'imbrication dépasse la borne ; un nom sensible y
     * fait refuser le contenu. Retourne la fin de cette zone, qui n'est relue qu'une fois.
     */
    private int skipDeepZone(int cursor) {
        boolean limited = top.limitedStart() >= 0;
        int from = limited ? top.limitedStart() : cursor;
        int end = bound();
        if (!limited && secretName || holdsSecretName(from, end)) throw new OversizedSecretException();
        for (int index = end; index > from && lineStart < from; index--) {
            if (newline(text.charAt(index - 1))) lineStart = index;
        }
        leading = false;
        return end;
    }

    private boolean holdsSecretName(int from, int end) {
        for (int index = from; index < end; index++) {
            Entry entry = entryAt(index);
            if (entry != null && !entry.holdsValue() && namesSecret(entry)) return true;
        }
        return false;
    }

    private void join(Entry entry, int key) {
        // Un attribut de balise s'écrit avec = : un : montre que le < précédent n'en ouvrait pas.
        if (top.kind() == Kind.TAG && !entry.assigned()) top = top.parent();
        boolean opensLine = entry.column() >= 0;
        if (opensLine && (item || top.kind() != Kind.GROUP && top.kind() != Kind.TAG)) {
            top = top.entriesAt(entry.column(), item);
        }
        boolean member = entry.assigned() && (opensLine || opensStatement(key));
        boolean literal = isQuote(text.charAt(entry.value()));
        // Derrière un ;, seul un membre affecté à un littéral prolonge l'objet : value = compute() est du code.
        if (top.object().isCrossed() && !(member && (literal || !entry.holdsValue()))) top.object().clear();
        NamedValueObject object = top.objectFor(lineStart, opensLine);
        NamedValueObject commented = top.commentedObject();
        if (entry.holdsValue()) {
            boolean scalar = top.kind() == Kind.MAPPING && opensLine && !entry.quotedKey() && !entry.assigned();
            object.addValue(new Entry(entry.keyword(), entry.value(), entry.column(), entry.quotedKey(), entry.assigned(),
                    scalar, entry.enclosing()), lineStart, masked);
            if (commented != null && !object.isNamed()) commented.addCommentedValue(entry, masked);
        } else {
            boolean sensitive = namesSecret(entry);
            secretName |= sensitive;
            boolean diff = MultilineSecretValue.afterDiffSign(text, lineStart) > lineStart && !item;
            object.addName(entry.keyword(), sensitive, lineStart, diff, masked);
            if (commented != null) commented.addCommentedName();
        }
        object.assignMember(member && (literal || !entry.holdsValue()));
    }

    /** Vrai quand la clé placée en {@code key} suit une accolade ouvrante ou un point-virgule. */
    private boolean opensStatement(int key) {
        int before = key - 1;
        while (before >= 0 && horizontal(text.charAt(before))) before--;
        return before >= 0 && "{;".indexOf(text.charAt(before)) >= 0;
    }

    /** Ouvre le corps annoncé par la ligne précédente, ferme les portées que le retrait termine et lit la clé YAML. */
    private void startLine(int start) {
        lineStart = start;
        leading = true;
        item = false;
        plainStart = -1;
        top = top.at(start);
        if (blockColumn >= 0) top = top.block(blockColumn);
        if (heredocTerminator != null) top = top.heredoc(heredocTerminator);
        blockColumn = -1;
        heredocTerminator = null;
        int first = skipHorizontal(text, listDashAt(start) ? start : MultilineSecretValue.afterDiffSign(text, start));
        // Une action de modèle s'écrit à n'importe quel retrait sans rien fermer.
        boolean ignored = first >= text.length() || newline(text.charAt(first)) || MultilineSecretValue.opensTemplateAction(text, first)
                || lexer.commentEnd(first, text.length()) >= 0;
        if (ignored) return;
        top = top.atIndentation(first - start);
        if (top.heredoc() != null && values.terminates(start, top.heredoc().terminator())) {
            top = top.heredoc().parent();
            return;
        }
        int key = first;
        while (listDashAt(key)) key = skipHorizontal(text, key + 1);
        item = key > first;
        if (!top.inGroup() && top.kind() != Kind.TAG && key < text.length()) readYamlValue(first, key);
    }

    /** Tiret de liste ; en première colonne, un {@code -} suivi de deux blancs est le signe d'une ligne supprimée. */
    private boolean listDashAt(int index) {
        boolean dash = text.startsWith("-", index) && index + 1 < text.length() && horizontal(text.charAt(index + 1));
        return dash && (index > lineStart || index + 2 < text.length() && !horizontal(text.charAt(index + 2)));
    }

    /** Repère la valeur YAML de la ligne quand ses crochets sont du texte : scalaire non cité ou scalaire de bloc. */
    private void readYamlValue(int first, int key) {
        int keyEnd = isQuote(text.charAt(key)) ? lexer.literalEnd(key, text.length()) : yamlKeyEnd(key);
        boolean keyed = keyEnd > key && text.startsWith(":", keyEnd)
                && (keyEnd + 1 == text.length() || blank(text.charAt(keyEnd + 1)));
        if (!keyed && !item) return;
        int value = keyed ? skipHorizontal(text, keyEnd + 1) : key;
        if (value >= text.length() || newline(text.charAt(value))) return;
        if (values.isBlockHeader(value)) {
            blockColumn = (keyed ? key : first) - lineStart;
        } else if (isPlainScalar(value)) {
            plainStart = value;
            plainEntry = keyed && entryAt(key) != null;
        }
    }

    private int yamlKeyEnd(int key) {
        int bound = Math.min(text.length(), key + MAX_NAME_CHARS);
        int end = key;
        while (end < bound && (isIdentifierCharacter(text.charAt(end)) || " /$@".indexOf(text.charAt(end)) >= 0)) end++;
        return end;
    }

    /**
     * Vrai pour une valeur YAML non citée. Hors d'une entrée YAML déjà lue, une ligne qui ouvre un groupe
     * prolongé plus bas est plutôt du code ({@code x: dict = {…}, {@code foo(a,}).
     */
    private boolean isPlainScalar(int value) {
        if ("\"'{[".indexOf(text.charAt(value)) >= 0) return false;
        if (top.kind() == Kind.MAPPING) return true;
        char last = 0;
        int end = lineEnd(text, value);
        for (int index = value; index < end; index++) {
            char c = text.charAt(index);
            if (horizontal(c)) continue;
            if (last == '=' && ConfigurationScope.OPENERS.indexOf(c) >= 0) return false;
            last = c;
        }
        return last != ',' && ConfigurationScope.OPENERS.indexOf(last) < 0;
    }

    /** Lit le caractère placé en {@code index} et ouvre ou ferme une portée ; retourne la position suivante. */
    private int readCharacter(int index) {
        char c = text.charAt(index);
        leading &= LEADING_CHARACTERS.indexOf(c) >= 0;
        if (isQuote(c)) return readQuote(index);
        int comment = top.isComment() || top.kind() == Kind.TAG ? -1 : lexer.commentEnd(index, bound());
        if (comment >= 0) {
            top = top.comment(index, comment);
            return index + 1;
        }
        switch (c) {
            case '\\' -> {
                boolean escape = index + 1 < text.length() && "\"'\\".indexOf(text.charAt(index + 1)) >= 0;
                return escape ? index + 2 : index + 1;
            }
            case '<' -> openTagOrHeredoc(index);
            case '>' -> top = top.kind() == Kind.TAG ? top.parent() : top;
            case '{', '(', '[' -> {
                if (text.startsWith(REDACTED, index)) return index + REDACTED.length();
                top = top.group(c);
            }
            case '}', ')', ']' -> top = top.closed(c);
            case ',' -> top.separate();
            case ';' -> {
                if (top.kind() == Kind.TAG) top = top.parent();
                top.endStatement();
            }
            default -> { }
        }
        return index + 1;
    }

    private int bound() {
        return Math.min(text.length(), top.limit());
    }

    private int readQuote(int index) {
        char quote = text.charAt(index);
        // La quote qui ferme le littéral en cours n'en ouvre pas un autre.
        if (index == bound() - 1 && top.enclosing() == quote) return index + 1;
        if (MultilineSecretValue.tripleQuoteAt(text, index) != null) return index + 3;
        int end = lexer.literalEnd(index, bound());
        if (end >= 0) top = top.literal(index, end, quote);
        return index + 1;
    }

    private void openTagOrHeredoc(int index) {
        String terminator = top.limit() == Integer.MAX_VALUE ? values.heredocTerminator(index) : null;
        if (terminator != null) {
            heredocTerminator = terminator;
        } else if (index + 1 < text.length() && Character.isLetter(text.charAt(index + 1))) {
            top = top.tag();
        }
    }

    /** Entrée dont la clé, quote ouvrante comprise, commence en {@code index}, ou {@code null} sans valeur sur la ligne. */
    private Entry entryAt(int index) {
        boolean quoted = isQuote(text.charAt(index));
        int word = quoted ? index + 1 : index;
        String keyword = keywordAt(word);
        if (keyword == null || !quoted && !startsWord(index)) return null;
        int end = word + keyword.length();
        if (quoted) {
            if (end >= text.length() || text.charAt(end) != text.charAt(index)) return null;
            end++;
        }
        int separator = skipHorizontal(text, end);
        int value = skipHorizontal(text, afterSeparator(separator));
        if (value <= separator || value >= bound() || newline(text.charAt(value)) || text.charAt(value) == '#') return null;
        int column = leading ? index - lineStart : -1;
        return new Entry(keyword, value, column, quoted, text.charAt(separator) == '=', false, top.enclosing());
    }

    /** Position après {@code :}, {@code =}, {@code :=} ou {@code =>}, ou {@code index} : {@code ==} et {@code ::} n'affectent rien. */
    private int afterSeparator(int index) {
        if (index >= text.length()) return index;
        char c = text.charAt(index);
        char next = index + 1 < text.length() ? text.charAt(index + 1) : 0;
        if (c != ':' && c != '=' || c == next) return index;
        return c == ':' && next == '=' || c == '=' && next == '>' ? index + 2 : index + 1;
    }

    private boolean startsWord(int index) {
        boolean diffSign = index > 0 && text.charAt(index - 1) == '-' && (index == 1 || newline(text.charAt(index - 2)));
        return index == 0 || diffSign || !isIdentifierCharacter(text.charAt(index - 1));
    }

    /** Mot {@code name}, {@code key} ou {@code value} placé en {@code index}, casse ignorée, ou {@code null}. */
    private String keywordAt(int index) {
        if (index >= text.length()) return null;
        String keyword = switch (text.charAt(index)) {
            case 'n', 'N' -> NamedValueObject.NAME;
            case 'k', 'K' -> NamedValueObject.KEY;
            case 'v', 'V' -> NamedValueObject.VALUE;
            default -> null;
        };
        if (keyword == null || !SecretAssignmentScanner.asciiEquals(text, index, keyword)) return null;
        int end = index + keyword.length();
        return end < text.length() && isKeyCharacter(text.charAt(end)) ? null : keyword;
    }

    /**
     * Vrai quand la valeur du nom est une clé sensible, comme {@code DB_PASSWORD} ou {@code /app/db_password} ;
     * un texte à plusieurs mots n'est pas une clé.
     */
    private boolean namesSecret(Entry name) {
        int bound = Math.min(bound(), name.value() + MAX_NAME_CHARS);
        int from = name.assigned() ? name.value() : afterNodeProperties(name.value(), bound);
        if (from >= bound) return false;
        int to;
        if (isQuote(text.charAt(from))) {
            to = ConfigurationLexer.closingQuote(text, from, bound, '\\', false);
            for (int index = from; index < to; index++) {
                if (blank(text.charAt(index))) return false;
            }
        } else {
            to = from;
            while (to < bound && !blank(text.charAt(to)) && NAME_TERMINATORS.indexOf(text.charAt(to)) < 0) to++;
        }
        int key = to;
        while (key > from && isKeyCharacter(text.charAt(key - 1))) key--;
        return SecretAssignmentScanner.isSensitiveKey(text, key, to);
    }

    private int afterNodeProperties(int value, int bound) {
        int index = value;
        for (int property = 0; property < MAX_NODE_PROPERTIES; property++) {
            if (index >= bound || text.charAt(index) != '!' && text.charAt(index) != '&') return index;
            while (index < bound && !blank(text.charAt(index))) index++;
            index = Math.min(bound, skipHorizontal(text, index));
        }
        return index;
    }

    private String render() {
        masked.sort(Comparator.comparingInt(Entry::value));
        // Les valeurs sont relues depuis le début : les recherches vaines retenues pendant la lecture ne valent plus.
        ConfigurationLexer reader = new ConfigurationLexer(text, values);
        StringBuilder output = new StringBuilder(text.length());
        int copied = 0;
        for (Entry entry : masked) {
            // Une valeur déjà couverte par le masque d'une valeur précédente n'est pas reprise.
            if (entry.value() < copied) continue;
            output.append(text, copied, entry.value());
            copied = appendMask(entry, reader, output);
        }
        return output.append(text, copied, text.length()).toString();
    }

    /** Écrit le masque de la valeur et retourne sa fin. Un groupe entier devient une chaîne quand sa clé est citée. */
    private int appendMask(Entry entry, ConfigurationLexer reader, StringBuilder output) {
        int value = entry.value();
        char first = text.charAt(value);
        boolean group = (first == '{' || first == '[') && !text.startsWith(REDACTED, value);
        if (group) {
            int end = reader.groupEnd(value);
            output.append(entry.quotedKey() ? '"' + REDACTED + '"' : REDACTED);
            MultilineSecretValue.appendNewlines(text, value, end, output);
            return end;
        }
        int column = entry.column() >= 0 && !entry.assigned() ? entry.column() : Integer.MAX_VALUE;
        if (entry.scalar() && !isQuote(first) && values.bodyAt(value, column) == null) {
            int end = scalarLineEnd(value);
            SecretAssignmentScanner.requireWithinLimit(end - value);
            output.append(REDACTED);
            return end;
        }
        return values.appendMaskedValue(value, column, entry.enclosing(), output);
    }

    /** Fin de ligne ou début du commentaire, blancs de fin exclus. */
    private int scalarLineEnd(int value) {
        int end = value;
        int lineEnd = lineEnd(text, value);
        while (end < lineEnd && !(text.charAt(end) == '#' && horizontal(text.charAt(end - 1)))) end++;
        while (end > value && horizontal(text.charAt(end - 1))) end--;
        return end;
    }
}
