package com.nexus.security.redaction;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.nexus.security.redaction.MultilineSecretValue.lineEnd;
import static com.nexus.security.redaction.MultilineSecretValue.nextLine;
import static com.nexus.security.redaction.SecretAssignmentScanner.REDACTED;
import static com.nexus.security.redaction.SecretAssignmentScanner.asciiEquals;
import static com.nexus.security.redaction.SecretAssignmentScanner.isQuote;
import static com.nexus.security.redaction.SecretAssignmentScanner.newline;
import static com.nexus.security.redaction.SecretAssignmentScanner.skipHorizontal;

/**
 * Secrets passés à une commande reconnue : mot de passe de {@code curl -u utilisateur:motdepasse} et
 * littéral de {@code ConvertTo-SecureString}. Une variable reste visible. La passe lit un texte déjà
 * redigé et ne fait que le masquer davantage ; chaque caractère est lu un nombre borné de fois.
 */
final class CommandSecretScanner {
    private static final String CURL = "curl";
    private static final String CURL_EXE = ".exe";
    /** Littéraux de plusieurs lignes lus dans une même commande ; la lecture reprend ensuite après le premier. */
    private static final int MAX_MULTILINE_LITERALS = 4;
    /** Commandes emboîtées, chacune lue dans le littéral de la précédente, qui peuvent suivre un littéral de plusieurs lignes. */
    private static final int MAX_REREADINGS = 4;
    private static final String LONG_USER_OPTION = "--user";
    private static final String SECURE_STRING = "ConvertTo-SecureString";
    /** {@code -AsPlainText} ou son abréviation. */
    private static final String PLAIN_TEXT_OPTION = "-AsPlain";
    /** Options courtes de {@code curl} sans argument, qui peuvent précéder {@code u} dans un groupe ({@code -sSu}). */
    private static final String CURL_FLAGS = "sSkLfvigGjnOJRNIlaBpq#0123456";
    /** Variable d'interpréteur, seule : {@code $NOM}, {@code ${NOM}}, {@code $env:NOM}, {@code %NOM%} ou expression de modèle. */
    private static final Pattern VARIABLE = Pattern.compile(
            "\"?+(?:\\$(?:env:)?+\\w++|\\$\\{[\\w:]++}|%\\w++%|\\$?+\\{\\{[^{}]*+}})\"?+");

    /** Option d'identifiants de {@code curl} suivie d'un nom et d'un mot de passe. */
    private static final Pattern CREDENTIALS = Pattern.compile("(?<![^\\s'\"])(?:--user(?:=|[ \\t]++)"
            + "|-[sSkLfvigGjnOJRNIlaBpq#0-9]{0,32}+u[ \\t]*+)[\"']?+[^\\s\"':]{0,256}+:[^\\s\"']");

    private final String text;
    private final StringBuilder output;
    /** Première option d'identifiants à partir de la dernière position demandée, ou -1 avant toute recherche. */
    private int credentialsAt = -1;
    private int copied;
    /** Première option {@code -AsPlainText} à partir de la dernière position demandée, lue une seule fois. */
    private int plainTextOption = -1;
    /** Zone {@code [from, to)} où une apostrophe, puis un guillemet, n'a pas de fermeture. */
    private final int[] unclosedApostrophe = new int[2];
    private final int[] unclosedQuote = new int[2];
    /** Fin de la première ligne d'un littéral multiligne de la commande lue, ou {@code -1}, et leur nombre. */
    private int resumeAt;
    /** Vrai quand la commande lue se prolonge par une fin de ligne échappée. */
    private boolean continued;
    private int commandStart;
    private int multilineLiterals;
    /** Fin de la partie déjà lue par une commande, et nombre de commandes ouvertes depuis dans cette partie. */
    private int readTo;
    private int rereadings;
    /** Dernière suite de lignes prolongées vides ou commentées passée devant un argument. */
    private int skippedFrom;
    private int skippedTo;
    /** Fin de la zone où une apostrophe, puis un guillemet, n'ouvre aucun littéral envoyé à {@code ConvertTo-SecureString}. */
    private int unopenedApostrophe;
    private int unopenedQuote;

    private CommandSecretScanner(String text) {
        this.text = text;
        this.output = new StringBuilder(text.length());
    }

    static String redact(String text) {
        return new CommandSecretScanner(new CommandSecretScanner(text).scanCurl()).scanSecureString();
    }

    private String result() {
        return copied == 0 ? text : output.append(text, copied, text.length()).toString();
    }

    private String scanCurl() {
        int index = 0;
        while (index < text.length()) {
            char c = text.charAt(index);
            boolean command = (c == 'c' || c == 'C') && asciiEquals(text, index, CURL);
            index = command ? scanCurlCommand(index) : index + 1;
        }
        return result();
    }

    /** Lit la commande placée en {@code command}, éventuellement citée ; retourne la position à examiner ensuite. */
    private int scanCurlCommand(int command) {
        int end = command + CURL.length();
        if (asciiEquals(text, end, CURL_EXE)) end += CURL_EXE.length();
        if (command > 0 && SecretAssignmentScanner.isIdentifierCharacter(text.charAt(command - 1))) return end;
        boolean quoted = command > 0 && end < text.length() && isQuote(text.charAt(end)) && text.charAt(end) == text.charAt(command - 1);
        if (quoted) end++;
        boolean arguments = end < text.length()
                && (SecretAssignmentScanner.horizontal(text.charAt(end)) || nextArgument(end) >= 0 && text.charAt(end) == '\\');
        if (!arguments) return end;
        resumeAt = -1;
        continued = false;
        commandStart = command;
        rereadings = command < readTo ? rereadings + 1 : 0;
        // Au-delà, la commande finit avec sa ligne et ne fait plus revenir en arrière.
        multilineLiterals = rereadings < MAX_REREADINGS ? 0 : MAX_MULTILINE_LITERALS;
        int next = scanCurlArguments(end);
        readTo = Math.max(readTo, next);
        return resumeAt >= 0 ? resumeAt : next;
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
     * grave comprise, ou {@code -1} quand la commande finit. Une ligne de commentaire placée entre deux
     * lignes prolongées est sautée.
     */
    private int nextArgument(int from) {
        int index = afterContinuations(skipHorizontal(text, from));
        boolean ends = index >= text.length() || newline(text.charAt(index)) || "|;&`".indexOf(text.charAt(index)) >= 0;
        return ends ? -1 : index;
    }

    /**
     * Position derrière les fins de ligne prolongées placées en {@code start} et les lignes de commentaire qui
     * les suivent. La dernière suite passée est retenue : une commande citée dans un de ces commentaires ne la
     * relit pas.
     */
    private int afterContinuations(int start) {
        int index = start;
        int first = -1;
        while (index + 1 < text.length() && "\\^`".indexOf(text.charAt(index)) >= 0 && newline(text.charAt(index + 1))) {
            index = skipHorizontal(text, nextLine(text, index + 1));
            if (index >= skippedFrom && index < skippedTo) return skippedTo;
            if (first < 0) first = index;
            while (index < text.length() && text.charAt(index) == '#') {
                index = skipHorizontal(text, nextLine(text, lineEnd(text, index)));
            }
        }
        if (first >= 0) {
            continued = true;
            skippedFrom = first;
            skippedTo = index;
        }
        return index;
    }

    /**
     * Fin de l'argument placé en {@code start} : premier blanc, accent grave ou {@code \} de fin de ligne
     * hors d'un littéral cité. Un littéral peut courir sur plusieurs lignes, dans une longueur bornée. Un
     * littéral non refermé court jusqu'à la fin de sa ligne s'il ouvre l'argument ; ailleurs, sa quote est
     * un caractère ordinaire.
     */
    private int argumentEnd(int start) {
        int index = start;
        while (index < text.length() && !SecretAssignmentScanner.blank(text.charAt(index)) && text.charAt(index) != '`') {
            char c = text.charAt(index);
            boolean lineEnds = index + 1 < text.length() && newline(text.charAt(index + 1));
            if (isQuote(c)) {
                int close = argumentClose(index);
                if (close < 0) return index == start ? lineEnd(text, index) : unquotedEnd(index);
                index = close + 1;
            } else if (c == '\\' && lineEnds && index > start) {
                return index;
            } else {
                index += c == '\\' && index + 1 < text.length() && !lineEnds ? 2 : 1;
            }
        }
        return Math.max(index, start + 1);
    }

    private int unquotedEnd(int from) {
        int index = from;
        while (index < text.length() && !SecretAssignmentScanner.blank(text.charAt(index))) index++;
        return index;
    }

    /** Position de la quote qui ferme le littéral ouvert en {@code start}, sur sa ligne ou plus loin, ou {@code -1}. */
    private int argumentClose(int start) {
        int close = literalClose(start);
        if (close >= 0) return close;
        if (multilineLiterals == MAX_MULTILINE_LITERALS) {
            // La commande ne sera pas lue plus loin : des identifiants qui suivent resteraient en clair.
            if (credentialsFollow(start) && !isSourceLiteral() && multilineClose(start) >= 0) {
                throw new OversizedSecretException();
            }
            return -1;
        }
        close = multilineClose(start);
        if (close < 0) return -1;
        multilineLiterals++;
        if (resumeAt < 0) resumeAt = lineEnd(text, start);
        return close;
    }

    /**
     * Vrai quand la commande est écrite à l'intérieur d'un littéral de code source (nombre impair de
     * guillemets devant elle sur sa ligne) sans se prolonger par une fin de ligne échappée. Une commande
     * citée seule ({@code "curl"}) ou substituée ({@code "$(curl …}) reste une commande ; partout ailleurs,
     * le doute fait refuser.
     */
    private boolean isSourceLiteral() {
        int end = commandStart + CURL.length();
        if (continued || end < text.length() && isQuote(text.charAt(end))) return false;
        int quotes = 0;
        for (int index = commandStart - 1; index >= 0 && !newline(text.charAt(index)); index--) {
            // Plus loin, la ligne n'est plus lue : le doute fait refuser.
            if (commandStart - index > SecretAssignmentScanner.MAX_SECRET_CHARS) return false;
            char c = text.charAt(index);
            if (c == '`' || c == '(' && index > 0 && text.charAt(index - 1) == '$') return false;
            if (c == '"' && (index == 0 || text.charAt(index - 1) != '\\')) quotes++;
        }
        return (quotes & 1) == 1;
    }

    /** La position trouvée est retenue : le contenu n'est cherché qu'une fois. */
    private boolean credentialsFollow(int from) {
        if (credentialsAt < from) {
            Matcher credentials = CREDENTIALS.matcher(text);
            credentialsAt = credentials.find(from) ? credentials.start() : Integer.MAX_VALUE;
        }
        return credentialsAt < Integer.MAX_VALUE;
    }

    /** Une apostrophe d'interpréteur n'a pas d'échappement. */
    private int literalClose(int start) {
        char escape = text.charAt(start) == '"' ? '\\' : 0;
        return ConfigurationLexer.closingQuote(text, start, text.length(), escape, false);
    }

    /** Cherche la fermeture sur {@link SecretAssignmentScanner#MAX_SECRET_CHARS} caractères, sans relire une zone déjà vide. */
    private int multilineClose(int start) {
        char quote = text.charAt(start);
        int[] unclosed = quote == '"' ? unclosedQuote : unclosedApostrophe;
        boolean known = start >= unclosed[0] && start < unclosed[1];
        int bound = Math.min(text.length(), start + SecretAssignmentScanner.MAX_SECRET_CHARS);
        int index = known ? unclosed[1] : start + 1;
        while (index < bound) {
            char c = text.charAt(index);
            if (c == quote) return index;
            index += quote == '"' && c == '\\' ? 2 : 1;
        }
        if (!known) unclosed[0] = start;
        unclosed[1] = Math.max(unclosed[1], index);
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
        boolean quoted = isQuote(quote) && end - 1 > start && text.charAt(end - 1) == quote && literalOpens(start, end);
        // Le ; collé à un argument non cité finit la commande.
        if (quoted || text.charAt(end - 1) == ';') close--;
        boolean literal = quoted && quote == '\'';
        if (password >= close || !literal && isVariable(password, close)) return;
        char open = quoted ? 0 : enclosingQuote(start, colon);
        boolean closesInside = open != 0 && text.substring(password, close).indexOf(open) >= 0;
        boolean written = mask(password, close);
        // Sans sa quote fermante, une passe suivante chercherait la prochaine plus loin dans le texte.
        if (written && closesInside) output.append(open);
    }

    /** Quote du littéral qui contient la position {@code index} de l'argument placé en {@code start}, ou {@code 0}. */
    private char enclosingQuote(int start, int index) {
        char quote = 0;
        for (int position = start; position < index; position++) {
            char c = text.charAt(position);
            if (c == '\\' && quote != '\'') position++;
            else if (quote == 0 && isQuote(c)) quote = c;
            else if (c == quote) quote = 0;
        }
        return quote;
    }

    /** Vrai quand un seul littéral, sur une ou plusieurs lignes, occupe tout l'argument {@code [start, end)}. */
    private boolean literalOpens(int start, int end) {
        int close = literalClose(start);
        return close < 0 || close == end - 1;
    }

    /** Premier {@code :} placé hors d'une expression {@code ${…}} et du préfixe {@code $env:}, ou {@code -1}. */
    private int passwordSeparator(int start, int end) {
        int index = start;
        boolean closed = true;
        while (index < end) {
            if (text.startsWith("$env:", index)) {
                index += "$env:".length();
            } else if (closed && text.startsWith("${", index)) {
                int close = text.indexOf("}", index, end);
                closed = close >= 0;
                index = closed ? close + 1 : index + 2;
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
        if (close < 0 || !isQuote(text.charAt(close))) return;
        int open = pipedLiteralOpen(close);
        if (open >= 0) maskLiteral(open, close);
    }

    /** Quote ouvrante du littéral PowerShell fermé en {@code close}, ou {@code -1} ; une quote doublée ou échappée n'ouvre rien. */
    private int pipedLiteralOpen(int close) {
        char quote = text.charAt(close);
        int unopened = Math.max(copied, quote == '"' ? unopenedQuote : unopenedApostrophe);
        int index = close - 1;
        while (index >= unopened && !newline(text.charAt(index))) {
            if (text.charAt(index) != quote) {
                index--;
                continue;
            }
            int first = index;
            while (first > copied && text.charAt(first - 1) == quote) first--;
            boolean escaped = quote == '"' && first == index && first > copied && text.charAt(first - 1) == '`';
            if ((index - first & 1) == 0 && !escaped) return first;
            index = first - 1;
        }
        if (quote == '"') unopenedQuote = close;
        else unopenedApostrophe = close;
        return -1;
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
        if (index == from && !text.startsWith("(", index)) return from;
        int end = argumentsEnd(index);
        boolean plainText = plainTextOptionAfter(from) < end;
        int depth = 0;
        while (index < end && "|;`".indexOf(text.charAt(index)) < 0) {
            char c = text.charAt(index);
            if (c == ')' && --depth < 0) return index;
            if (isQuote(c)) {
                int close = powerShellLiteralClose(index, end);
                maskLiteral(index, close);
                index = Math.min(end, close + 1);
            } else if (c == '(' || c == ')') {
                if (c == '(') depth++;
                index++;
            } else {
                int wordEnd = secureStringWordEnd(index, end);
                // Entre parenthèses, un mot nu appartient à une expression ; ailleurs, c'est la valeur.
                if (plainText && depth == 0 && "$-@[".indexOf(c) < 0) mask(index, wordEnd);
                index = wordEnd;
                // Un accent grave final ferme la citation de la commande, ou la prolonge sur la ligne suivante.
                if (text.charAt(index - 1) == '`') return index;
            }
            index = skipHorizontal(text, index);
        }
        return index;
    }

    /** Fin d'un mot nu : blanc, parenthèse, ou {@code :} qui sépare un paramètre de sa valeur ({@code -String:"…"}). */
    private int secureStringWordEnd(int start, int end) {
        boolean parameter = text.charAt(start) == '-';
        int index = start + 1;
        while (index < end && !SecretAssignmentScanner.blank(text.charAt(index)) && "()".indexOf(text.charAt(index)) < 0) {
            if (parameter && text.charAt(index) == ':') return index + 1;
            index++;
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
            while (plainTextOption < text.length() && !asciiEquals(text, plainTextOption, PLAIN_TEXT_OPTION)) plainTextOption++;
        }
        return plainTextOption < text.length() ? plainTextOption : Integer.MAX_VALUE;
    }

    /** Fin d'un littéral PowerShell : quote doublée et accent grave d'échappement en font partie ; fin de ligne sinon. */
    private int powerShellLiteralClose(int open, int end) {
        char escape = text.charAt(open) == '"' ? '`' : 0;
        int close = ConfigurationLexer.closingQuote(text, open, end, escape, true);
        return close < 0 ? end : close;
    }

    private void maskLiteral(int open, int close) {
        boolean variable = text.charAt(open) == '"' && isVariable(open + 1, close);
        if (close > open + 1 && !variable) mask(open + 1, close);
    }

    private boolean isVariable(int from, int to) {
        return VARIABLE.matcher(text).region(from, to).matches();
    }

    /** Masque {@code [from, to)} ; retourne faux quand cette partie l'est déjà. */
    private boolean mask(int from, int to) {
        SecretAssignmentScanner.requireWithinLimit(to - from);
        // La reprise après un littéral multiligne peut relire un argument déjà masqué.
        if (from < copied) return false;
        output.append(text, copied, from).append(REDACTED);
        MultilineSecretValue.appendNewlines(text, from, to, output);
        copied = to;
        return true;
    }
}
