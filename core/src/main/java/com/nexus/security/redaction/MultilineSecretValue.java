package com.nexus.security.redaction;

import java.util.HashMap;
import java.util.Map;

import static com.nexus.security.redaction.SecretAssignmentScanner.REDACTED;
import static com.nexus.security.redaction.SecretAssignmentScanner.isQuote;

/**
 * Corps d'une valeur sensible écrite sur plusieurs lignes : scalaire YAML de bloc, heredoc ou littéral
 * triple-quoté. Un corps de plus de {@link SecretAssignmentScanner#MAX_SECRET_CHARS} caractères fait
 * refuser le contenu, jamais laisser la suite en clair.
 */
final class MultilineSecretValue {
    /** Étiquette et ancre YAML admises devant l'indicateur de bloc ({@code !!binary |}, {@code &nom |}). */
    private static final int MAX_NODE_PROPERTIES = 2;
    /** Indicateurs de retrait et de fin admis derrière {@code |} ou {@code >}. */
    private static final int MAX_BLOCK_INDICATORS = 2;

    /**
     * Lignes à masquer : tout ce qui suit la fin {@code headerEnd} de la ligne d'ouverture, jusqu'à
     * {@code end} exclu. {@code delimiter} est la triple quote qui se trouve en {@code end}, ou {@code null}.
     */
    record Body(int headerEnd, int end, String delimiter) { }

    private final String text;
    /** Début de la dernière ligne qui ne porte qu'un mot donné ; construit au premier heredoc. */
    private Map<String, Integer> lastTerminators;
    /** Dernière suite {@code [from, to)} de lignes vides ou d'action passée derrière un scalaire, et son plus grand retrait. */
    private int skippedFrom;
    private int skippedTo;
    private int skippedIndentation;

    MultilineSecretValue(String text) {
        this.text = text;
    }

    /** Corps ouvert par la valeur placée en {@code valueStart}, ou {@code null} quand elle tient sur sa ligne. */
    Body bodyAt(int valueStart, int keyColumn) {
        String delimiter = tripleQuoteAt(text, valueStart);
        if (delimiter != null) {
            int close = tripleQuoteEnd(valueStart, delimiter);
            if (close < 0) return null;
            int headerEnd = valueStart;
            while (headerEnd < close && !SecretAssignmentScanner.newline(text.charAt(headerEnd))) headerEnd++;
            return headerEnd < close ? new Body(headerEnd, close, delimiter) : null;
        }
        Body heredoc = heredocAt(valueStart);
        return heredoc != null ? heredoc : yamlBlockAt(valueStart, keyColumn);
    }

    /** Triple quote placée en {@code index}, ou {@code null}. */
    static String tripleQuoteAt(String text, int index) {
        if (text.startsWith("\"\"\"", index)) return "\"\"\"";
        return text.startsWith("'''", index) ? "'''" : null;
    }

    /**
     * Position de la triple quote qui ferme celle de {@code open}, ou {@code -1} quand le contenu n'en
     * porte aucune. Une triple quote échappée ne ferme la valeur qu'à défaut d'une autre.
     */
    int tripleQuoteEnd(int open, String delimiter) {
        int from = open + delimiter.length();
        int escapedClose = -1;
        boolean escaped = false;
        int index = from;
        while (index < text.length()) {
            if (text.startsWith(delimiter, index)) {
                if (!escaped) return index;
                if (escapedClose < 0) escapedClose = index;
            }
            if (index - from >= SecretAssignmentScanner.MAX_SECRET_CHARS) {
                if (text.indexOf(delimiter, index + 1) >= 0) throw new OversizedSecretException();
                return escapedClose;
            }
            escaped = !escaped && text.charAt(index) == '\\';
            index++;
        }
        return escapedClose;
    }

    /** Heredoc ({@code <<FIN}, {@code <<-FIN}, {@code <<~FIN}, mot éventuellement cité) refermé, ou {@code null}. */
    private Body heredocAt(int valueStart) {
        String terminator = heredocTerminator(valueStart);
        if (terminator == null) return null;
        int headerEnd = lineEnd(text, valueStart);
        int bodyStart = nextLine(text, headerEnd);
        int line = bodyStart;
        while (!terminates(line, terminator)) {
            line = nextLine(text, lineEnd(text, line));
            requireWithinLimit(line - bodyStart - 2);
        }
        int end = Math.max(headerEnd, contentEndBefore(line));
        requireWithinLimit(end - bodyStart);
        return new Body(headerEnd, end, null);
    }

    /** Mot de fin du heredoc ouvert en {@code index} et refermé plus loin, ou {@code null}. */
    String heredocTerminator(int index) {
        if (!text.startsWith("<<", index)) return null;
        int word = index + 2;
        if (word < text.length() && "<-~".indexOf(text.charAt(word)) >= 0) word++;
        word = SecretAssignmentScanner.skipHorizontal(text, word);
        if (word < text.length() && isQuote(text.charAt(word))) word++;
        int wordEnd = wordEnd(word);
        if (wordEnd == word) return null;
        String terminator = text.substring(word, wordEnd);
        return lastTerminators().getOrDefault(terminator, -1) < wordEnd ? null : terminator;
    }

    /** Vrai quand la ligne placée en {@code lineStart} ne porte que le mot de fin {@code terminator}. */
    boolean terminates(int lineStart, String terminator) {
        return terminator.equals(terminatorOn(lineStart));
    }

    private Map<String, Integer> lastTerminators() {
        if (lastTerminators == null) {
            lastTerminators = new HashMap<>();
            int line = 0;
            while (line < text.length()) {
                String word = terminatorOn(line);
                if (word != null) lastTerminators.put(word, line);
                line = nextLine(text, lineEnd(text, line));
            }
        }
        return lastTerminators;
    }

    /** Mot isolé de la ligne, signe de diff, blancs et ponctuation fermante ({@code FIN;}) exclus, ou {@code null}. */
    private String terminatorOn(int lineStart) {
        int start = SecretAssignmentScanner.skipHorizontal(text, afterDiffSign(text, lineStart));
        int end = wordEnd(start);
        if (end == start) return null;
        int rest = end;
        while (rest < text.length() && " \t;,)".indexOf(text.charAt(rest)) >= 0) rest++;
        boolean alone = rest == text.length() || SecretAssignmentScanner.newline(text.charAt(rest));
        return alone ? text.substring(start, end) : null;
    }

    /** Fin de la ligne qui précède {@code lineStart}, séparateur exclu. */
    private int contentEndBefore(int lineStart) {
        int end = lineStart;
        if (end > 0 && text.charAt(end - 1) == '\n') end--;
        if (end > 0 && text.charAt(end - 1) == '\r') end--;
        return end;
    }

    /**
     * Scalaire YAML de bloc ({@code |} ou {@code >} seul derrière la clé) : chaque ligne plus indentée que
     * la colonne {@code keyColumn} de la clé, lignes vides comprises. {@link Integer#MAX_VALUE} désigne une
     * clé qui n'ouvre pas sa ligne : elle ne porte pas de scalaire de bloc. Les lignes vides ou d'action qui
     * ne portent aucun corps sont retenues, donc la clé suivante les passe sans les relire.
     */
    private Body yamlBlockAt(int valueStart, int keyColumn) {
        int headerEnd = keyColumn == Integer.MAX_VALUE ? -1 : blockHeaderEnd(valueStart);
        if (headerEnd < 0) return null;
        int bodyStart = nextLine(text, headerEnd);
        int end = headerEnd;
        int line = bodyStart;
        int skipped = bodyStart;
        int indentation = 0;
        while (line < text.length()) {
            if (line >= skippedFrom && line < skippedTo && skippedIndentation <= keyColumn) {
                if (line == skipped) skipped = skippedFrom;
                indentation = Math.max(indentation, skippedIndentation);
                line = skippedTo;
                continue;
            }
            int lineEnd = lineEnd(text, line);
            int first = SecretAssignmentScanner.skipHorizontal(text, keyColumn > 0 ? afterDiffSign(text, line) : line);
            if (first < lineEnd) {
                boolean inside = first - line > keyColumn;
                // Une action de modèle s'écrit à n'importe quel retrait sans fermer le scalaire.
                if (!inside && !opensTemplateAction(text, first)) break;
                if (inside) {
                    requireWithinLimit(lineEnd - bodyStart);
                    end = lineEnd;
                    skipped = nextLine(text, lineEnd);
                    indentation = 0;
                } else {
                    indentation = Math.max(indentation, first - line);
                }
            } else if (first > line) {
                // Un signe de diff seul n'est une ligne vide que pour une clé en retrait.
                indentation = Math.max(indentation, 1);
            }
            line = nextLine(text, lineEnd);
        }
        skippedFrom = skipped;
        skippedTo = line;
        skippedIndentation = indentation;
        return end > headerEnd ? new Body(headerEnd, end, null) : null;
    }

    /** Vrai quand une action de modèle ({@code {{- if … }}}, {@code {% if … %}}, {@code <% if … %>}) commence en {@code index}. */
    static boolean opensTemplateAction(String text, int index) {
        return text.startsWith("{{", index) || text.startsWith("{%", index) || text.startsWith("<%", index);
    }

    /** Vrai quand la valeur placée en {@code valueStart} se réduit à un indicateur de bloc. */
    boolean isBlockHeader(int valueStart) {
        return blockHeaderEnd(valueStart) >= 0;
    }

    /** Fin de la ligne quand la valeur se réduit à un indicateur de bloc, commentaire admis, sinon {@code -1}. */
    private int blockHeaderEnd(int valueStart) {
        int index = valueStart;
        for (int property = 0; property < MAX_NODE_PROPERTIES; property++) {
            if (index >= text.length() || text.charAt(index) != '!' && text.charAt(index) != '&') break;
            while (index < text.length() && !SecretAssignmentScanner.blank(text.charAt(index))) index++;
            index = SecretAssignmentScanner.skipHorizontal(text, index);
        }
        if (index >= text.length() || text.charAt(index) != '|' && text.charAt(index) != '>') return -1;
        index++;
        int indicators = index + MAX_BLOCK_INDICATORS;
        while (index < text.length() && index < indicators && "+-123456789".indexOf(text.charAt(index)) >= 0) index++;
        int rest = SecretAssignmentScanner.skipHorizontal(text, index);
        if (rest < text.length() && text.charAt(rest) == '#' && rest > index) return lineEnd(text, rest);
        return rest == text.length() || SecretAssignmentScanner.newline(text.charAt(rest)) ? rest : -1;
    }

    /**
     * Écrit le masque de la valeur placée en {@code value}, corps multiligne compris, et retourne sa fin.
     * {@code keyColumn} est la colonne d'une clé YAML en tête de ligne, ou {@link Integer#MAX_VALUE} ;
     * {@code enclosing} est la quote de la chaîne qui contient la valeur, ou {@code 0}.
     */
    int appendMaskedValue(int value, int keyColumn, char enclosing, StringBuilder output) {
        Body body = bodyAt(value, keyColumn);
        if (body == null) return SecretAssignmentScanner.appendMaskedValue(text, value, enclosing, output);
        if (body.delimiter() == null) {
            output.append(text, value, body.headerEnd());
        } else {
            output.append(body.delimiter()).append(REDACTED);
        }
        appendMaskedLines(text, body.headerEnd(), body.end(), output);
        return body.end();
    }

    /**
     * Recopie les seuls séparateurs de lignes de {@code [from, to)}, valeur déjà masquée. Un CR et un LF qui
     * ne se suivaient pas restent deux séparateurs : le marqueur s'intercale entre eux.
     */
    static void appendNewlines(String text, int from, int to, StringBuilder output) {
        int carriageReturn = -1;
        for (int index = from; index < to; index++) {
            char c = text.charAt(index);
            if (!SecretAssignmentScanner.newline(c)) continue;
            if (c == '\n' && carriageReturn >= 0 && carriageReturn < index - 1) output.append(REDACTED);
            output.append(c);
            carriageReturn = c == '\r' ? index : -1;
        }
        if (carriageReturn >= 0 && carriageReturn < to - 1 && text.startsWith("\n", to)) output.append(REDACTED);
    }

    /** Recopie {@code [from, to)} en masquant chaque ligne non vide ; les séparateurs de lignes sont conservés. */
    static void appendMaskedLines(String text, int from, int to, StringBuilder output) {
        int index = from;
        while (index < to) {
            if (SecretAssignmentScanner.newline(text.charAt(index))) {
                output.append(text.charAt(index++));
            } else {
                int end = Math.min(to, lineEnd(text, index));
                appendMaskedLine(text, index, end, output);
                index = end;
            }
        }
    }

    /** Masque la ligne {@code [from, to)} derrière son retrait et son signe de diff ; une ligne vide reste telle quelle. */
    static void appendMaskedLine(String text, int from, int to, StringBuilder output) {
        int first = Math.min(to, SecretAssignmentScanner.skipHorizontal(text, afterDiffSign(text, from)));
        output.append(text, from, first);
        if (first < to) output.append(REDACTED);
    }

    static int afterDiffSign(String text, int lineStart) {
        boolean sign = lineStart < text.length() && (text.charAt(lineStart) == '+' || text.charAt(lineStart) == '-');
        return sign ? lineStart + 1 : lineStart;
    }

    static int lineEnd(String text, int from) {
        return lineEnd(text, from, text.length());
    }

    /** Fin de la ligne qui contient {@code from}, au plus {@code limit}. */
    static int lineEnd(String text, int from, int limit) {
        int end = from;
        while (end < limit && !SecretAssignmentScanner.newline(text.charAt(end))) end++;
        return end;
    }

    /** Début de la ligne qui suit la fin de ligne {@code lineEnd}. */
    static int nextLine(String text, int lineEnd) {
        return SecretAssignmentScanner.skipNewline(text, lineEnd);
    }

    /** Fin du mot placé en {@code start} : lettres, chiffres, {@code _}, et {@code -} après le premier caractère. */
    private int wordEnd(int start) {
        int end = start;
        while (end < text.length() && (Character.isLetterOrDigit(text.charAt(end)) || text.charAt(end) == '_'
                || end > start && text.charAt(end) == '-')) end++;
        return end;
    }

    private static void requireWithinLimit(int length) {
        SecretAssignmentScanner.requireWithinLimit(length);
    }
}
