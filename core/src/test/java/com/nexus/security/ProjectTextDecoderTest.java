package com.nexus.security;

import com.nexus.security.ProjectTextDecoder.TextKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProjectTextDecoderTest {

    private static final byte[] UTF_8_MARK = bytes(0xEF, 0xBB, 0xBF);
    private static final byte[] UTF_16_LITTLE_ENDIAN_MARK = bytes(0xFF, 0xFE);
    private static final byte[] UTF_16_BIG_ENDIAN_MARK = bytes(0xFE, 0xFF);

    @TempDir
    Path temporaryDirectory;

    @Test
    void validUtf8IsDecodedAsUtf8() {
        assertText(TextKind.UTF_8, "déploiement € \uD83D\uDE00", utf8("déploiement € \uD83D\uDE00"));
    }

    @Test
    void emptyContentIsEmptyUtf8Text() {
        assertText(TextKind.UTF_8, "", new byte[0]);
    }

    @Test
    void utf8MarkIsRemovedFromTheText() {
        assertText(TextKind.UTF_8, "été", concat(UTF_8_MARK, utf8("été")));
        assertText(TextKind.UTF_8, "", UTF_8_MARK);
        assertText(TextKind.ISO_8859_1, "é", concat(UTF_8_MARK, bytes(0xE9)));
    }

    @Test
    void utf16MarkSelectsTheByteOrderAndIsRemoved() {
        assertText(TextKind.UTF_16_BOM, "facturé",
                concat(UTF_16_LITTLE_ENDIAN_MARK, "facturé".getBytes(StandardCharsets.UTF_16LE)));
        assertText(TextKind.UTF_16_BOM, "facturé",
                concat(UTF_16_BIG_ENDIAN_MARK, "facturé".getBytes(StandardCharsets.UTF_16BE)));
        assertText(TextKind.UTF_16_BOM, "", UTF_16_LITTLE_ENDIAN_MARK);
    }

    @Test
    void aNullByteAnywhereMakesTheContentBinary() {
        for (byte[] content : List.of(
                bytes(0), bytes(0, 'a', 'b'), bytes('a', 0, 'b'), bytes('a', 'b', 0),
                bytes(0xFF, 0), bytes('a', 0xFF, 0xFE, 0),
                "sans marque".getBytes(StandardCharsets.UTF_16LE))) {
            assertEquals(TextKind.BINARY, ProjectTextDecoder.classify(content));
        }
    }

    @Test
    void aNullCharacterAfterAUtf16MarkMakesTheContentBinary() {
        byte[] utf32LittleEndian = concat(bytes(0xFF, 0xFE, 0, 0), "password=x".getBytes(Charset.forName("UTF-32LE")));
        byte[] utf32BigEndian = concat(bytes(0, 0, 0xFE, 0xFF), "password=x".getBytes(Charset.forName("UTF-32BE")));
        for (byte[] content : List.of(
                utf32LittleEndian,
                utf32BigEndian,
                concat(UTF_16_LITTLE_ENDIAN_MARK, "pa\0ss".getBytes(StandardCharsets.UTF_16LE)),
                concat(UTF_16_BIG_ENDIAN_MARK, "pass\0".getBytes(StandardCharsets.UTF_16BE)))) {
            assertEquals(TextKind.BINARY, ProjectTextDecoder.classify(content));
        }
        // Octets nuls voisins de deux unités différentes : U+0100 puis U+0001 en gros-boutiste.
        assertText(TextKind.UTF_16_BOM, "\u0100\u0001",
                concat(UTF_16_BIG_ENDIAN_MARK, bytes(1, 0, 0, 1)));
    }

    @Test
    void aNullByteInTheLastPositionOfALargeContentIsFound() {
        byte[] content = new byte[100_000];
        Arrays.fill(content, (byte) 'x');
        assertEquals(TextKind.UTF_8, ProjectTextDecoder.classify(content));
        content[content.length - 1] = 0;
        assertEquals(TextKind.BINARY, ProjectTextDecoder.classify(content));
    }

    @Test
    void invalidUtf8FallsBackToLatin1WithoutReplacementCharacter() {
        assertText(TextKind.ISO_8859_1, "déploiement",
                bytes('d', 0xE9, 'p', 'l', 'o', 'i', 'e', 'm', 'e', 'n', 't'));
        assertText(TextKind.ISO_8859_1, "aÿ", bytes('a', 0xFF));
        assertText(TextKind.ISO_8859_1, "ÿ", bytes(0xFF));
    }

    @Test
    void sequencesThatStrictUtf8RefusesFallBackToLatin1() {
        for (byte[] content : List.of(
                bytes('a', 0xE2, 0x82),             // séquence tronquée en fin de contenu
                bytes(0xC0, 0xAF),                  // forme trop longue
                bytes(0xED, 0xA0, 0x80),            // demi-codet
                bytes(0xF4, 0x90, 0x80, 0x80))) {   // au-delà de U+10FFFF
            assertEquals(TextKind.ISO_8859_1, ProjectTextDecoder.classify(content));
            assertFalse(ProjectTextDecoder.decode(content).contains("\uFFFD"));
        }
    }

    @Test
    void chunkedClassificationGivesTheSameKindAsTheWholeContent() {
        for (byte[] content : List.of(
                utf8("déploiement € \uD83D\uDE00"),
                concat(UTF_8_MARK, utf8("été")),
                concat(UTF_16_LITTLE_ENDIAN_MARK, "été".getBytes(StandardCharsets.UTF_16LE)),
                concat(UTF_16_BIG_ENDIAN_MARK, bytes(1, 0, 0, 1)),
                concat(UTF_16_BIG_ENDIAN_MARK, "pass\0".getBytes(StandardCharsets.UTF_16BE)),
                concat(bytes(0xFF, 0xFE, 0, 0), "password=x".getBytes(Charset.forName("UTF-32LE"))),
                concat(bytes(0, 0, 0xFE, 0xFF), "password=x".getBytes(Charset.forName("UTF-32BE"))),
                bytes('a', 0xE9, 'b'),
                bytes('a', 0xE2, 0x82),
                bytes('a', 'b', 0),
                new byte[0])) {
            for (int size = 1; size <= 4; size++) {
                ProjectTextDecoder.Classifier classifier = new ProjectTextDecoder.Classifier();
                for (int offset = 0; offset < content.length; offset += size) {
                    classifier.accept(content, offset, Math.min(size, content.length - offset));
                }
                assertEquals(ProjectTextDecoder.classify(content), classifier.finish(), "taille de bloc " + size);
            }
        }
    }

    @Test
    void theClassifierReportsBinaryAsSoonAsTheNullByteIsRead() {
        ProjectTextDecoder.Classifier classifier = new ProjectTextDecoder.Classifier();
        byte[] text = utf8("texte");
        classifier.accept(text, 0, text.length);
        assertFalse(classifier.isBinary());
        classifier.accept(bytes(0), 0, 1);
        assertTrue(classifier.isBinary());

        ProjectTextDecoder.Classifier utf16 = new ProjectTextDecoder.Classifier();
        byte[] marked = concat(UTF_16_LITTLE_ENDIAN_MARK, "a".getBytes(StandardCharsets.UTF_16LE));
        utf16.accept(marked, 0, marked.length);
        assertFalse(utf16.isBinary());
    }

    @Test
    void projectFileReadsUseTheSameRule() throws Exception {
        Path file = temporaryDirectory.resolve("latin1.txt");
        Files.write(file, bytes('r', 0xE9, 'g', 'l', 'e'));

        assertEquals("régle", SafeFileIO.readStringNoFollow(file));
    }

    private static void assertText(TextKind kind, String text, byte[] content) {
        assertEquals(kind, ProjectTextDecoder.classify(content));
        assertEquals(text, ProjectTextDecoder.decode(content));
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] bytes(int... values) {
        byte[] content = new byte[values.length];
        for (int index = 0; index < values.length; index++) {
            content[index] = (byte) values[index];
        }
        return content;
    }

    private static byte[] concat(byte[] first, byte[] second) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        output.writeBytes(first);
        output.writeBytes(second);
        return output.toByteArray();
    }
}
