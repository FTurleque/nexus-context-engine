package com.nexus.search.lucene;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.LowerCaseFilter;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.standard.StandardTokenizer;

/**
 * Seul analyseur de l'index lexical, à l'écriture comme à la requête : découpage Unicode,
 * minuscules, puis retrait des signes diacritiques.
 */
final class NexusTextAnalyzer extends Analyzer {

    /**
     * Version écrite dans les données de commit Lucene. La changer avec toute règle d'analyse, et
     * ajouter une migration d'invalidation : un index d'une autre version est reconstruit.
     */
    static final String LEXICAL_ANALYSIS_VERSION = "lexical-analysis-v1";

    @Override
    protected TokenStreamComponents createComponents(String fieldName) {
        StandardTokenizer tokenizer = new StandardTokenizer();
        return new TokenStreamComponents(tokenizer, fold(tokenizer));
    }

    @Override
    protected TokenStream normalize(String fieldName, TokenStream input) {
        return fold(input);
    }

    private static TokenStream fold(TokenStream input) {
        return new DiacriticFoldingFilter(new LowerCaseFilter(input));
    }
}
