package com.nexus.security.redaction;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.nexus.security.redaction.MultilineSecretValue.lineEnd;
import static com.nexus.security.redaction.MultilineSecretValue.nextLine;
import static com.nexus.security.redaction.SecretAssignmentScanner.REDACTED;
import static com.nexus.security.redaction.SecretAssignmentScanner.blank;
import static com.nexus.security.redaction.SecretAssignmentScanner.horizontal;
import static com.nexus.security.redaction.SecretAssignmentScanner.isQuote;
import static com.nexus.security.redaction.SecretAssignmentScanner.newline;
import static com.nexus.security.redaction.SecretAssignmentScanner.skipHorizontal;

/**
 * Option sensible écrite en élément de liste ({@code ["--password","x"]}, éléments d'une liste YAML) :
 * l'élément qui la suit est masqué. Un élément qui commence par {@code -} est une autre option et reste
 * visible. La passe lit un texte déjà redigé et ne fait que le masquer davantage.
 */
final class ListOptionSecretScanner {
    private static final Pattern OPTION =
            Pattern.compile("(?i)([\"']?+)" + SensitiveContentRedactor.OPTION_NAME + "\\1");
    /** Retrait, signe de diff et tiret de liste d'un élément YAML. */
    private static final Pattern ITEM_PREFIX = Pattern.compile("[ \\t]*+(?:[+-][ \\t]*+)?-[ \\t]++");
    private static final int MAX_ITEM_PREFIX = 64;

    private final String text;
    private final StringBuilder output = new StringBuilder();
    private int copied;

    private ListOptionSecretScanner(String text) {
        this.text = text;
    }

    static String redact(String text) {
        if (text.indexOf('-') < 0) {
            return text;
        }
        ListOptionSecretScanner scanner = new ListOptionSecretScanner(text);
        Matcher option = OPTION.matcher(text);
        while (option.find()) {
            scanner.maskFollowing(option.start(), option.end());
        }
        return scanner.copied == 0 ? text : scanner.output.append(text, scanner.copied, text.length()).toString();
    }

    private void maskFollowing(int start, int end) {
        int lineStart = lineStart(start);
        boolean item = start - lineStart <= MAX_ITEM_PREFIX
                && ITEM_PREFIX.matcher(text).region(lineStart, start).matches();
        int before = start - 1;
        while (before >= 0 && blank(text.charAt(before))) {
            before--;
        }
        boolean flow = before >= 0 && (text.charAt(before) == '[' || text.charAt(before) == ',');
        if (!item && !flow) {
            return;
        }
        int after = skipHorizontal(text, end);
        if (after < text.length() && text.charAt(after) == ',') {
            maskElement(afterBlankLines(after + 1), true);
        } else if (item && (after >= text.length() || newline(text.charAt(after)) || text.charAt(after) == '#')) {
            maskElement(nextItem(text.indexOf('-', lineStart) - lineStart, lineEnd(text, after)), false);
        }
    }

    /** Début de l'élément suivant, après blancs, fins de ligne et signes de diff. */
    private int afterBlankLines(int from) {
        int index = skipHorizontal(text, from);
        while (index < text.length() && newline(text.charAt(index))) {
            index = skipHorizontal(text, nextLine(text, index));
            if (index + 1 < text.length() && (text.charAt(index) == '+' || text.charAt(index) == '-')
                    && horizontal(text.charAt(index + 1))) {
                index = skipHorizontal(text, index + 1);
            }
        }
        return index;
    }

    /** Valeur du tiret de liste suivant au même retrait, lignes vides et commentaires passés, ou la fin. */
    private int nextItem(int column, int headerEnd) {
        int line = nextLine(text, headerEnd);
        while (line < text.length()) {
            int first = skipHorizontal(text, line);
            if (first < text.length() && !newline(text.charAt(first)) && text.charAt(first) != '#') {
                boolean sameList = first - line == column && text.charAt(first) == '-'
                        && first + 1 < text.length() && horizontal(text.charAt(first + 1));
                return sameList ? skipHorizontal(text, first + 1) : text.length();
            }
            line = nextLine(text, lineEnd(text, first));
        }
        return text.length();
    }

    private void maskElement(int start, boolean flow) {
        if (start >= text.length()) {
            return;
        }
        char first = text.charAt(start);
        boolean quoted = isQuote(first);
        int from = quoted ? start + 1 : start;
        if (from >= text.length() || text.charAt(from) == '-' || text.startsWith(REDACTED, from)
                || !quoted && (newline(first) || "[]{}#,".indexOf(first) >= 0)) {
            return;
        }
        int end = quoted ? quotedEnd(from, first) : bareEnd(from, flow);
        if (end <= from || from < copied) {
            return;
        }
        SecretAssignmentScanner.requireWithinLimit(end - from);
        output.append(text, copied, from).append(REDACTED);
        copied = end;
    }

    private int quotedEnd(int from, char quote) {
        int index = from;
        while (index < text.length() && !newline(text.charAt(index)) && text.charAt(index) != quote) {
            SecretAssignmentScanner.requireWithinLimit(index - from + 1);
            index += text.charAt(index) == '\\' && index + 1 < text.length() && !newline(text.charAt(index + 1))
                    ? 2 : 1;
        }
        return Math.min(index, text.length());
    }

    private int bareEnd(int from, boolean flow) {
        int index = from;
        while (index < text.length() && !newline(text.charAt(index))
                && !(flow && ",]}".indexOf(text.charAt(index)) >= 0)
                && !(text.charAt(index) == '#' && horizontal(text.charAt(index - 1)))) {
            SecretAssignmentScanner.requireWithinLimit(index - from + 1);
            index++;
        }
        while (index > from && horizontal(text.charAt(index - 1))) {
            index--;
        }
        return index;
    }

    private int lineStart(int index) {
        int start = index;
        while (start > 0 && !newline(text.charAt(start - 1))) {
            start--;
        }
        return start;
    }
}
