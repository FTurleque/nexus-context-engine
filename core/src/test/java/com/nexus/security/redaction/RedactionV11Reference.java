package com.nexus.security.redaction;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Référence figée de la redaction des affectations, des en-têtes {@code Bearer} et des mots de passe
 * d'URL sous la politique {@code secret-redaction-v11} : boucle de {@code SecretAssignmentScanner} et
 * motifs {@code BEARER}, {@code URI_CREDENTIAL} et {@code URI_TOKEN_USER} recopiés tels quels. Elle sert à prouver qu'aucun
 * fragment masqué sous v11 ne devient visible sous v12 (skill {@code nexus-redaction-change}, étape 2).
 */
final class RedactionV11Reference {
    private static final int MAX_SECRET_CHARS = 4096;
    private static final int MAX_URI_USER_CHARS = 1024;
    private static final String REDACTED = "[REDACTED]";
    private static final Pattern SENSITIVE_KEY_COMPONENT = Pattern.compile(
            "(?i)(?:^|[_.-])(?:api[_-]?key|access[_-]?token|auth[_-]?token|client[_-]?secret|"
                    + "secret[_-]?access[_-]?key|access[_-]?key|private[_-]?key|secret[_-]?key|"
                    + "password|passwd|pwd|secret|token|auth|credentials|authorization)(?=$|[_.-])");
    private static final Pattern BEARER = Pattern.compile(
            "(?i)\\b(Bearer[ \\t]++)[A-Za-z0-9._~+/-]{16," + MAX_SECRET_CHARS + "}+=*+");
    private static final Pattern URI_TOKEN_USER = Pattern.compile(
            "(?i)(\\b[a-z][a-z0-9+.-]{0,31}+://)[A-Za-z0-9_-]{20," + MAX_URI_USER_CHARS + "}+(@)");
    private static final Pattern URI_CREDENTIAL = Pattern.compile(
            "(?i)(\\b[a-z][a-z0-9+.-]{0,31}+://[^\\s/:@]{1," + MAX_URI_USER_CHARS + "}+:)"
                    + "([^\\s/@]{3," + MAX_SECRET_CHARS + "}+)(@)");

    private RedactionV11Reference() { }

    /**
     * Passe {@code Bearer}, scanner puis motifs d'URL v11. Les autres passes (jetons à préfixe, JWT,
     * option, XML) ne sont pas rejouées : les corpus qui comparent ce rendu à celui de v12 n'en
     * contiennent pas, et les jetons {@code hf_}, {@code ya29.}, {@code SG.} et Slack, absents de v11,
     * y restent en clair comme dans la v11.
     */
    static String redact(String content) {
        String redacted = redactAssignments(BEARER.matcher(content).replaceAll("$1" + REDACTED));
        if (!redacted.contains("://")) {
            return redacted;
        }
        redacted = URI_TOKEN_USER.matcher(redacted).replaceAll("$1" + REDACTED + "$2");
        return URI_CREDENTIAL.matcher(redacted).replaceAll("$1" + REDACTED + "$3");
    }

    static String redactAssignments(String content) {
        StringBuilder output = new StringBuilder(content.length());
        int cursor = 0;
        int start;
        while ((start = assignmentValueStart(content, cursor)) >= 0) {
            output.append(content, cursor, start);
            char quote = start < content.length() ? content.charAt(start) : 0;
            if (quote == '\'' || quote == '"') {
                int end = quotedEnd(content, start, quote);
                output.append(quote).append(REDACTED);
                if (end < content.length() && content.charAt(end) == quote) {
                    output.append(quote);
                    end++;
                }
                cursor = end;
            } else {
                int end = scalarEnd(content, start);
                int trimmed = end;
                while (trimmed > start && horizontal(content.charAt(trimmed - 1))) trimmed--;
                output.append(REDACTED).append(content, trimmed, end);
                cursor = end;
            }
        }
        return output.append(content, cursor, content.length()).toString();
    }

    private static int assignmentValueStart(String text, int cursor) {
        Matcher sensitive = SENSITIVE_KEY_COMPONENT.matcher(text);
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
                    cursor = Math.max(cursor + 1, end);
                    continue;
                }
                afterKey++;
            }
            if (end > begin && sensitive.region(begin, end).find()) {
                int separator = skipHorizontal(text, afterKey);
                if (separator < text.length() && (text.charAt(separator) == ':' || text.charAt(separator) == '=')) {
                    return skipHorizontal(text, separator + 1);
                }
            }
            cursor = Math.max(cursor + 1, afterKey);
        }
        return -1;
    }

    private static int skipHorizontal(String text, int start) {
        int end = start;
        while (end < text.length() && end - start < 32 && horizontal(text.charAt(end))) end++;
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

    private static int scalarEnd(String text, int start) {
        int end = text.startsWith(REDACTED, start) ? start + REDACTED.length() : start;
        while (end < text.length()) {
            char c = text.charAt(end);
            if (newline(c) || c == ',' || c == '}' || c == ']' || c == ';'
                    || (c == '#' && (end == start || horizontal(text.charAt(end - 1))))) break;
            requireWithinLimit(end - start + 1);
            end++;
        }
        return end;
    }

    private static boolean horizontal(char c) { return c == ' ' || c == '\t'; }

    private static boolean newline(char c) { return c == '\r' || c == '\n'; }

    private static void requireWithinLimit(int length) {
        if (length > MAX_SECRET_CHARS) {
            throw new OversizedSecretException();
        }
    }
}
