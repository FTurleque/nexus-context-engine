package com.nexus.search;

import org.junit.jupiter.api.Test;

import javax.lang.model.SourceVersion;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Mots vides d'une requête (capacité OpenSpec {@code context-file-fragments}). */
class QueryStopWordsTest {

    /** Mots réservés de Kotlin, TypeScript, JavaScript et Python. */
    private static final String LANGUAGE_KEYWORDS = """
            as break class continue do else false for fun if in interface is null object package return super
            this throw true try typealias typeof val var when while
            await case catch const debugger default delete enum export extends finally function implements import
            instanceof let new private protected public static switch void with yield
            and assert async def del elif except from global lambda none nonlocal not or pass raise
            """;

    /** Mots réservés par SQL-92, SQL:2016, SQL:2023 ou PostgreSQL 16 (annexe C de sa documentation). */
    private static final String SQL_KEYWORDS = """
            abs absent absolute acos action add all allocate alter analyse analyze and any any_value are array
            array_agg array_max_cardinality as asc asensitive asin assertion asymmetric at atan atomic
            authorization avg begin begin_frame begin_partition between bigint binary bit bit_length blob
            boolean both btrim by call called cardinality cascade cascaded case cast catalog ceil ceiling char
            character character_length char_length check classifier clob close coalesce collate collation
            collect column commit concurrently condition connect connection constraint constraints contains
            continue convert copy corr corresponding cos cosh count covar_pop covar_samp create cross cube
            cume_dist current current_catalog current_date current_default_transform_group current_path
            current_role current_row current_schema current_time current_timestamp
            current_transform_group_for_type current_user cursor cycle datalink date day deallocate dec decfloat
            decimal declare default deferrable deferred define delete dense_rank deref desc describe descriptor
            deterministic diagnostics disconnect distinct dlnewcopy dlpreviouscopy dlurlcomplete
            dlurlcompleteonly dlurlcompletewrite dlurlpath dlurlpathonly dlurlpathwrite dlurlscheme dlurlserver
            dlvalue do domain double drop dynamic each element else empty end end-exec end_frame end_partition
            equals escape every except exception exec execute exists exp external extract false fetch filter
            first first_value float floor for foreign found frame_row free freeze from full function fusion get
            global go goto grant greatest group grouping groups having hold hour identity ilike immediate import
            in indicator initial initially inner inout input insensitive insert int integer intersect
            intersection interval into is isnull isolation join json json_array json_arrayagg json_exists
            json_object json_objectagg json_query json_scalar json_serialize json_table json_table_primitive
            json_value key lag language large last last_value lateral lead leading least left level like
            like_regex limit listagg ln local localtime localtimestamp log log10 lower lpad ltrim match matches
            match_number match_recognize max member merge method min minute mod modifies module month multiset
            names national natural nchar nclob new next no none normalize not notnull nth_value ntile null
            nullif numeric occurrences_regex octet_length of offset old omit on one only open option or order
            out outer output over overlaps overlay pad parameter partial partition pattern per percent
            percentile_cont percentile_disc percent_rank period placing portion position position_regex power
            precedes precision prepare preserve primary prior privileges procedure ptf public range rank read
            reads real recursive ref references referencing regr_avgx regr_avgy regr_count regr_intercept
            regr_r2 regr_slope regr_sxx regr_sxy regr_syy relative release restrict result return returning
            returns revoke right rollback rollup row rows row_number rpad rtrim running savepoint schema scope
            scroll search second section seek select sensitive session session_user set show similar sin sinh
            size skip smallint some space specific specifictype sql sqlcode sqlerror sqlexception sqlstate
            sqlwarning sqrt start static stddev_pop stddev_samp submultiset subset substring substring_regex
            succeeds sum symmetric system system_time system_user table tablesample tan tanh temporary then time
            timestamp timezone_hour timezone_minute to trailing transaction translate translate_regex
            translation treat trigger trim trim_array true truncate uescape union unique unknown unnest update
            upper usage user using value values value_of varbinary varchar variadic varying var_pop var_samp
            verbose versioning view when whenever where width_bucket window with within without work write xml
            xmlagg xmlattributes xmlbinary xmlcast xmlcomment xmlconcat xmldocument xmlelement xmlexists
            xmlforest xmliterate xmlnamespaces xmlparse xmlpi xmlquery xmlserialize xmltable xmltext xmlvalidate
            year zone
            """;

    @Test
    void stopWordsAreDroppedAndTheOrderOfTheOthersIsKept() {
        assertEquals(
                List.of("token", "budget", "contexte"),
                QueryStopWords.retainedTerms(List.of("le", "token", "the", "budget", "de", "contexte", "token")));
    }

    @Test
    void anIdentifierThatContainsAStopWordIsKept() {
        assertEquals(List.of("deploy"), QueryStopWords.retainedTerms(List.of("de", "deploy")));
    }

    @Test
    void aQueryMadeOnlyOfStopWordsKeepsThemAll() {
        assertEquals(List.of("the", "an"), QueryStopWords.retainedTerms(List.of("the", "an", "the")));
    }

    @Test
    void anEmptyQueryStaysEmpty() {
        assertEquals(List.of(), QueryStopWords.retainedTerms(List.of()));
    }

    @Test
    void stopWordsAreRecognizedWithoutRegardToCaseNorDiacritics() {
        assertEquals(List.of("index"), QueryStopWords.retainedTerms(List.of("être", "etre", "ÊTRE", "Le", "index")));
    }

    @Test
    void commentIsKeptUnlessAnotherFrenchStopWordAccompaniesIt() {
        assertEquals(List.of("strip", "comment"), QueryStopWords.retainedTerms(List.of("strip", "the", "comment")));
        assertEquals(List.of("COMMENT", "parser"), QueryStopWords.retainedTerms(List.of("COMMENT", "parser")));
        assertEquals(List.of("comment"), QueryStopWords.retainedTerms(List.of("comment")));
        assertEquals(List.of("comment"), QueryStopWords.retainedTerms(List.of("the", "comment")));

        assertEquals(List.of("calculer", "budget"),
                QueryStopWords.retainedTerms(List.of("comment", "calculer", "le", "budget")));
        assertEquals(List.of("index"), QueryStopWords.retainedTerms(List.of("COMMENT", "ÊTRE", "index")));
        assertEquals(List.of("indexation"), QueryStopWords.retainedTerms(List.of("comment", "l", "indexation")));
        assertEquals(List.of("comment", "le"), QueryStopWords.retainedTerms(List.of("comment", "le")));
    }

    @Test
    void noStopWordIsAReservedWord() {
        Set<String> reserved = Stream.of(LANGUAGE_KEYWORDS, SQL_KEYWORDS)
                .flatMap(words -> Stream.of(words.split("\\s+")))
                .collect(Collectors.toSet());

        Set<String> conflicts = QueryStopWords.WORDS.stream()
                .filter(word -> reserved.contains(word) || SourceVersion.isKeyword(word))
                .collect(Collectors.toCollection(TreeSet::new));

        assertEquals(Set.of(), conflicts);
    }
}
