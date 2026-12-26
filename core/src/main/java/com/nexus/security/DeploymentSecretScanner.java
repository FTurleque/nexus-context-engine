package com.nexus.security;

import static com.nexus.security.MultilineSecretValue.lineEnd;
import static com.nexus.security.MultilineSecretValue.nextLine;
import static com.nexus.security.SecretAssignmentScanner.isSensitiveKey;
import static com.nexus.security.SecretAssignmentScanner.keyEnd;
import static com.nexus.security.SecretAssignmentScanner.newline;
import static com.nexus.security.SecretAssignmentScanner.skipHorizontal;

/**
 * Déclarations de déploiement à nom sensible : instructions {@code ENV} et {@code ARG}, directive
 * {@code #define}, affectation {@code ?=} et {@code default} d'un bloc Terraform {@code variable}. La
 * passe lit un texte déjà redigé et ne fait que le masquer davantage.
 */
final class DeploymentSecretScanner {
    private static final String REDACTED = "[REDACTED]";
    private static final String CONDITIONAL_ASSIGNMENT = "?=";
    private static final String VARIABLE = "variable";
    private static final String DEFAULT = "default";

    private final String text;
    private final StringBuilder output;
    private final MultilineSecretValue values;
    /** Fin de la partie de {@code text} déjà écrite. */
    private int copied;

    private DeploymentSecretScanner(String text) {
        this.text = text;
        this.output = new StringBuilder(text.length());
        this.values = new MultilineSecretValue(text);
    }

    /** Les blocs {@code variable} ont leur passe : un bloc non refermé ne cache pas les déclarations qui le suivent. */
    static String redact(String text) {
        String redacted = text.contains(VARIABLE) ? new DeploymentSecretScanner(text).scan(true) : text;
        return new DeploymentSecretScanner(redacted).scan(false);
    }

    private String scan(boolean variableBlocks) {
        int line = 0;
        while (line < text.length()) {
            int end = lineEnd(text, line);
            line = nextLine(text, variableBlocks ? scanVariableBlock(line, end) : scanLine(line, end));
        }
        return copied == 0 ? text : output.append(text, copied, text.length()).toString();
    }

    private int scanVariableBlock(int line, int end) {
        int block = variableBlockStart(line, end);
        return block < 0 ? end : lineEnd(text, maskDefault(block));
    }

    /** Masque les déclarations de la ligne {@code [line, end)} ; retourne une fin de ligne, au-delà d'une valeur multiligne. */
    private int scanLine(int line, int end) {
        int declaration = declarationValueStart(text, line, end);
        if (declaration < 0) return maskConditionalAssignments(line, end);
        maskToLineEnd(declaration, end);
        return end;
    }

    /**
     * Début de la valeur d'une ligne {@code ENV CLÉ valeur}, {@code ARG CLÉ valeur} ou
     * {@code #define CLÉ valeur} dont la clé est sensible, ou {@code -1}. Une clé suivie de {@code =} ou
     * {@code :} est une affectation, traitée ailleurs.
     */
    static int declarationValueStart(String text, int line, int end) {
        int word = skipHorizontal(text, MultilineSecretValue.afterDiffSign(text, line));
        int key = afterKeyword(text, word);
        if (key < 0) return -1;
        int keyEnd = keyEnd(text, key);
        int value = skipHorizontal(text, keyEnd);
        boolean separated = value > keyEnd && value < end && text.charAt(value) != '=' && text.charAt(value) != ':';
        return separated && isSensitiveKey(text, key, keyEnd) ? value : -1;
    }

    /** Position après {@code ENV}, {@code ARG} (majuscules ou minuscules) ou {@code #define} et ses blancs, ou {@code -1}. */
    private static int afterKeyword(String text, int word) {
        int keyword = text.startsWith("ONBUILD ", word) ? skipHorizontal(text, word + "ONBUILD ".length()) : word;
        int end = -1;
        if (text.startsWith("#", word)) {
            int directive = skipHorizontal(text, word + 1);
            if (text.startsWith("define", directive)) end = directive + "define".length();
        } else if (text.startsWith("ENV", keyword) || text.startsWith("ARG", keyword)
                || text.startsWith("env", keyword) || text.startsWith("arg", keyword)) {
            end = keyword + "ENV".length();
        }
        int next = end < 0 ? -1 : skipHorizontal(text, end);
        return next > end ? next : -1;
    }

    private void maskToLineEnd(int value, int end) {
        int trimmed = end;
        while (SecretAssignmentScanner.horizontal(text.charAt(trimmed - 1))) trimmed--;
        SecretAssignmentScanner.requireWithinLimit(trimmed - value);
        output.append(text, copied, value).append(REDACTED);
        copied = trimmed;
    }

    private int maskConditionalAssignments(int line, int end) {
        int lineLimit = end;
        int operator = indexOf(CONDITIONAL_ASSIGNMENT, line, lineLimit);
        int from = line;
        while (operator >= 0) {
            int next = operator + CONDITIONAL_ASSIGNMENT.length();
            int value = skipHorizontal(text, next);
            if (followsSensitiveKey(from, operator) && value < lineLimit && text.charAt(value) != '#') {
                next = maskValue(value);
                if (next > lineLimit) lineLimit = lineEnd(text, next);
            }
            from = next;
            operator = indexOf(CONDITIONAL_ASSIGNMENT, next, lineLimit);
        }
        return lineLimit;
    }

    private int indexOf(String word, int from, int end) {
        for (int index = from; index + word.length() <= end; index++) {
            if (text.startsWith(word, index)) return index;
        }
        return -1;
    }

    private boolean followsSensitiveKey(int from, int operator) {
        int keyEnd = operator;
        while (keyEnd > from && SecretAssignmentScanner.horizontal(text.charAt(keyEnd - 1))) keyEnd--;
        int key = keyEnd;
        while (key > from && SecretAssignmentScanner.isKeyCharacter(text.charAt(key - 1))) key--;
        return isSensitiveKey(text, key, keyEnd);
    }

    /** Masque la valeur placée en {@code value}, corps multiligne compris ; retourne sa fin. */
    private int maskValue(int value) {
        output.append(text, copied, value);
        copied = appendMaskedValue(text, value, Integer.MAX_VALUE, values, output);
        return copied;
    }

    /**
     * Écrit le masque de la valeur placée en {@code value}. {@code keyColumn} est la colonne d'une clé YAML
     * en tête de ligne, ou {@link Integer#MAX_VALUE}. Retourne la fin de la valeur.
     */
    static int appendMaskedValue(String text, int value, int keyColumn, MultilineSecretValue values, StringBuilder output) {
        MultilineSecretValue.Body body = values.bodyAt(value, keyColumn);
        if (body == null) return SecretAssignmentScanner.appendMaskedValue(text, value, (char) 0, output);
        if (body.delimiter() == null) {
            output.append(text, value, body.headerEnd());
        } else {
            output.append(body.delimiter()).append(REDACTED);
        }
        MultilineSecretValue.appendMaskedLines(text, body.headerEnd(), body.end(), output);
        return body.end();
    }

    /** Position après l'accolade d'un bloc {@code variable "nom" {} dont le nom est sensible, ou {@code -1}. */
    private int variableBlockStart(int line, int end) {
        int word = skipHorizontal(text, MultilineSecretValue.afterDiffSign(text, line));
        if (!text.startsWith(VARIABLE, word)) return -1;
        int name = skipHorizontal(text, word + VARIABLE.length());
        boolean quoted = text.startsWith("\"", name);
        if (quoted) name++;
        int nameEnd = keyEnd(text, name);
        if (!isSensitiveKey(text, name, nameEnd)) return -1;
        int brace = skipHorizontal(text, quoted && text.startsWith("\"", nameEnd) ? nameEnd + 1 : nameEnd);
        return brace < end && text.charAt(brace) == '{' ? brace + 1 : -1;
    }

    /**
     * Masque chaque {@code default} de premier niveau du bloc ouvert avant {@code from}. La recherche
     * s'arrête à l'accolade fermante ou au prochain bloc {@code variable}. Retourne la position atteinte.
     */
    private int maskDefault(int from) {
        int depth = 1;
        int index = from;
        while (index < text.length() && depth > 0) {
            char c = text.charAt(index);
            if (newline(c)) {
                index = nextLine(text, index);
                int word = skipHorizontal(text, MultilineSecretValue.afterDiffSign(text, index));
                if (text.startsWith(VARIABLE + " ", word)) return index - 1;
                continue;
            }
            if (c == '"') {
                index = afterString(index);
                continue;
            }
            int keyEnd = depth == 1 ? keyEnd(text, index) : index;
            if (keyEnd > index) {
                int value = isDefault(index, keyEnd) ? assignedValue(keyEnd) : -1;
                index = value >= 0 ? maskDefaultValue(value) : keyEnd;
                continue;
            }
            if (c == '{') depth++;
            if (c == '}') depth--;
            index++;
        }
        return index;
    }

    private boolean isDefault(int begin, int end) {
        return end - begin == DEFAULT.length() && text.startsWith(DEFAULT, begin);
    }

    /** Valeur non vide derrière le {@code =} qui suit {@code keyEnd}, ou {@code -1}. */
    private int assignedValue(int keyEnd) {
        int equals = skipHorizontal(text, keyEnd);
        if (!text.startsWith("=", equals)) return -1;
        int value = skipHorizontal(text, equals + 1);
        return value < text.length() && !newline(text.charAt(value)) ? value : -1;
    }

    /** Une liste ou un objet est masqué jusqu'à son fermant, sur plusieurs lignes au besoin. */
    private int maskDefaultValue(int value) {
        char first = text.charAt(value);
        if (first != '{' && first != '[' || text.startsWith(REDACTED, value)) return maskValue(value);
        int end = groupEnd(value);
        output.append(text, copied, value).append(REDACTED);
        for (int index = value; index < end; index++) {
            if (newline(text.charAt(index))) output.append(text.charAt(index));
        }
        copied = end;
        return end;
    }

    /** Position après le fermant du groupe ouvert en {@code start}, ou fin du texte. */
    private int groupEnd(int start) {
        int depth = 0;
        int index = start;
        while (index < text.length()) {
            SecretAssignmentScanner.requireWithinLimit(index - start);
            char c = text.charAt(index);
            if (c == '"') {
                index = afterString(index);
                continue;
            }
            if (c == '{' || c == '[') depth++;
            if (c == '}' || c == ']') depth--;
            index++;
            if (depth == 0) return index;
        }
        return index;
    }

    /** Position après la chaîne ouverte en {@code start}, ou fin de sa ligne quand elle n'est pas refermée. */
    private int afterString(int start) {
        int index = start + 1;
        while (index < text.length() && !newline(text.charAt(index))) {
            char c = text.charAt(index);
            if (c == '"') return index + 1;
            boolean escape = c == '\\' && index + 1 < text.length() && !newline(text.charAt(index + 1));
            index += escape ? 2 : 1;
        }
        return index;
    }
}
