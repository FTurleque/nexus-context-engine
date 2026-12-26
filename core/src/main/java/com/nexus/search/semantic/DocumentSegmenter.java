package com.nexus.search.semantic;

import com.nexus.index.CodeSymbol;
import com.nexus.index.SearchDocument;
import com.nexus.index.SourceLanguage;
import com.nexus.search.candidate.LineRange;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;

/**
 * Découpe un document redigé en segments contigus dont le texte (en-tête compris) tient dans la fenêtre.
 *
 * <p>Un segment s'arrête au dernier début de symbole, ou de titre Markdown sans symbole, qui tient dans la
 * fenêtre ; à défaut au dernier début de ligne ; à défaut à la fenêtre. Seul le texte que la borne de segments
 * peut couvrir est analysé, une fois.</p>
 */
final class DocumentSegmenter {

    private static final String SYMBOLS_PREFIX = "symbols:";

    private final int window;
    private final int maxSegments;

    DocumentSegmenter(int window, int maxSegments) {
        this.window = window;
        this.maxSegments = maxSegments;
    }

    /** Segment : plage de lignes, en-tête d'embedding et contenu. */
    record DocumentSegment(LineRange lines, String header, String content) {

        String text() {
            return header + content;
        }

        int length() {
            return header.length() + content.length();
        }
    }

    /** Segments par ligne de début, et nombre de lignes que la borne de segments laisse non ou mal couvertes. */
    record Segmentation(List<DocumentSegment> segments, long uncoveredLines) {
    }

    Segmentation segment(SearchDocument document, String content) {
        String base = "path: " + document.relativePath() + "\nlanguage: " + document.language() + "\n";
        if (fitsWhole(base, document.symbols(), content)) {
            Header header = new Header(base, window);
            document.symbols().forEach(symbol -> header.add(symbol.name()));
            int lines = Math.max(1, (int) content.lines().count());
            return new Segmentation(
                    List.of(new DocumentSegment(new LineRange(1, lines), header.text(), content)), 0L);
        }

        Boundaries boundaries = new Boundaries(document, content,
                (int) Math.min(content.length(), (long) window * maxSegments + 1L));
        List<DocumentSegment> segments = new ArrayList<>();
        int start = 0;
        int line = 1;
        int symbol = 0;
        do {
            int headerLimit = Math.max(window / 2, window - (content.length() - start));
            int end = boundaries.cut(start, limit(base, headerLimit, start, symbol, boundaries));
            Header header = new Header(base, headerLimit);
            boolean open = true;
            for (; boundaries.symbolStartsBefore(symbol, end); symbol++) {
                open = open && header.add(boundaries.symbols.get(symbol).name());
            }
            int lastLine = line + boundaries.lineStartsBetween(start, end);
            segments.add(new DocumentSegment(
                    new LineRange(line, lastLine), header.text(), content.substring(start, end)));
            line = boundaries.lineStarts.get(end) ? lastLine + 1 : lastLine;
            start = end;
        } while (start < content.length() && segments.size() < maxSegments);
        long uncovered = start < content.length() ? content.lines().count() - line + 1L : 0L;
        return new Segmentation(List.copyOf(segments), uncovered);
    }

    private boolean fitsWhole(String base, List<CodeSymbol> symbols, String content) {
        long length = (long) base.length() + content.length();
        if (!symbols.isEmpty()) {
            length += SYMBOLS_PREFIX.length() + 1L;
        }
        for (CodeSymbol symbol : symbols) {
            length += symbol.name().length() + 1L;
        }
        return length <= window;
    }

    /** Dernière position que le segment peut atteindre avec les noms des symboles qu'il contiendrait. */
    private int limit(String base, int headerLimit, int start, int firstSymbol, Boundaries boundaries) {
        Header header = new Header(base, headerLimit);
        int limit = end(start, header, boundaries);
        for (int symbol = firstSymbol; boundaries.symbolStartsBefore(symbol, limit)
                && header.add(boundaries.symbols.get(symbol).name()); symbol++) {
            int offset = boundaries.symbolOffsets[symbol];
            limit = end(start, header, boundaries);
            if (limit <= offset) {
                return offset;
            }
        }
        return limit;
    }

    private int end(int start, Header header, Boundaries boundaries) {
        return (int) Math.min(boundaries.content.length(), (long) start + window - header.length());
    }

    /**
     * En-tête d'embedding borné : le chemin et le langage sont tronqués à la borne, et les noms de symboles
     * s'arrêtent au premier qui n'y tient pas. Le contenu garde ainsi au moins la moitié de la fenêtre.
     */
    private static final class Header {
        private final int limit;
        private final StringBuilder text;
        private boolean symbols;

        private Header(String base, int limit) {
            this.limit = limit;
            this.text = new StringBuilder(base.substring(0, SemanticIndexingService.safePrefixEnd(base, limit)));
        }

        private boolean add(String name) {
            if (length() + (symbols ? 0 : SYMBOLS_PREFIX.length() + 1L) + name.length() + 1L > limit) {
                return false;
            }
            if (!symbols) {
                text.append(SYMBOLS_PREFIX);
                symbols = true;
            }
            text.append(' ').append(name);
            return true;
        }

        private int length() {
            return text.length() + (symbols ? 1 : 0);
        }

        private String text() {
            return symbols ? text + "\n" : text.toString();
        }
    }

    /** Débuts de ligne et d'unité (symbole ou titre) du texte que les segments peuvent couvrir. */
    private static final class Boundaries {
        private final String content;
        private final BitSet lineStarts;
        private final BitSet unitStarts;
        private final List<CodeSymbol> symbols;
        private final int[] symbolOffsets;
        private int locatedSymbols;

        private Boundaries(SearchDocument document, String content, int scanEnd) {
            this.content = content;
            this.lineStarts = new BitSet(scanEnd);
            this.unitStarts = new BitSet(scanEnd);
            this.symbols = document.symbols().stream()
                    .sorted(Comparator.comparingInt(CodeSymbol::startLine))
                    .toList();
            this.symbolOffsets = new int[symbols.size()];
            boolean markdown = symbols.isEmpty() && SourceLanguage.MARKDOWN.id().equals(document.language());
            MarkdownHeadings headings = new MarkdownHeadings(content, scanEnd);
            int line = 1;
            int offset = 0;
            while (offset < scanEnd) {
                lineStarts.set(offset);
                if (locateSymbols(line, offset) || (markdown && headings.startsAt(offset))) {
                    unitStarts.set(offset);
                }
                offset = nextLine(offset, scanEnd);
                line++;
            }
        }

        private boolean locateSymbols(int line, int offset) {
            int first = locatedSymbols;
            while (locatedSymbols < symbols.size() && symbols.get(locatedSymbols).startLine() == line) {
                symbolOffsets[locatedSymbols++] = offset;
            }
            return locatedSymbols > first;
        }

        /** Début de la ligne suivante, avec les fins de ligne de {@link String#lines()}. */
        private int nextLine(int offset, int scanEnd) {
            int position = offset;
            while (position < scanEnd && !isLineEnd(content.charAt(position))) {
                position++;
            }
            boolean pair = position + 1 < content.length()
                    && content.charAt(position) == '\r' && content.charAt(position + 1) == '\n';
            return position + (pair ? 2 : 1);
        }

        private boolean symbolStartsBefore(int symbol, int position) {
            return symbol < locatedSymbols && symbolOffsets[symbol] < position;
        }

        private int lineStartsBetween(int start, int end) {
            int count = 0;
            for (int next = lineStarts.nextSetBit(start + 1); next >= 0 && next < end;
                    next = lineStarts.nextSetBit(next + 1)) {
                count++;
            }
            return count;
        }

        /** Fin du segment ouvert en {@code start}, au plus {@code limit}. */
        private int cut(int start, int limit) {
            if (limit == content.length()) {
                return limit;
            }
            int unit = unitStarts.previousSetBit(limit);
            if (unit > start) {
                return unit;
            }
            int line = lineStarts.previousSetBit(limit);
            if (line > start) {
                return line;
            }
            int end = SemanticIndexingService.safePrefixEnd(content, limit);
            // Une fenêtre d'un seul caractère ne peut pas contenir une paire de substitution : elle est gardée entière.
            return end > start ? end : end + 2;
        }
    }

    /** Titres Markdown {@code #} à {@code ######} hors bloc de code clôturé ; les lignes se lisent dans l'ordre. */
    private static final class MarkdownHeadings {
        private static final int MAX_INDENT = 3;
        private static final int MAX_LEVEL = 6;
        private static final int MIN_FENCE = 3;

        private final String content;
        private final int scanEnd;
        private char fence;
        private int fenceLength;

        private MarkdownHeadings(String content, int scanEnd) {
            this.content = content;
            this.scanEnd = scanEnd;
        }

        private boolean startsAt(int lineStart) {
            int position = lineStart;
            while (position < scanEnd && position - lineStart < MAX_INDENT && content.charAt(position) == ' ') {
                position++;
            }
            if (position == scanEnd) {
                return false;
            }
            char marker = content.charAt(position);
            if (marker != '#' && marker != '`' && marker != '~') {
                return false;
            }
            int end = position;
            while (end < scanEnd && content.charAt(end) == marker) {
                end++;
            }
            int length = end - position;
            if (marker != '#' && length >= MIN_FENCE) {
                readFence(marker, length, end);
                return false;
            }
            return fenceLength == 0 && marker == '#' && length <= MAX_LEVEL
                    && (end == scanEnd || Character.isWhitespace(content.charAt(end)));
        }

        /** Une clôture ferme par le même marqueur, au moins aussi long et seul sur sa ligne. */
        private void readFence(char marker, int length, int infoStart) {
            boolean blank = true;
            boolean backtick = false;
            for (int position = infoStart; position < scanEnd && !isLineEnd(content.charAt(position)); position++) {
                blank &= Character.isWhitespace(content.charAt(position));
                backtick |= content.charAt(position) == '`';
            }
            if (fenceLength > 0) {
                if (marker == fence && length >= fenceLength && blank) {
                    fenceLength = 0;
                }
            } else if (marker == '~' || !backtick) {
                fence = marker;
                fenceLength = length;
            }
        }
    }

    private static boolean isLineEnd(char value) {
        return value == '\n' || value == '\r';
    }
}
