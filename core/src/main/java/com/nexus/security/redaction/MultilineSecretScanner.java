package com.nexus.security.redaction;

import java.util.ArrayList;
import java.util.List;

import static com.nexus.security.redaction.MultilineSecretValue.lineEnd;
import static com.nexus.security.redaction.MultilineSecretValue.nextLine;
import static com.nexus.security.redaction.SecretAssignmentScanner.REDACTED;
import static com.nexus.security.redaction.SecretAssignmentScanner.isQuote;

/**
 * Repère les lignes qui prolongent une affectation sensible : scalaire YAML de bloc, heredoc, triple
 * quote et continuation {@code \}. Le repérage lit le contenu d'origine, car les autres passes effacent
 * l'indicateur qui ouvre la valeur ; le masquage s'applique à leur résultat, ligne par ligne. Ces passes
 * conservent chaque CR et chaque LF, donc le rang d'une ligne, compté en CR et LF qui la précèdent, ne
 * change pas, et une valeur qu'elles masquent le reste.
 */
final class MultilineSecretScanner {
    /** Caractères admis devant une clé YAML en tête de ligne : retrait, signe de diff, tiret de liste, quote. */
    private static final String LEADING_CHARACTERS = " \t+-\"'";
    /** Longueur du plus long préfixe d'une chaîne Python ({@code rb}, {@code fr}). */
    private static final int MAX_LITERAL_PREFIX = 2;

    /**
     * Ligne à masquer, de rang {@code line}. Avec un {@code delimiter}, la valeur se ferme sur cette
     * ligne : le délimiteur et la suite {@code tail} restent visibles.
     */
    record MaskedLine(int line, String delimiter, String tail) { }

    private final String text;
    private final MultilineSecretValue values;
    private final List<MaskedLine> masked = new ArrayList<>();
    /** Nombre de CR et de LF avant {@code countedTo}, tenu à jour vers l'avant seulement. */
    private int line;
    private int countedTo;
    /** Début de la ligne examinée. */
    private int lineStart;
    /** Vrai tant que seuls des {@link #LEADING_CHARACTERS} ont été lus sur la ligne examinée. */
    private boolean leading;
    /** Début de la dernière valeur sensible de la ligne examinée, ou {@code -1}. */
    private int lastValue;
    /** Vrai quand la clé de cette valeur est seule en tête de ligne. */
    private boolean headValue;
    /** Vrai tant que rien n'a terminé cette valeur. */
    private boolean pending;
    /** Vrai tant qu'une parenthèse ouverte dans cette valeur n'est pas refermée. */
    private boolean parenthesized;

    private MultilineSecretScanner(String text) {
        this.text = text;
        this.values = new MultilineSecretValue(text);
    }

    /** Lignes à masquer de {@code text}, par rang croissant. */
    static List<MaskedLine> find(String text) {
        MultilineSecretScanner scanner = new MultilineSecretScanner(text);
        int cursor = 0;
        while (cursor < text.length()) {
            cursor = scanner.scanFrom(cursor);
        }
        return scanner.masked;
    }

    /** Masque dans {@code redacted}, de mêmes lignes que le contenu lu par {@link #find}, les lignes repérées. */
    static String apply(String redacted, List<MaskedLine> masked) {
        if (masked.isEmpty()) return redacted;
        StringBuilder output = new StringBuilder(redacted.length());
        int next = 0;
        int rank = 0;
        int start = 0;
        while (start < redacted.length()) {
            int end = lineEnd(redacted, start);
            if (next < masked.size() && masked.get(next).line() == rank) {
                appendMasked(redacted, start, end, masked.get(next++), output);
            } else {
                output.append(redacted, start, end);
            }
            start = Math.min(redacted.length(), end + 1);
            output.append(redacted, end, start);
            rank++;
        }
        return output.toString();
    }

    /** La suite d'une valeur refermée reste visible telle quelle, ou disparaît si une autre passe l'a modifiée. */
    private static void appendMasked(String text, int start, int end, MaskedLine line, StringBuilder output) {
        if (line.delimiter() == null) {
            MultilineSecretValue.appendMaskedLine(text, start, end, output);
            return;
        }
        String suffix = line.delimiter() + line.tail();
        int close = end - suffix.length();
        boolean intact = close >= start && text.startsWith(suffix, close);
        MultilineSecretValue.appendMaskedLine(text, start, intact ? close : end, output);
        output.append(intact ? suffix : line.delimiter() + REDACTED);
    }

    /** Examine la ligne, ou la fin de ligne, placée en {@code from} ; retourne la position à examiner ensuite. */
    private int scanFrom(int from) {
        int end = lineEnd(text, from);
        boolean continued = endsWithContinuation(from, end);
        if (!continued && !mayOpenMultilineValue(from, end)) return nextLine(text, end);
        lineStart = lineStart(from);
        leading = opensLine(lineStart, from);
        lastValue = -1;
        pending = false;
        int cursor = from;
        while (cursor < end) {
            int next = scanDelimiter(cursor, end);
            if (next == cursor) next = scanKey(cursor);
            // Une valeur multiligne a été repérée : la reprise se fait sur sa dernière ligne ou après elle.
            if (next > end) return next;
            if (next == cursor) {
                char c = text.charAt(cursor);
                parenthesized = c == '(' || parenthesized && c != ')';
                pending &= ",;\"'`".indexOf(c) < 0;
                leading &= LEADING_CHARACTERS.indexOf(c) >= 0;
                next++;
            }
            cursor = next;
        }
        boolean assignment = continued && continuesAssignment(lastValue, end);
        boolean declaration = continued && DeploymentSecretScanner.declarationValueStart(text, from, end) >= 0;
        if (!assignment && !declaration) return nextLine(text, end);
        return maskContinuedLines(end, assignment && opensLiteral(lastValue, end) ? text.charAt(lastValue) : 0);
    }

    /** Position après la triple quote placée en {@code cursor}, ou après le littéral sensible qu'elle ouvre ; {@code cursor} sans triple quote. */
    private int scanDelimiter(int cursor, int end) {
        String delimiter = MultilineSecretValue.tripleQuoteAt(text, cursor);
        if (delimiter == null) return scanNestedHeredoc(cursor);
        boolean opens = pending && (cursor == lastValue || followsExpression(cursor));
        int close = opens ? values.tripleQuoteEnd(cursor, delimiter) : -1;
        pending = false;
        leading = false;
        if (close > end) return maskUntilDelimiter(end, close, delimiter);
        return Math.max(cursor, close) + delimiter.length();
    }

    /** Position après le corps d'un heredoc placé dans la parenthèse de la valeur ({@code $(cat <<EOF}, {@code trimspace(<<EOF}), ou {@code cursor}. */
    private int scanNestedHeredoc(int cursor) {
        boolean nested = pending && parenthesized && text.startsWith("<<", cursor);
        MultilineSecretValue.Body body = nested ? values.bodyAt(cursor, Integer.MAX_VALUE) : null;
        return body == null ? cursor : maskBody(body);
    }

    /** Position après la clé placée en {@code cursor}, de sa valeur si elle est sensible, ou après un corps multiligne ; {@code cursor} sans clé. */
    private int scanKey(int cursor) {
        int keyEnd = SecretAssignmentScanner.keyEnd(text, cursor);
        if (keyEnd == cursor) return cursor;
        int value = SecretAssignmentScanner.isSensitiveKey(text, cursor, keyEnd) ? valueStart(cursor, keyEnd) : -1;
        if (value < 0) {
            leading &= keyEnd == cursor + 1 && text.charAt(cursor) == '-';
            return keyEnd;
        }
        int column = leading ? keyColumn(lineStart, cursor) : Integer.MAX_VALUE;
        leading = false;
        lastValue = value;
        headValue = SecretAssignmentScanner.isHeadKey(text, cursor);
        pending = true;
        parenthesized = false;
        MultilineSecretValue.Body body = bodyAt(column, keyEnd, value);
        return body == null ? value : maskBody(body);
    }

    /**
     * Vrai quand la triple quote placée en {@code index} peut ouvrir un littéral derrière un type ou un appel
     * ({@code password: str = """}, {@code dedent(f"""}). Collée à un mot ou à un point, elle ferme une
     * docstring qui cite une clé sensible.
     */
    private boolean followsExpression(int index) {
        int before = index - 1;
        while (before >= index - MAX_LITERAL_PREFIX && "rbfuRBFU".indexOf(text.charAt(before)) >= 0) before--;
        return " \t=(:[".indexOf(text.charAt(before)) >= 0;
    }

    private boolean mayOpenMultilineValue(int from, int end) {
        for (int index = from; index < end; index++) {
            char c = text.charAt(index);
            if (c == '|' || c == '>') return true;
            boolean repeated = text.startsWith("<<", index) || MultilineSecretValue.tripleQuoteAt(text, index) != null;
            if (repeated) return true;
        }
        return false;
    }

    /** Colonne de la clé, quote ouvrante comprise ; le {@code -} collé d'une ligne supprimée d'un diff n'en fait pas partie. */
    private int keyColumn(int lineStart, int key) {
        if (key > lineStart && isQuote(text.charAt(key - 1))) return key - 1 - lineStart;
        return key - lineStart + (text.charAt(key) == '-' ? 1 : 0);
    }

    /** Heredoc ou scalaire de bloc ; ce dernier exige une clé seule en tête de ligne, suivie de {@code :}. */
    private MultilineSecretValue.Body bodyAt(int column, int keyEnd, int value) {
        if (MultilineSecretValue.tripleQuoteAt(text, value) != null) return null;
        int separator = value - 1;
        while (separator > keyEnd && SecretAssignmentScanner.horizontal(text.charAt(separator))) separator--;
        return values.bodyAt(value, text.charAt(separator) == ':' ? column : Integer.MAX_VALUE);
    }

    private int lineStart(int index) {
        int start = index;
        while (start > 0 && !SecretAssignmentScanner.newline(text.charAt(start - 1))) start--;
        return start;
    }

    /** Vrai quand seuls un retrait, un signe de diff, un tiret de liste ou une quote précèdent {@code key} sur sa ligne. */
    private boolean opensLine(int lineStart, int key) {
        for (int index = lineStart; index < key; index++) {
            if (LEADING_CHARACTERS.indexOf(text.charAt(index)) < 0) return false;
        }
        return true;
    }

    /**
     * Début de la valeur de la clé {@code [begin, end)}, citée ou en indice, derrière {@code :}, {@code =},
     * {@code :=}, {@code ?=} ou {@code =>} ; {@code -1} sans séparateur.
     */
    private int valueStart(int begin, int end) {
        int index = end;
        if (begin > 0 && index < text.length() && text.charAt(index) == text.charAt(begin - 1)
                && isQuote(text.charAt(index))) index++;
        if (index < text.length() && text.charAt(index) == ']') index++;
        index = SecretAssignmentScanner.skipHorizontal(text, index);
        int separator = index;
        while (index < text.length() && index < separator + 3 && ":?=>".indexOf(text.charAt(index)) >= 0) index++;
        String operator = text.substring(separator, index);
        boolean assignment = operator.startsWith(":") || operator.startsWith("=") || operator.startsWith("?=");
        if (!assignment) return -1;
        // Un > ou un ? qui n'est pas collé à = appartient à la valeur ({@code password: >}).
        if (operator.startsWith(":") && !operator.contains("=")) index = separator + 1;
        return SecretAssignmentScanner.skipHorizontal(text, index);
    }

    private int maskUntilDelimiter(int headerEnd, int close, String delimiter) {
        int lastLine = lineStart(close);
        maskLines(headerEnd, lastLine);
        int end = lineEnd(text, close);
        if (SecretAssignmentScanner.skipHorizontal(text, lastLine) < close) {
            masked.add(new MaskedLine(rankOf(lastLine), delimiter, text.substring(close + delimiter.length(), end)));
        }
        return close + delimiter.length();
    }

    private int maskBody(MultilineSecretValue.Body body) {
        maskLines(body.headerEnd(), body.end());
        return nextLine(text, lineEnd(text, body.end()));
    }

    /** Masque les lignes qui commencent dans {@code ]headerEnd, end[}. */
    private void maskLines(int headerEnd, int end) {
        int start = nextLine(text, headerEnd);
        while (start < end) {
            masked.add(new MaskedLine(rankOf(start), null, null));
            start = nextLine(text, lineEnd(text, start));
        }
    }

    /**
     * Masque les lignes reliées par {@code \} à la fin de ligne {@code headerEnd}, et la dernière. Un
     * littéral ouvert par {@code quote} s'arrête à la ligne qui le referme. Dans une instruction Docker, une
     * ligne vide ou de commentaire reste visible et ne termine rien.
     */
    private int maskContinuedLines(int headerEnd, char quote) {
        boolean docker = DeploymentSecretScanner.isInstruction(text, lineStart);
        int start = nextLine(text, headerEnd);
        int length = 0;
        boolean continued = start > headerEnd;
        while (continued && start < text.length()) {
            int end = lineEnd(text, start);
            int first = SecretAssignmentScanner.skipHorizontal(text, start);
            if (!docker || first < end && text.charAt(first) != '#') {
                length += end - start;
                SecretAssignmentScanner.requireWithinLimit(length);
                masked.add(new MaskedLine(rankOf(start), null, null));
                boolean closed = quote != 0 && ConfigurationLexer.closesLiteral(text, start, end, quote);
                continued = !closed && endsWithContinuation(start, end);
            }
            start = nextLine(text, end);
        }
        return start;
    }

    /**
     * Vrai quand la valeur placée en {@code value} court jusqu'au {@code \} final : seul derrière le
     * séparateur, ou collé à la valeur. Un {@code \} précédé d'un blanc continue une commande
     * ({@code -e PASSWORD=x \}), dont la suite n'est pas la valeur.
     */
    private boolean continuesAssignment(int value, int end) {
        if (value < 0 || value >= end) return false;
        boolean glued = value == end - 1 || !SecretAssignmentScanner.horizontal(text.charAt(end - 2));
        return (glued || opensLiteral(value, end))
                && SecretAssignmentScanner.reachesLineEnd(text, value, end, headValue);
    }

    /** Vrai quand la valeur est un littéral cité que sa ligne ne referme pas. */
    private boolean opensLiteral(int value, int end) {
        return isQuote(text.charAt(value)) && SecretAssignmentScanner.reachesLineEnd(text, value, end, false);
    }

    /** Vrai quand un nombre impair de {@code \} termine la ligne {@code [from, end)}. */
    private boolean endsWithContinuation(int from, int end) {
        int index = end;
        while (index > from && text.charAt(index - 1) == '\\') index--;
        return (end - index & 1) == 1;
    }

    /** Rang de la ligne qui commence en {@code start}, au moins égal au dernier demandé. */
    private int rankOf(int start) {
        while (countedTo < start) {
            if (SecretAssignmentScanner.newline(text.charAt(countedTo++))) line++;
        }
        return line;
    }
}
