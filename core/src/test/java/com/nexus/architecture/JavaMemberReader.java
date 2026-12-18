package com.nexus.architecture;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lecteur des méthodes et constructeurs d'un fichier source Java, calculé depuis le texte.
 *
 * <p>Le source est d'abord réduit à son code par {@link JavaSourceGraph#stripCommentsAndLiterals}
 * (commentaires, chaînes, blocs de texte et littéraux caractère remplacés par des espaces), les
 * arguments d'annotation sont neutralisés de la même façon, puis le texte est parcouru accolade par
 * accolade. Un membre est une méthode ou un constructeur (compact compris) déclaré directement
 * dans le corps d'un type nommé. Le corps d'un type n'est pas un membre ; lambdas, classes
 * anonymes et blocs imbriqués comptent dans le membre qui les contient, les blocs
 * d'initialisation et les corps de constantes d'énumération sont ignorés.</p>
 *
 * <p>La longueur d'un membre va de la ligne de son nom suivi de {@code (} à la ligne de son
 * accolade fermante, bornes incluses ; annotations et Javadoc au-dessus ne comptent pas.</p>
 */
final class JavaMemberReader {

    private static final Pattern PACKAGE = Pattern.compile("\\bpackage\\s+([\\w.]+)\\s*;");
    private static final Pattern TYPE_KEYWORD =
            Pattern.compile("(?<![\\w@])(class|interface|enum|record)\\s+([A-Za-z_]\\w*)");
    private static final Pattern ANNOTATION = Pattern.compile("@[A-Za-z_][\\w.]*\\s*\\(");
    private static final Pattern IDENTIFIER_BEFORE_PAREN = Pattern.compile("([A-Za-z_]\\w*)\\s*\\(");
    private static final Pattern MODIFIERS_THEN_NAME =
            Pattern.compile("^(?:(?:public|protected|private)\\s+)?([A-Za-z_]\\w*)$");
    private static final List<String> NON_MEMBER_KEYWORDS = List.of(
            "if", "for", "while", "switch", "catch", "synchronized", "try", "do", "else", "new", "return");

    private JavaMemberReader() {
    }

    /** Membre lu : clé stable, lignes de déclaration et de fermeture (1-based, incluses). */
    record Member(String key, int startLine, int endLine) {

        int length() {
            return endLine - startLine + 1;
        }
    }

    /** Lit les méthodes et constructeurs de {@code source}, dans l'ordre de leur fermeture. */
    static List<Member> read(String source) {
        String code = blankAnnotationArguments(JavaSourceGraph.stripCommentsAndLiterals(source));
        Matcher packageMatcher = PACKAGE.matcher(code);
        String packageName = packageMatcher.find() ? packageMatcher.group(1) : "";
        int[] lineStarts = lineStarts(code);
        List<Member> members = new ArrayList<>();
        Deque<Frame> stack = new ArrayDeque<>();
        int headerStart = 0;
        for (int position = 0; position < code.length(); position++) {
            char current = code.charAt(position);
            if (current == ';') {
                if (!stack.isEmpty()) {
                    stack.peek().inEnumConstants = false;
                }
                headerStart = position + 1;
            } else if (current == '{') {
                stack.push(open(code, headerStart, position, stack.peek(), packageName, lineStarts));
                headerStart = position + 1;
            } else if (current == '}') {
                if (!stack.isEmpty()) {
                    Frame closed = stack.pop();
                    if (closed.memberKey != null) {
                        members.add(new Member(closed.memberKey, closed.declarationLine,
                                lineAt(lineStarts, position)));
                    }
                }
                headerStart = position + 1;
            }
        }
        return List.copyOf(members);
    }

    private static Frame open(String code, int headerStart, int bracePosition, Frame parent, String packageName,
                              int[] lineStarts) {
        if (parent != null && (parent.typeName == null || parent.inEnumConstants)) {
            return Frame.other();
        }
        String header = code.substring(headerStart, bracePosition);
        Matcher type = TYPE_KEYWORD.matcher(header);
        if (type.find() && !header.contains("=") && !header.contains("new ")) {
            String simple = type.group(2);
            String qualified = parent == null
                    ? (packageName.isEmpty() ? simple : packageName + "." + simple)
                    : parent.typeName + "." + simple;
            return Frame.type(qualified, simple, "enum".equals(type.group(1)));
        }
        if (parent == null || header.contains("=") || header.isBlank()) {
            return Frame.other();
        }
        String head = withoutThrowsClause(header.stripTrailing());
        head = head.stripTrailing();
        if (head.endsWith(")")) {
            Matcher name = IDENTIFIER_BEFORE_PAREN.matcher(head);
            if (name.find() && !NON_MEMBER_KEYWORDS.contains(name.group(1))) {
                String parameters = head.substring(name.end(), head.length() - 1);
                String key = parent.typeName + "#" + name.group(1) + "(" + simpleParameterTypes(parameters) + ")";
                return Frame.member(key, lineAt(lineStarts, headerStart + name.start(1)));
            }
            return Frame.other();
        }
        Matcher compact = MODIFIERS_THEN_NAME.matcher(head.strip());
        if (compact.matches() && compact.group(1).equals(parent.simpleName)) {
            int nameOffset = headerStart + head.lastIndexOf(parent.simpleName);
            return Frame.member(parent.typeName + "#" + parent.simpleName + "()", lineAt(lineStarts, nameOffset));
        }
        return Frame.other();
    }

    /** Remplace par des espaces les arguments des annotations, retours à la ligne conservés. */
    private static String blankAnnotationArguments(String code) {
        StringBuilder out = new StringBuilder(code);
        Matcher matcher = ANNOTATION.matcher(code);
        int cursor = 0;
        while (matcher.find(cursor)) {
            int depth = 1;
            int index = matcher.end() - 1;
            out.setCharAt(index, ' ');
            index++;
            while (index < code.length() && depth > 0) {
                char c = code.charAt(index);
                depth += c == '(' ? 1 : c == ')' ? -1 : 0;
                if (c != '\n') {
                    out.setCharAt(index, ' ');
                }
                index++;
            }
            cursor = index;
        }
        return out.toString();
    }

    private static int[] lineStarts(String code) {
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int index = 0; index < code.length(); index++) {
            if (code.charAt(index) == '\n') {
                starts.add(index + 1);
            }
        }
        return starts.stream().mapToInt(Integer::intValue).toArray();
    }

    /** Numéro de ligne (1-based) de la position {@code offset}. */
    private static int lineAt(int[] lineStarts, int offset) {
        int low = 0;
        int high = lineStarts.length - 1;
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (lineStarts[middle] <= offset) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        return low + 1;
    }

    /** Types simples des paramètres, séparés par des virgules ({@code Map<K,V>} devient {@code Map}). */
    private static String simpleParameterTypes(String parameters) {
        String trimmed = parameters.strip();
        if (trimmed.isEmpty()) {
            return "";
        }
        List<String> types = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int index = 0; index <= trimmed.length(); index++) {
            char c = index < trimmed.length() ? trimmed.charAt(index) : ',';
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
            } else if (c == ',' && depth == 0) {
                types.add(simpleType(trimmed.substring(start, index)));
                start = index + 1;
            }
        }
        return String.join(",", types);
    }

    private static String simpleType(String parameter) {
        StringBuilder flat = new StringBuilder();
        int depth = 0;
        for (char c : parameter.replaceAll("@[\\w.]+", " ").replaceAll("\\bfinal\\b", " ").toCharArray()) {
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
            } else if (depth == 0) {
                flat.append(c);
            }
        }
        String text = flat.toString().strip();
        int lastSpace = text.lastIndexOf(' ');
        String type = (lastSpace < 0 ? text : text.substring(0, lastSpace)).replace(" ", "");
        String suffix = type.endsWith("...") ? "..." : "";
        String base = suffix.isEmpty() ? type : type.substring(0, type.length() - suffix.length());
        return base.substring(base.lastIndexOf('.') + 1) + suffix;
    }

    /** Niveau d'accolade ouvert : type nommé, membre ou autre bloc. */
    private static final class Frame {

        final String typeName;
        final String simpleName;
        final String memberKey;
        final int declarationLine;
        boolean inEnumConstants;

        private Frame(String typeName, String simpleName, String memberKey, int declarationLine,
                      boolean inEnumConstants) {
            this.typeName = typeName;
            this.simpleName = simpleName;
            this.memberKey = memberKey;
            this.declarationLine = declarationLine;
            this.inEnumConstants = inEnumConstants;
        }

        static Frame type(String qualified, String simple, boolean isEnum) {
            return new Frame(qualified, simple, null, 0, isEnum);
        }

        static Frame member(String key, int declarationLine) {
            return new Frame(null, null, key, declarationLine, false);
        }

        static Frame other() {
            return new Frame(null, null, null, 0, false);
        }
    }

    /**
     * Retire la clause {@code throws} finale : de la première {@code )} suivie de {@code throws} et d'une liste de
     * types, jusqu'à la fin de l'en-tête. Parcours linéaire, sans expression régulière à retour arrière.
     */
    private static String withoutThrowsClause(String header) {
        int close = header.indexOf(')');
        while (close >= 0) {
            int cursor = close + 1;
            while (cursor < header.length() && isRegexWhitespace(header.charAt(cursor))) {
                cursor++;
            }
            int afterKeyword = cursor + "throws".length();
            if (header.startsWith("throws", cursor) && afterKeyword < header.length()
                    && isRegexWhitespace(header.charAt(afterKeyword)) && isThrowsList(header, afterKeyword)) {
                return header.substring(0, close) + ")";
            }
            close = header.indexOf(')', close + 1);
        }
        return header;
    }

    private static boolean isThrowsList(String header, int from) {
        for (int index = from; index < header.length(); index++) {
            char current = header.charAt(index);
            boolean allowed = isAsciiWordCharacter(current) || isRegexWhitespace(current)
                    || isThrowsListPunctuation(current);
            if (!allowed) {
                return false;
            }
        }
        return true;
    }

    /** Ponctuation d'une liste de types levés : qualification, séparateur, génériques, jokers et annotations. */
    private static boolean isThrowsListPunctuation(char value) {
        return value == '.' || value == ',' || value == '<' || value == '>' || value == '?' || value == '@';
    }

    private static boolean isAsciiWordCharacter(char value) {
        return (value >= 'a' && value <= 'z') || (value >= 'A' && value <= 'Z')
                || (value >= '0' && value <= '9') || value == '_';
    }

    private static boolean isRegexWhitespace(char value) {
        return " \t\n\u000B\f\r".indexOf(value) >= 0;
    }

}
