package com.nexus.search.semantic;

import com.nexus.index.CodeSymbol;
import com.nexus.index.FileCategory;
import com.nexus.index.SearchDocument;
import com.nexus.index.SymbolKind;
import com.nexus.search.candidate.LineRange;
import com.nexus.search.semantic.DocumentSegmenter.DocumentSegment;
import com.nexus.search.semantic.DocumentSegmenter.Segmentation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Découpage d'un document en segments (capacité OpenSpec {@code semantic-embedding-indexing}). */
class DocumentSegmenterTest {

    private static final int WINDOW = 400;
    private static final int UNBOUNDED = 256;
    private static final String HEADER = "path: doc.txt\nlanguage: text\n";
    /** Large : la borne vérifie l'absence de coût quadratique, pas une durée. */
    private static final Duration HOSTILE_LIMIT = Duration.ofSeconds(20);
    private static final int HOSTILE_SIZE = 8 * 1024 * 1024;

    @Test
    void aDocumentThatFillsTheWindowExactlyIsOneSegment() {
        String content = "a".repeat(WINDOW - HEADER.length() - 2) + "\nb";

        List<DocumentSegment> segments = segments(text(content), WINDOW);

        assertEquals(1, segments.size());
        assertEquals(new LineRange(1, 2), segments.getFirst().lines());
        assertEquals(HEADER + content, segments.getFirst().text());
        assertEquals(WINDOW, segments.getFirst().text().length());
    }

    @Test
    void oneMoreCharacterThanTheWindowOpensASecondSegment() {
        String content = "a".repeat(WINDOW - HEADER.length() - 1) + "\nb";

        List<DocumentSegment> segments = segments(text(content), WINDOW);

        assertEquals(List.of(new LineRange(1, 1), new LineRange(2, 2)), ranges(segments));
        assertCovers(content, segments);
    }

    @Test
    void anEmptyDocumentIsOneSegmentOfOneLine() {
        assertEquals(List.of(new LineRange(1, 1)), ranges(segments(text(""), WINDOW)));
        assertEquals(List.of(new LineRange(1, 1)), ranges(segments(text(""), 10)));
    }

    @Test
    void aLongDocumentIsCoveredByContiguousRangesWithinTheWindow() {
        String content = lines(3_000, "remplissage de ligne ordinaire");

        List<DocumentSegment> segments = segments(text(content), content.length() / 3);

        assertTrue(segments.size() >= 3, "segments : " + segments.size());
        assertCovers(content, segments);
        assertEquals(1, segments.getFirst().lines().startLine());
        assertEquals(3_000, segments.getLast().lines().endLine());
        for (int index = 1; index < segments.size(); index++) {
            assertEquals(segments.get(index - 1).lines().endLine() + 1, segments.get(index).lines().startLine());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r\n", "\r"})
    void linesAreCountedLikeStringLines(String separator) {
        String content = IntStream.rangeClosed(1, 200).mapToObj(line -> "ligne " + line)
                .collect(Collectors.joining(separator)) + separator;

        List<DocumentSegment> segments = segments(text(content), WINDOW);

        assertCovers(content, segments);
        assertEquals(200, segments.getLast().lines().endLine());
        for (DocumentSegment segment : segments) {
            assertTrue(segment.content().startsWith("ligne " + segment.lines().startLine() + separator));
        }
    }

    @Test
    void everySegmentAfterTheFirstStartsOnAFunction() {
        String content = lines(5, "import") + lines(100, "corps de fonction");
        List<CodeSymbol> functions = IntStream.range(0, 10)
                .mapToObj(index -> symbol("function" + index, 6 + index * 10, 15 + index * 10)).toList();

        List<DocumentSegment> segments = segments(document("doc.py", "python", content, functions), WINDOW);

        assertTrue(segments.size() > 2);
        assertCovers(content, segments);
        for (DocumentSegment segment : segments.subList(1, segments.size())) {
            assertEquals(6, segment.lines().startLine() % 10, "début : " + segment.lines());
        }
    }

    @Test
    void theHeaderNamesOnlyTheSymbolsThatStartInTheSegment() {
        String content = lines(40, "corps de fonction");
        List<CodeSymbol> functions = List.of(symbol("last", 21, 40), symbol("first", 1, 20));

        List<DocumentSegment> segments = segments(document("doc.py", "python", content, functions), 460);

        assertEquals(List.of(new LineRange(1, 20), new LineRange(21, 40)), ranges(segments));
        assertEquals("path: doc.py\nlanguage: python\nsymbols: first\n", segments.get(0).header());
        assertEquals("path: doc.py\nlanguage: python\nsymbols: last\n", segments.get(1).header());
    }

    @Test
    void aShortDocumentKeepsItsSymbolsInTheirOrder() {
        List<CodeSymbol> symbols = List.of(symbol("second", 2, 2), symbol("first", 1, 1), symbol("beyond", 90, 91));

        List<DocumentSegment> segments = segments(document("doc.py", "python", "a\nb\n", symbols), WINDOW);

        assertEquals("path: doc.py\nlanguage: python\nsymbols: second first beyond\na\nb\n", segments.getFirst().text());
    }

    @Test
    void symbolNamesNeverTakeMoreThanHalfOfTheWindow() {
        String content = lines(60, "corps");
        List<CodeSymbol> symbols = IntStream.rangeClosed(1, 500)
                .mapToObj(index -> symbol("symboleAuNomAssezLong" + index, 1 + index % 60, 60)).toList();

        List<DocumentSegment> segments = segments(document("doc.py", "python", content, symbols), WINDOW);

        assertCovers(content, segments);
        // Le dernier segment peut donner à l'en-tête la place que son contenu laisse libre.
        segments.subList(0, segments.size() - 1).forEach(
                segment -> assertTrue(segment.header().length() <= WINDOW / 2, segment.header()));
    }

    @Test
    void aFunctionLongerThanTheWindowIsCutAtLineStarts() {
        String content = lines(10, "avant") + lines(80, "corps de la grande fonction") + lines(10, "après");
        List<CodeSymbol> symbols = List.of(symbol("before", 1, 10), symbol("large", 11, 90), symbol("after", 91, 100));

        List<DocumentSegment> segments = segments(document("doc.py", "python", content, symbols), WINDOW);

        assertCovers(content, segments);
        assertTrue(segments.stream().anyMatch(segment -> segment.lines().startLine() == 11));
        assertTrue(segments.stream().filter(segment -> segment.lines().startLine() > 11
                && segment.lines().endLine() <= 90).count() > 1);
        segments.forEach(segment -> assertTrue(segment.content().endsWith("\n")));
    }

    @Test
    void symbolsWithIncoherentLinesDoNotLoseContent() {
        String content = lines(60, "corps de fonction");
        List<CodeSymbol> symbols = List.of(symbol("beyond", 5_000, 6_000), symbol("outer", 1, 9_999),
                symbol("inner", 3, 4), symbol("sameLine", 3, 50), symbol("overlap", 4, 3_000));

        assertCovers(content, segments(document("doc.py", "python", content, symbols), WINDOW));
    }

    @Test
    void everyMarkdownSegmentAfterTheFirstStartsOnAHeadingOutsideAFence() {
        StringBuilder content = new StringBuilder("introduction\n");
        for (int section = 0; section < 12; section++) {
            content.append("#".repeat(1 + section % 6)).append(" Titre\n\n~~~sh\n# commentaire\n```\n~~~~\n")
                    .append("```\n# autre commentaire\n```\n#sans espace\n####### sept\n").append(lines(3, "texte"));
        }

        List<DocumentSegment> segments = segments(document("doc.md", "markdown", content.toString(), List.of()), WINDOW);

        assertTrue(segments.size() > 3);
        assertCovers(content.toString(), segments);
        for (DocumentSegment segment : segments.subList(1, segments.size())) {
            assertTrue(segment.content().matches("(?s)#{1,6} Titre\n.*"), segment.content());
        }
    }

    @Test
    void anInlineCodeSpanIsNotAFenceAndAnIndentedHeadingCounts() {
        String section = "```code``` en ligne\n" + "x".repeat(200) + "\n";
        String content = section + "   # Titre\n" + section + "#\n" + section;

        List<DocumentSegment> segments = segments(document("doc.md", "markdown", content, List.of()), WINDOW);

        assertEquals(List.of(1, 3, 6), segments.stream().map(segment -> segment.lines().startLine()).toList());
    }

    @Test
    void headingsAreIgnoredOutsideMarkdown() {
        String content = "# commentaire\n" + lines(60, "commande");

        List<DocumentSegment> plain = segments(document("doc.sh", "shell", content, List.of()), WINDOW);

        assertCovers(content, plain);
        assertFalse(plain.get(1).content().startsWith("#"));
    }

    @Test
    void aLineLongerThanTheWindowIsCutWithoutSplittingASurrogatePair() {
        String content = "court\n" + "x" + "😀".repeat(1_000) + "\nfin";

        List<DocumentSegment> segments = segments(text(content), WINDOW);

        assertCovers(content, segments);
        List<DocumentSegment> longLine = segments.stream()
                .filter(segment -> segment.lines().equals(new LineRange(2, 2))).toList();
        assertTrue(longLine.size() > 2);
        for (DocumentSegment segment : segments) {
            assertFalse(Character.isLowSurrogate(segment.content().charAt(0)));
            assertFalse(Character.isHighSurrogate(segment.content().charAt(segment.content().length() - 1)));
        }
        assertEquals(3, segments.getLast().lines().endLine());
    }

    @Test
    void aOneCharacterWindowKeepsASurrogatePairWhole() {
        assertEquals(List.of("a", "😀", "b"),
                segments(text("a😀b"), 1).stream().map(DocumentSegment::content).toList());
    }

    @Test
    void twoCallsGiveTheSameSegments() {
        SearchDocument document = document("doc.md", "markdown", lines(400, "# titre"), List.of());

        assertEquals(segments(document, WINDOW), segments(document, WINDOW));
    }

    @Test
    void theSegmentLimitIsExactAndCountsTheLinesLeftOut() {
        String content = lines(300, "ligne de remplissage");
        SearchDocument document = text(content);
        List<DocumentSegment> all = segments(document, WINDOW);

        Segmentation atLimit = new DocumentSegmenter(WINDOW, all.size()).segment(document, content);
        Segmentation beyond = new DocumentSegmenter(WINDOW, all.size() - 1).segment(document, content);

        assertEquals(all, atLimit.segments());
        assertEquals(0L, atLimit.uncoveredLines());
        assertEquals(all.subList(0, all.size() - 1), beyond.segments());
        assertEquals(300L - beyond.segments().getLast().lines().endLine(), beyond.uncoveredLines());
    }

    @Test
    void aLineCutByTheLimitCountsAsUncovered() {
        String content = "x".repeat(10_000);

        Segmentation segmentation = new DocumentSegmenter(WINDOW, 2).segment(text(content), content);

        assertEquals(2, segmentation.segments().size());
        assertEquals(1L, segmentation.uncoveredLines());
    }

    /** Contenus de plusieurs Mio qui n'ont ni ligne utile ni structure exploitable. */
    @ParameterizedTest
    @ValueSource(strings = {"x", "\n", "#", "# \n", "#\n", "`", "```\n", "~~~\n#\n", "\r", " "})
    void hostileContentIsCutInLinearTimeWithinTheSegmentLimit(String pattern) {
        String content = pattern.repeat(HOSTILE_SIZE / pattern.length());
        SearchDocument document = document("doc.md", "markdown", content, List.of());

        Segmentation segmentation = assertTimeoutPreemptively(HOSTILE_LIMIT, () ->
                new DocumentSegmenter(SemanticIndexingService.DEFAULT_MAX_EMBEDDING_CHARS, UNBOUNDED)
                        .segment(document, content));

        assertTrue(segmentation.segments().size() <= UNBOUNDED);
        assertTrue(segmentation.uncoveredLines() > 0);
        assertTrue(content.startsWith(joined(segmentation.segments())));
        assertEquals(content.lines().count(), segmentation.uncoveredLines()
                + segmentation.segments().getLast().lines().endLine()
                - (content.lines().limit(2).count() == 1 ? 1 : 0));
    }

    @Test
    void manyNestedSymbolsOnTheSameLinesAreCutInLinearTime() {
        String content = lines(200_000, "corps");
        List<CodeSymbol> symbols = new ArrayList<>();
        for (int index = 0; index < 200_000; index++) {
            symbols.add(symbol("s" + index, 1 + index % 7, 200_000));
        }
        SearchDocument document = document("doc.py", "python", content, symbols);

        Segmentation segmentation = assertTimeoutPreemptively(HOSTILE_LIMIT, () ->
                new DocumentSegmenter(SemanticIndexingService.DEFAULT_MAX_EMBEDDING_CHARS, UNBOUNDED)
                        .segment(document, content));

        assertTrue(content.startsWith(joined(segmentation.segments())));
    }

    private static void assertCovers(String content, List<DocumentSegment> segments) {
        assertEquals(content, joined(segments));
    }

    private static String joined(List<DocumentSegment> segments) {
        return segments.stream().map(DocumentSegment::content).collect(Collectors.joining());
    }

    private static List<DocumentSegment> segments(SearchDocument document, int window) {
        Segmentation segmentation = new DocumentSegmenter(window, UNBOUNDED).segment(document, document.content());
        assertEquals(0L, segmentation.uncoveredLines());
        if (window > 1) {
            segmentation.segments().forEach(segment ->
                    assertTrue(segment.text().length() <= window, "taille : " + segment.text().length()));
        }
        return segmentation.segments();
    }

    private static List<LineRange> ranges(List<DocumentSegment> segments) {
        return segments.stream().map(DocumentSegment::lines).toList();
    }

    private static String lines(int count, String line) {
        return (line + "\n").repeat(count);
    }

    private static SearchDocument text(String content) {
        return document("doc.txt", "text", content, List.of());
    }

    private static SearchDocument document(String path, String language, String content, List<CodeSymbol> symbols) {
        return new SearchDocument(path, language, FileCategory.SOURCE, content, symbols);
    }

    private static CodeSymbol symbol(String name, int startLine, int endLine) {
        return new CodeSymbol(SymbolKind.METHOD, name, "demo." + name, name + "()", startLine, endLine);
    }
}
