package com.nexus.security;

import java.util.regex.Pattern;

import static com.nexus.security.MultilineSecretValue.lineEnd;
import static com.nexus.security.MultilineSecretValue.nextLine;
import static com.nexus.security.SecretAssignmentScanner.asciiEquals;
import static com.nexus.security.SecretAssignmentScanner.newline;
import static com.nexus.security.SecretAssignmentScanner.skipHorizontal;

/**
 * Secrets passés à une commande reconnue : mot de passe de {@code curl -u utilisateur:motdepasse} et
 * littéral de {@code ConvertTo-SecureString}. Une variable reste visible. La passe lit un texte déjà
 * redigé et ne fait que le masquer davantage ; chaque argument est lu un nombre borné de fois.
 */
final class CommandSecretScanner {
    private static final String REDACTED = "[REDACTED]";
    private static final String CURL = "curl";
    private static final String CURL_EXE = ".exe";
    private static final String LONG_USER_OPTION = "--user";
    private static final String SECURE_STRING = "ConvertTo-SecureString";
    /** Options courtes de {@code curl} sans argument, qui peuvent précéder {@code u} dans un groupe ({@code -sSu}). */
    private static final String CURL_FLAGS = "sSkLfvigGjnOJRNIlaBq#0123456";
    /** Variable d'interpréteur, seule : {@code $NOM}, {@code ${NOM}}, {@code $env:NOM}, {@code %NOM%} ou expression de modèle. */
    private static final Pattern VARIABLE = Pattern.compile(
            "\"?+(?:\\$(?:env:)?+\\w++|\\$\\{[\\w:]++}|%\\w++%|\\$?+\\{\\{[^{}]*+}})\"?+");

    private final String text;
    private final StringBuilder output;
    private int copied;
    /** Première option {@code -AsPlainText} à partir de la dernière position demandée, lue une seule fois. */
    private int plainTextOption = -1;

    private CommandSecretScanner(String text) {
        this.text = text;
        this.output = new StringBuilder(text.length());
    }

    static String redact(String text) {
        String redacted = text.contains(CURL) ? new CommandSecretScanner(text).scanCurl() : text;
        return new CommandSecretScanner(redacted).scanSecureString();
    }

    private String result() {
        return copied == 0 ? text : output.append(text, copied, text.length()).toString();
    }

    private String scanCurl() {
        int command = text.indexOf(CURL);
        while (command >= 0) {
            int end = command + CURL.length();
            if (text.startsWith(CURL_EXE, end)) end += CURL_EXE.length();
            boolean isolated = command == 0 || !SecretAssignmentScanner.isIdentifierCharacter(text.charAt(command - 1));
            boolean arguments = end < text.length() && SecretAssignmentScanner.horizontal(text.charAt(end));
            command = text.indexOf(CURL, isolated && arguments ? scanCurlArguments(end) : end);
        }
        return result();
    }

    /** Lit les arguments jusqu'à la fin de la commande et masque les identifiants ; retourne la position atteinte. */
    private int scanCurlArguments(int from) {
        int argument = nextArgument(from);
        while (argument >= 0) {
            int end = argumentEnd(argument);
            int credentials = credentialsStart(argument, end);
            if (credentials == end) {
                credentials = nextArgument(end);
                if (credentials < 0) return end;
                end = argumentEnd(credentials);
            }
            if (credentials >= 0) maskPassword(credentials, end);
            if (text.charAt(end - 1) == ';') return end;
            argument = nextArgument(end);
            if (argument < 0) return end;
        }
        return from;
    }

    /**
     * Début de l'argument suivant de la commande, ligne prolongée par {@code \}, {@code ^} ou un accent
     * grave comprise, ou {@code -1} quand la commande finit.
     */
    private int nextArgument(int from) {
        int index = skipHorizontal(text, from);
        while (index + 1 < text.length() && "\\^`".indexOf(text.charAt(index)) >= 0 && newline(text.charAt(index + 1))) {
            index = skipHorizontal(text, nextLine(text, index + 1));
        }
        boolean ends = index >= text.length() || newline(text.charAt(index)) || "|;&`".indexOf(text.charAt(index)) >= 0;
        return ends ? -1 : index;
    }

    /**
     * Fin de l'argument placé en {@code start} : premier blanc ou accent grave hors d'un littéral cité. Un
     * littéral qui n'est pas refermé sur sa ligne court jusqu'à la fin de celle-ci s'il ouvre l'argument ;
     * ailleurs, sa quote est un caractère ordinaire.
     */
    private int argumentEnd(int start) {
        int index = start;
        while (index < text.length() && !SecretAssignmentScanner.blank(text.charAt(index)) && text.charAt(index) != '`') {
            char c = text.charAt(index);
            if (isQuote(c)) {
                int close = literalClose(index);
                if (close < 0) return index == start ? lineEnd(text, index) : unquotedEnd(index);
                index = close + 1;
            } else {
                boolean escape = c == '\\' && index + 1 < text.length() && !newline(text.charAt(index + 1));
                index += escape ? 2 : 1;
            }
        }
        return Math.max(index, start + 1);
    }

    private int unquotedEnd(int from) {
        int index = from;
        while (index < text.length() && !SecretAssignmentScanner.blank(text.charAt(index))) index++;
        return index;
    }

    /** Position de la quote qui ferme le littéral ouvert en {@code start} sur sa ligne, ou {@code -1}. */
    private int literalClose(int start) {
        char quote = text.charAt(start);
        int index = start + 1;
        while (index < text.length() && !newline(text.charAt(index))) {
            char c = text.charAt(index);
            if (c == quote) return index;
            boolean escape = quote == '"' && c == '\\' && index + 1 < text.length() && !newline(text.charAt(index + 1));
            index += escape ? 2 : 1;
        }
        return -1;
    }

    /**
     * Début des identifiants portés par l'argument {@code [start, end)} ({@code -uNOM:MDP},
     * {@code --user=NOM:MDP}), {@code end} quand ils sont dans l'argument suivant, {@code -1} pour un autre
     * argument.
     */
    private int credentialsStart(int start, int end) {
        if (text.charAt(start) != '-') return -1;
        if (text.startsWith(LONG_USER_OPTION, start)) {
            int next = start + LONG_USER_OPTION.length();
            if (next == end) return end;
            return text.charAt(next) == '=' ? next + 1 : -1;
        }
        int option = start + 1;
        while (option < end && CURL_FLAGS.indexOf(text.charAt(option)) >= 0) option++;
        return option < end && text.charAt(option) == 'u' ? option + 1 : -1;
    }

    /** Masque ce qui suit le premier {@code :} des identifiants, sauf une variable seule ; la quote fermante reste visible. */
    private void maskPassword(int start, int end) {
        int colon = passwordSeparator(start, end);
        if (colon < 0) return;
        int password = colon + 1;
        int close = end;
        char quote = text.charAt(start);
        boolean quoted = isQuote(quote) && literalClose(start) == end - 1;
        if (quoted) close--;
        boolean literal = quoted && quote == '\'';
        if (password >= close || !literal && isVariable(password, close)) return;
        mask(password, close);
    }

    /** Premier {@code :} hors d'une référence {@code ${…}} ou {@code $env:}, ou {@code -1}. */
    private int passwordSeparator(int start, int end) {
        int index = start;
        while (index < end) {
            if (text.startsWith("$env:", index)) {
                index += "$env:".length();
            } else if (text.charAt(index) == ':') {
                return index;
            } else {
                index++;
            }
        }
        return -1;
    }

    private String scanSecureString() {
        int index = 0;
        while (index < text.length()) {
            char c = text.charAt(index);
            boolean command = (c == 'C' || c == 'c') && asciiEquals(text, index, SECURE_STRING);
            if (command) {
                maskPipedLiteral(index);
                index = scanSecureStringArguments(index + SECURE_STRING.length());
            } else {
                index++;
            }
        }
        return result();
    }

    /** Masque le littéral envoyé par {@code "…" | ConvertTo-SecureString}. */
    private void maskPipedLiteral(int command) {
        int pipe = previousNonBlank(command);
        if (pipe < 0 || text.charAt(pipe) != '|') return;
        int close = previousNonBlank(pipe);
        if (close < copied || close < 0 || !isQuote(text.charAt(close))) return;
        int open = close - 1;
        while (open >= copied && !newline(text.charAt(open)) && text.charAt(open) != text.charAt(close)) open--;
        if (open >= copied && text.charAt(open) == text.charAt(close)) maskLiteral(open, close);
    }

    private int previousNonBlank(int from) {
        int index = from - 1;
        while (index >= copied && SecretAssignmentScanner.horizontal(text.charAt(index))) index--;
        return index < copied ? -1 : index;
    }

    /**
     * Masque les littéraux cités des arguments, et un mot nu quand {@code -AsPlainText} atteste un
     * appel : la prose qui cite la commande reste intacte. Retourne la position atteinte.
     */
    private int scanSecureStringArguments(int from) {
        int index = skipHorizontal(text, from);
        if (index == from) return from;
        int end = argumentsEnd(index);
        boolean plainText = plainTextOptionAfter(from) < end;
        while (index < end && "|;)`".indexOf(text.charAt(index)) < 0) {
            char c = text.charAt(index);
            if (isQuote(c)) {
                int close = powerShellLiteralClose(index, end);
                maskLiteral(index, close);
                index = Math.min(end, close + 1);
            } else if (c == '(' && index + 1 < end && isQuote(text.charAt(index + 1))) {
                index++;
            } else {
                int wordEnd = Math.min(end, Math.max(index + 1, unquotedEnd(index)));
                if (plainText && "$-(@[".indexOf(c) < 0) mask(index, wordEnd);
                index = wordEnd;
                // Un accent grave final ferme la citation de la commande, ou la prolonge sur la ligne suivante.
                if (text.charAt(index - 1) == '`') return index;
            }
            index = skipHorizontal(text, index);
        }
        return index;
    }

    /** Fin de la ligne, ou première occurrence suivante de la commande : chaque caractère est lu un nombre borné de fois. */
    private int argumentsEnd(int from) {
        int index = from;
        while (index < text.length() && !newline(text.charAt(index)) && !asciiEquals(text, index, SECURE_STRING)) index++;
        return index;
    }

    private int plainTextOptionAfter(int from) {
        if (plainTextOption < from) {
            plainTextOption = from;
            while (plainTextOption < text.length() && !asciiEquals(text, plainTextOption, "-AsPlainText")) plainTextOption++;
        }
        return plainTextOption < text.length() ? plainTextOption : Integer.MAX_VALUE;
    }

    /** Fin d'un littéral PowerShell : quote doublée et accent grave d'échappement en font partie ; fin de ligne sinon. */
    private int powerShellLiteralClose(int open, int end) {
        char quote = text.charAt(open);
        int index = open + 1;
        while (index < end) {
            char c = text.charAt(index);
            boolean doubled = c == quote && index + 1 < end && text.charAt(index + 1) == quote;
            if (c == quote && !doubled) return index;
            index += doubled || c == '`' && quote == '"' ? 2 : 1;
        }
        return end;
    }

    private void maskLiteral(int open, int close) {
        boolean variable = text.charAt(open) == '"' && isVariable(open + 1, close);
        if (close > open + 1 && !variable) mask(open + 1, close);
    }

    private boolean isVariable(int from, int to) {
        return VARIABLE.matcher(text).region(from, to).matches();
    }

    private void mask(int from, int to) {
        SecretAssignmentScanner.requireWithinLimit(to - from);
        output.append(text, copied, from).append(REDACTED);
        copied = to;
    }

    private static boolean isQuote(char c) {
        return c == '"' || c == '\'';
    }
}
