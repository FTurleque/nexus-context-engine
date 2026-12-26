package com.nexus.search.lucene;

import com.nexus.config.NexusPaths;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.FieldInfos;
import org.apache.lucene.index.MultiTerms;
import org.apache.lucene.index.Terms;
import org.apache.lucene.index.TermsEnum;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.IOException;
import java.util.UUID;

/** Lit les termes d'un index lexical sans passer par la recherche, qui refuse un index d'une autre version. */
public final class RawLexicalIndex {

    private RawLexicalIndex() {
    }

    /** Vrai si un terme d'un champ quelconque contient {@code fragment}. */
    public static boolean containsTerm(NexusPaths paths, UUID projectId, String fragment) throws IOException {
        try (Directory directory = FSDirectory.open(paths.projectLuceneIndex(projectId));
             DirectoryReader reader = DirectoryReader.open(directory)) {
            for (String field : FieldInfos.getIndexedFields(reader)) {
                if (fieldContains(MultiTerms.getTerms(reader, field), fragment)) {
                    return true;
                }
            }
            return false;
        }
    }

    private static boolean fieldContains(Terms terms, String fragment) throws IOException {
        if (terms == null) {
            return false;
        }
        TermsEnum values = terms.iterator();
        while (values.next() != null) {
            if (values.term().utf8ToString().contains(fragment)) {
                return true;
            }
        }
        return false;
    }
}
