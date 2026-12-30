package com.nexus.security.redaction;

import static com.nexus.security.redaction.MultilineSecretValue.lineEnd;
import static com.nexus.security.redaction.SecretAssignmentScanner.isQuote;
import static com.nexus.security.redaction.SecretAssignmentScanner.newline;

/**
 * Lecture lexicale commune aux fichiers de configuration : commentaires, littéraux cités, heredocs et
 * groupes entre crochets. Le type du fichier n'est pas connu : une forme douteuse, comme un {@code /*}
 * sans fermeture, est lue comme du texte ordinaire. Une recherche sans résultat est retenue et n'est pas
 * refaite plus loin : une lecture vers l'avant coûte un travail linéaire. Un lecteur ne revient pas en
 * arrière ; une seconde lecture prend un nouvel objet.
 */
final class ConfigurationLexer {
    /** Imbrication admise de {@code ${…}} dans un littéral ; au-delà, le littéral finit à sa première quote. */
    private static final int MAX_TEMPLATE_DEPTH = 8;
    /** Caractères qui peuvent précéder un commentaire {@code //} ou {@code /*}, avec un blanc. */
    private static final String BEFORE_COMMENT = ",;{}[]()";

    private final String text;
    private final MultilineSecretValue values;
    /** Fin de la zone où une apostrophe, puis un guillemet, n'a pas de fermeture. */
    private int unclosedApostrophe;
    private int unclosedQuote;
    /** Fin de la zone où un {@code ${} est lu comme du texte, faute de fermeture. */
    private int unclosedTemplate;
    /**
     * À partir de la dernière position demandée : prochain {@code *}{@code /}, prochain qui n'est pas collé à
     * un nom de fichier, et fin de ligne.
     */
    private int commentClose = -1;
    private int plainCommentClose = -1;
    private int currentLineEnd = -1;

    ConfigurationLexer(String text, MultilineSecretValue values) {
        this.text = text;
        this.values = values;
    }

    /** Fin du commentaire placé en {@code index}, au plus {@code limit}, ou {@code -1}. */
    int commentEnd(int index, int limit) {
        char c = text.charAt(index);
        if (c != '#' && c != '/') return -1;
        char before = index == 0 ? '\n' : text.charAt(index - 1);
        boolean blank = SecretAssignmentScanner.blank(before) || isDiffSign(index - 1);
        if (c == '#') return blank ? lineEnd(text, index, limit) : -1;
        if (!blank && BEFORE_COMMENT.indexOf(before) < 0) return -1;
        if (text.startsWith("//", index)) return lineEnd(text, index, limit);
        if (!text.startsWith("/*", index)) return -1;
        int close = blockCommentClose(index + 2);
        return close == Integer.MAX_VALUE ? -1 : Math.min(limit, close + 2);
    }

    /**
     * Position du {@code *}{@code /} qui ferme un commentaire dont le texte commence en {@code from}. Sur une
     * autre ligne, un {@code *}{@code /} collé à un mot appartient à un motif de fichiers
     * ({@code **}{@code /*.java}) : le {@code /*} qui le précède est alors un argument, pas un commentaire.
     */
    private int blockCommentClose(int from) {
        if (commentClose < from) commentClose = nextCommentClose(from);
        if (currentLineEnd < from) currentLineEnd = lineEnd(text, from);
        if (commentClose < currentLineEnd) return commentClose;
        if (plainCommentClose < from) {
            plainCommentClose = nextCommentClose(from);
            while (plainCommentClose != Integer.MAX_VALUE && !endsWord(plainCommentClose + 2)) {
                plainCommentClose = nextCommentClose(plainCommentClose + 2);
            }
        }
        return plainCommentClose;
    }

    private int nextCommentClose(int from) {
        int close = text.indexOf("*/", from);
        return close < 0 ? Integer.MAX_VALUE : close;
    }

    private boolean endsWord(int index) {
        return index >= text.length() || SecretAssignmentScanner.blank(text.charAt(index)) || BEFORE_COMMENT.indexOf(text.charAt(index)) >= 0;
    }

    private boolean isDiffSign(int index) {
        boolean opensLine = index == 0 || index > 0 && newline(text.charAt(index - 1));
        return opensLine && MultilineSecretValue.afterDiffSign(text, index) > index;
    }

    /**
     * Position après le littéral cité ouvert en {@code open}, ou {@code -1} quand rien ne le referme sur
     * sa ligne avant {@code limit}. Une apostrophe collée à un mot ({@code l'accès}) n'ouvre rien. Les
     * quotes d'une expression {@code ${…}} n'en ferment pas la chaîne.
     */
    int literalEnd(int open, int limit) {
        char quote = text.charAt(open);
        boolean elision = quote == '\'' && open > 0 && Character.isLetterOrDigit(text.charAt(open - 1));
        if (elision || open < (quote == '"' ? unclosedQuote : unclosedApostrophe)) return -1;
        int close = closingQuote(text, open, limit, '\\', false);
        if (close < 0) {
            int searched = lineEnd(text, open, limit);
            if (quote == '"') unclosedQuote = searched;
            else unclosedApostrophe = searched;
            return -1;
        }
        int template = quote == '"' && open >= unclosedTemplate ? text.indexOf("${", open, close) : -1;
        int templateEnd = template < 0 ? -1 : templateEnd(open, limit);
        return Math.max(close + 1, templateEnd);
    }

    /**
     * Fin d'une chaîne dont les expressions {@code ${…}} contiennent des quotes, ou {@code -1}. Dans une
     * expression, une quote collée à un mot ({@code "${a"}) n'ouvre pas une chaîne : le {@code ${} est du texte.
     */
    private int templateEnd(int open, int limit) {
        int[] braces = new int[MAX_TEMPLATE_DEPTH];
        int depth = 0;
        boolean string = true;
        int index = open + 1;
        while (index < limit && !newline(text.charAt(index))) {
            char c = text.charAt(index);
            boolean opensExpression = string && c == '$' && text.startsWith("{", index + 1);
            boolean textual = opensExpression ? depth == MAX_TEMPLATE_DEPTH
                    : !string && c == '"' && Character.isLetterOrDigit(text.charAt(index - 1));
            if (textual) break;
            if (opensExpression) {
                braces[depth++] = 1;
                string = false;
            } else if (c == '"') {
                if (string && depth == 0) return index + 1;
                string = !string;
            } else if (!string && c == '{') {
                braces[depth - 1]++;
            } else if (!string && c == '}' && --braces[depth - 1] == 0) {
                depth--;
                string = true;
            }
            boolean escape = string && c == '\\' && index + 1 < limit && !newline(text.charAt(index + 1));
            index += opensExpression || escape ? 2 : 1;
        }
        unclosedTemplate = index;
        return -1;
    }

    /** Position après le commentaire, le littéral ou le heredoc placé en {@code index}, ou {@code index}. */
    int opaqueEnd(int index) {
        char c = text.charAt(index);
        int end = -1;
        if (isQuote(c)) end = literalEnd(index, text.length());
        else if (c == '<') end = heredocEnd(index);
        else if (c == '#' || c == '/') end = commentEnd(index, text.length());
        return Math.max(index, end);
    }

    private int heredocEnd(int index) {
        String terminator = values.heredocTerminator(index);
        if (terminator == null) return -1;
        int line = MultilineSecretValue.nextLine(text, lineEnd(text, index));
        while (!values.terminates(line, terminator)) line = MultilineSecretValue.nextLine(text, lineEnd(text, line));
        return lineEnd(text, line);
    }

    /**
     * Position après le fermant du groupe ouvert en {@code start} par {@code {}, {@code [} ou {@code (},
     * ou fin du texte. Un groupe trop long, fermant exclu, fait refuser le contenu.
     */
    int groupEnd(int start) {
        int depth = 0;
        int index = start;
        while (index < text.length()) {
            int opaque = opaqueEnd(index);
            char c = text.charAt(index);
            if (opaque == index) {
                if ("{[(".indexOf(c) >= 0) depth++;
                if ("}])".indexOf(c) >= 0) depth--;
                opaque++;
            }
            index = opaque;
            SecretAssignmentScanner.requireWithinLimit(index - 1 - start);
            if (depth == 0) return index;
        }
        return index;
    }

    /** Vrai quand {@code [from, to)}, suite d'un littéral ouvert plus haut, contient sa quote fermante. */
    static boolean closesLiteral(String text, int from, int to, char quote) {
        int index = from;
        while (index < to && text.charAt(index) != quote) index += text.charAt(index) == '\\' ? 2 : 1;
        return index < to;
    }

    /**
     * Position de la quote qui ferme sur sa ligne le littéral ouvert en {@code open}, avant {@code limit},
     * ou {@code -1}. {@code escape} neutralise le caractère suivant ({@code 0} : aucun échappement) ; avec
     * {@code doubled}, deux quotes de suite font partie du littéral.
     */
    static int closingQuote(String text, int open, int limit, char escape, boolean doubled) {
        char quote = text.charAt(open);
        int index = open + 1;
        while (index < limit && !newline(text.charAt(index))) {
            char c = text.charAt(index);
            boolean followed = index + 1 < limit && !newline(text.charAt(index + 1));
            if (c == quote && !(doubled && followed && text.charAt(index + 1) == quote)) return index;
            index += c == quote || escape != 0 && c == escape && followed ? 2 : 1;
        }
        return -1;
    }
}
