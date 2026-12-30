package com.nexus.security.redaction;

import static com.nexus.security.redaction.MultilineSecretValue.lineEnd;
import static com.nexus.security.redaction.MultilineSecretValue.nextLine;
import static com.nexus.security.redaction.SecretAssignmentScanner.REDACTED;
import static com.nexus.security.redaction.SecretAssignmentScanner.asciiEquals;
import static com.nexus.security.redaction.SecretAssignmentScanner.horizontal;
import static com.nexus.security.redaction.SecretAssignmentScanner.isQuote;
import static com.nexus.security.redaction.SecretAssignmentScanner.isSensitiveKey;
import static com.nexus.security.redaction.SecretAssignmentScanner.keyEnd;
import static com.nexus.security.redaction.SecretAssignmentScanner.newline;
import static com.nexus.security.redaction.SecretAssignmentScanner.skipHorizontal;

/**
 * Déclarations de déploiement à nom sensible : instructions {@code ENV} et {@code ARG}, directive
 * {@code #define}, affectations {@code ?=}, {@code ??=} et {@code ||=}, et {@code default} d'un bloc Terraform {@code variable}. La
 * passe lit un texte déjà redigé et ne fait que le masquer davantage.
 */
final class DeploymentSecretScanner {
    private static final String CONDITIONAL_ASSIGNMENT = "?=";
    private static final String OR_ASSIGNMENT = "||=";
    private static final String ONBUILD = "ONBUILD";
    private static final String DEFINE = "define";
    private static final String VARIABLE = "variable";
    private static final String DEFAULT = "default";

    private final String text;
    private final StringBuilder output;
    private final MultilineSecretValue values;
    private final ConfigurationLexer lexer;
    /** Fin de la partie de {@code text} déjà écrite. */
    private int copied;

    private DeploymentSecretScanner(String text) {
        this.text = text;
        this.output = new StringBuilder(text.length());
        this.values = new MultilineSecretValue(text);
        this.lexer = new ConfigurationLexer(text, values);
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
     * {@code :} est une affectation, traitée ailleurs. Une forme qui peut être de la prose
     * ({@code arg password is required}, {@code # define password rules here}) exige une valeur d'un seul
     * mot ou littéral.
     */
    static int declarationValueStart(String text, int line, int end) {
        int word = instructionStart(text, line);
        int keyword = afterOnbuild(text, word);
        int key = afterKeyword(text, keyword);
        if (key < 0) return -1;
        int keyEnd = keyEnd(text, key);
        int parameters = text.startsWith("#", keyword) ? macroParametersEnd(text, keyEnd, end) : keyEnd;
        int value = skipHorizontal(text, parameters);
        // Une macro à paramètres sans littéral est du code : #define TOKEN(x) call(x).
        if (parameters > keyEnd && (value >= end || !isQuote(text.charAt(value)))) return -1;
        boolean separated = value > parameters && value < end && text.charAt(value) != '=' && text.charAt(value) != ':';
        if (!separated || !isSensitiveKey(text, key, keyEnd)) return -1;
        boolean canonical = keyword > word || text.startsWith("ENV", keyword) || text.startsWith("ARG", keyword)
                || text.startsWith("#" + DEFINE, keyword);
        return canonical || isSingleWord(text, value, end) ? value : -1;
    }

    /** Position après la liste de paramètres collée au nom d'une macro, ou {@code nameEnd} sans liste. */
    private static int macroParametersEnd(String text, int nameEnd, int end) {
        if (!text.startsWith("(", nameEnd)) return nameEnd;
        int index = nameEnd;
        while (index < end && text.charAt(index) != ')') index++;
        return index < end ? index + 1 : nameEnd;
    }

    /** Vrai quand la ligne placée en {@code line} ouvre une instruction Docker {@code ENV} ou {@code ARG}. */
    static boolean isInstruction(String text, int line) {
        int keyword = afterOnbuild(text, instructionStart(text, line));
        return !text.startsWith("#", keyword) && afterKeyword(text, keyword) >= 0;
    }

    private static int instructionStart(String text, int line) {
        return skipHorizontal(text, MultilineSecretValue.afterDiffSign(text, line));
    }

    private static int afterOnbuild(String text, int word) {
        if (!asciiEquals(text, word, ONBUILD)) return word;
        int next = skipHorizontal(text, word + ONBUILD.length());
        return next > word + ONBUILD.length() ? next : word;
    }

    /** Position après {@code ENV}, {@code ARG}, casse ignorée, ou {@code #define} et ses blancs, ou {@code -1}. */
    private static int afterKeyword(String text, int keyword) {
        int end = -1;
        if (text.startsWith("#", keyword)) {
            int directive = skipHorizontal(text, keyword + 1);
            if (text.startsWith(DEFINE, directive)) end = directive + DEFINE.length();
        } else if (asciiEquals(text, keyword, "ENV") || asciiEquals(text, keyword, "ARG")) {
            end = keyword + "ENV".length();
        }
        int next = end < 0 ? -1 : skipHorizontal(text, end);
        return next > end ? next : -1;
    }

    /** Vrai quand {@code [value, end)}, blancs et {@code \} de continuation exclus, est un mot, ou commence par une quote. */
    private static boolean isSingleWord(String text, int value, int end) {
        if (isQuote(text.charAt(value))) return true;
        int index = value;
        while (index < end && !horizontal(text.charAt(index))) index++;
        index = skipHorizontal(text, index);
        if (index < end && text.charAt(index) == '\\') index = skipHorizontal(text, index + 1);
        return index >= end;
    }

    private void maskToLineEnd(int value, int end) {
        int trimmed = end;
        while (horizontal(text.charAt(trimmed - 1))) trimmed--;
        SecretAssignmentScanner.requireWithinLimit(trimmed - value);
        output.append(text, copied, value).append(REDACTED);
        copied = trimmed;
    }

    private int maskConditionalAssignments(int line, int end) {
        int lineLimit = end;
        int operator = conditionalOperator(line, lineLimit);
        int from = line;
        while (operator >= 0) {
            int next = text.indexOf('=', operator) + 1;
            int value = skipHorizontal(text, next);
            if (followsSensitiveKey(from, operator) && value < lineLimit && text.charAt(value) != '#') {
                next = maskValue(value);
                if (next > lineLimit) lineLimit = lineEnd(text, next);
            }
            from = next;
            operator = conditionalOperator(next, lineLimit);
        }
        return lineLimit;
    }

    /** Position du premier {@code ?=} ou {@code ||=} de {@code [from, end)}, ou {@code -1}. */
    private int conditionalOperator(int from, int end) {
        for (int index = from; index + 1 < end; index++) {
            char c = text.charAt(index);
            if (c == '?' && text.startsWith(CONDITIONAL_ASSIGNMENT, index)) return index;
            if (c == '|' && index + 2 < end && text.startsWith(OR_ASSIGNMENT, index)) return index;
        }
        return -1;
    }

    /** Vrai quand une clé sensible précède l'opérateur ; le premier {@code ?} de {@code ??=} n'en fait pas partie. */
    private boolean followsSensitiveKey(int from, int operator) {
        int keyEnd = operator;
        if (keyEnd > from && text.charAt(operator) == '?' && text.charAt(keyEnd - 1) == '?') keyEnd--;
        while (keyEnd > from && horizontal(text.charAt(keyEnd - 1))) keyEnd--;
        int key = keyEnd;
        while (key > from && SecretAssignmentScanner.isKeyCharacter(text.charAt(key - 1))) key--;
        return isSensitiveKey(text, key, keyEnd);
    }

    /** Masque la valeur placée en {@code value}, corps multiligne compris ; retourne sa fin. */
    private int maskValue(int value) {
        output.append(text, copied, value);
        copied = values.appendMaskedValue(value, Integer.MAX_VALUE, (char) 0, output);
        return copied;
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
     * Masque chaque {@code default} de premier niveau du bloc ouvert avant {@code from}, sans lire les
     * accolades des commentaires, des chaînes et des heredocs. La recherche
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
            int opaque = lexer.opaqueEnd(index);
            if (opaque > index) {
                index = opaque;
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

    /** Une liste, un objet ou un appel ({@code tomap({…})}) est masqué jusqu'à son fermant, sur plusieurs lignes au besoin. */
    private int maskDefaultValue(int value) {
        int group = groupStart(value);
        if (group < 0) return maskValue(value);
        int end = lexer.groupEnd(group);
        SecretAssignmentScanner.requireWithinLimit(end - 1 - value);
        output.append(text, copied, value).append(REDACTED);
        MultilineSecretValue.appendNewlines(text, value, end, output);
        copied = end;
        return end;
    }

    /** Ouvrant du groupe ou de l'appel qui forme la valeur, ou {@code -1} pour un littéral ou un scalaire. */
    private int groupStart(int value) {
        if (text.startsWith(REDACTED, value)) return -1;
        int name = keyEnd(text, value);
        char first = name < text.length() ? text.charAt(name) : 0;
        return first == '(' || name == value && (first == '{' || first == '[') ? name : -1;
    }
}
