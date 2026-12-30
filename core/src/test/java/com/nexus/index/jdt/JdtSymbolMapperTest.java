package com.nexus.index.jdt;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Lecture directe d'une réponse {@code textDocument/documentSymbol}. */
class JdtSymbolMapperTest {

    private static final String URI = "file:///p/A.java";

    @Test
    void flattensNestedSymbolsWithTheirOwnersAndKeepsTheServerOrder() throws Exception {
        assertEquals(List.of(
                "CLASS demo.A [A] 1-6 file:///p/A.java 0:6",
                "METHOD demo.A#run () : void [run () : void] 2-2 file:///p/A.java 1:0",
                "RECORD demo.A.B [B] 3-3 file:///p/A.java 2:0",
                "CONSTRUCTOR demo.A.B#B [B] 3-3 file:///p/A.java 2:0",
                "ENUM demo.E [E] 6-6 file:///p/Other.java 5:0"),
                parse("""
                        [{"name":"A","kind":5,"range":%s,"selectionRange":%s,"children":[
                           {"name":"run","detail":" () : void ","kind":6,"range":%s},
                           {"name":"B","kind":23,"range":%s,"children":[{"name":"B","kind":9,"range":%s}]}]},
                         {"name":"E","kind":10,"location":{"uri":"file:///p/Other.java","range":%s}}]
                        """.formatted(range(0, 0, 5), range(0, 6, 0), range(1, 0, 1), range(2, 0, 2),
                        range(2, 0, 2), range(5, 0, 5)), 5));
    }

    @Test
    void skipsUnsupportedOrInconsistentSymbolsButReadsTheirChildren() throws Exception {
        assertEquals(List.of(
                "METHOD demo.Late#run [run] 2-2 file:///p/A.java 1:0",
                "METHOD demo.<unknown>#free [free] 3-3 file:///p/A.java 2:0"),
                parse("""
                        [{"name":"field","kind":8,"range":%s},
                         {"name":" ","kind":5,"range":%s},
                         {"name":"Late","kind":5,"range":%s,"children":[{"name":"run","kind":6,"range":%s}]},
                         {"name":"namespace","kind":3,"range":%s,"children":[{"name":"free","kind":6,"range":%s}]}]
                        """.formatted(range(0, 0, 0), range(0, 0, 0), range(0, 0, 6), range(1, 0, 1),
                        range(0, 0, 0), range(2, 0, 2)), 5));
    }

    @Test
    void anEmptyAnswerHasNoSymbolAndTheLimitIsExact() throws Exception {
        assertEquals(List.of(), parse("null", 1));
        assertEquals(List.of(), parse("[]", 1));
        String two = "[{\"name\":\"A\",\"kind\":5,\"range\":" + range(0, 0, 0)
                + "},{\"name\":\"B\",\"kind\":11,\"range\":" + range(1, 0, 1) + "}]";

        assertEquals(2, parse(two, 2).size());
        assertEquals("JDT LS dépasse la limite de snapshot de 7 symboles",
                assertThrows(IOException.class, () -> parse(two, 1)).getMessage());
    }

    /** Fichier de six lignes du package {@code demo} ; le message d'excès cite la borne du snapshot, ici 7. */
    private static List<String> parse(String response, int maxSymbols) throws IOException {
        return new JdtSymbolMapper(new JdtSnapshotLimits(7, 1))
                .parseDocumentSymbols(new ObjectMapper().readTree(response), "A.java", URI, "demo", 6, maxSymbols)
                .stream()
                .map(found -> found.symbol().kind() + " " + found.symbol().qualifiedName()
                        + " [" + found.symbol().signature() + "] " + found.symbol().startLine() + "-"
                        + found.symbol().endLine() + " " + found.uri() + " " + found.selectionLineZeroBased() + ":"
                        + found.selectionCharacter())
                .toList();
    }

    private static String range(int startLine, int character, int endLine) {
        return "{\"start\":{\"line\":" + startLine + ",\"character\":" + character + "},\"end\":{\"line\":"
                + endLine + ",\"character\":1}}";
    }
}
