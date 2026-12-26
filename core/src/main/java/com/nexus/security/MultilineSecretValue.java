package com.nexus.security;

import java.util.HashMap;
import java.util.Map;

/**
 * Corps d'une valeur sensible écrite sur plusieurs lignes : scalaire YAML de bloc, heredoc ou littéral
 * triple-quoté. Un corps de plus de {@link SecretAssignmentScanner#MAX_SECRET_CHARS} caractères fait
 * refuser le contenu, jamais laisser la suite en clair.
 */
final class MultilineSecretValue {
    private static final String REDACTED = "[REDACTED]";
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
        if (!text.startsWith("<<", valueStart)) return null;
        int word = valueStart + 2;
        while (word < text.length() && "<-~".indexOf(text.charAt(word)) >= 0) word++;
        if (word < text.length() && isQuote(text.charAt(word))) word++;
        int wordEnd = word;
        while (wordEnd < text.length() && wordCharacter(text.charAt(wordEnd))) wordEnd++;
        if (wordEnd == word) return null;
        String terminator = text.substring(word, wordEnd);
        if (lastTerminators().getOrDefault(terminator, -1) < wordEnd) return null;
        int headerEnd = lineEnd(text, wordEnd);
        int bodyStart = nextLine(text, headerEnd);
        int line = bodyStart;
        while (!terminator.equals(terminatorOn(line))) {
            line = nextLine(text, lineEnd(text, line));
            requireWithinLimit(line - bodyStart - 2);
        }
        int end = Math.max(headerEnd, contentEndBefore(line));
        requireWithinLimit(end - bodyStart);
        return new Body(headerEnd, end, null);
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
        int end = start;
        while (end < text.length() && wordCharacter(text.charAt(end))) end++;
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
     * clé qui n'ouvre pas sa ligne : elle ne porte pas de scalaire de bloc.
     */
    private Body yamlBlockAt(int valueStart, int keyColumn) {
        int headerEnd = keyColumn == Integer.MAX_VALUE ? -1 : blockHeaderEnd(valueStart);
        if (headerEnd < 0) return null;
        int bodyStart = nextLine(text, headerEnd);
        int end = headerEnd;
        int line = bodyStart;
        while (line < text.length()) {
            int lineEnd = lineEnd(text, line);
            int first = SecretAssignmentScanner.skipHorizontal(text, keyColumn > 0 ? afterDiffSign(text, line) : line);
            if (first < lineEnd) {
                if (first - line <= keyColumn) break;
                requireWithinLimit(lineEnd - bodyStart);
                end = lineEnd;
            }
            line = nextLine(text, lineEnd);
        }
        return end > headerEnd ? new Body(headerEnd, end, null) : null;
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
        int end = from;
        while (end < text.length() && !SecretAssignmentScanner.newline(text.charAt(end))) end++;
        return end;
    }

    /** Début de la ligne qui suit la fin de ligne {@code lineEnd}. */
    static int nextLine(String text, int lineEnd) {
        return SecretAssignmentScanner.skipNewline(text, lineEnd);
    }

    private static boolean wordCharacter(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private static boolean isQuote(char c) {
        return c == '\'' || c == '"';
    }

    private static void requireWithinLimit(int length) {
        SecretAssignmentScanner.requireWithinLimit(length);
    }
}
