package com.nexus.search.semantic;

import com.nexus.index.FileCategory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class SemanticVectorDocumentTest {

    @Test
    void equalityComparesTheVectorContent() {
        SemanticVectorDocument document = document("a.md", FileCategory.DOCUMENTATION, "texte", 1f, 2f);
        SemanticVectorDocument same = document("a.md", FileCategory.DOCUMENTATION, "texte", 1f, 2f);

        assertEquals(document, same);
        assertEquals(document.hashCode(), same.hashCode());
        assertNotEquals(document, document("a.md", FileCategory.DOCUMENTATION, "texte", 1f, 3f));
        assertNotEquals(document, document("b.md", FileCategory.DOCUMENTATION, "texte", 1f, 2f));
        assertNotEquals(document, document("a.md", FileCategory.SOURCE, "texte", 1f, 2f));
        assertNotEquals(document, document("a.md", FileCategory.DOCUMENTATION, "autre", 1f, 2f));
        assertNotEquals(document, new SemanticVectorDocument(
                "a.md", FileCategory.DOCUMENTATION, "texte", 1, 5, new float[] {1f, 2f}));
        assertNotEquals(null, document);
    }

    @Test
    void theTextFormShowsSizesInsteadOfTheExcerptAndTheVector() {
        assertEquals("SemanticVectorDocument[relativePath=a.md, category=DOCUMENTATION, lines=1-4, "
                        + "excerptLength=5, vectorDimension=2]",
                document("a.md", FileCategory.DOCUMENTATION, "texte", 1f, 2f).toString());
    }

    private static SemanticVectorDocument document(String path, FileCategory category, String excerpt, float... vector) {
        return new SemanticVectorDocument(path, category, excerpt, 1, 4, vector);
    }
}
