package com.nexus.architecture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** Vérifie le lecteur de membres qui mesure la longueur des méthodes du cœur. */
class JavaMemberReaderTest {

    private static Map<String, Integer> lengths(String source) {
        return JavaMemberReader.read(source).stream()
                .collect(Collectors.toMap(JavaMemberReader.Member::key, JavaMemberReader.Member::length));
    }

    @Test
    void measuresASimpleMethodFromItsDeclarationLineToItsClosingBrace() {
        String source = """
                package demo;

                class Sample {
                    /** Javadoc ignorée. */
                    @Override
                    public String name(
                            int count) {
                        return "x";
                    }
                }
                """;
        assertEquals(Map.of("demo.Sample#name(int)", 4), lengths(source));
        JavaMemberReader.Member member = JavaMemberReader.read(source).get(0);
        assertEquals(6, member.startLine());
        assertEquals(9, member.endLine());
    }

    @Test
    void ignoresBracesInStringsTextBlocksCharactersAndComments() {
        String source = """
                package demo;

                class Sample {
                    void braces() {
                        String text = "}";
                        char brace = '{';
                        String block = \"\"\"
                            } }
                            \"\"\";
                        // }
                        /* { */
                    }

                    void next() {
                    }
                }
                """;
        assertEquals(Map.of("demo.Sample#braces()", 9, "demo.Sample#next()", 2), lengths(source));
    }

    @Test
    void countsLambdasAndAnonymousClassesInTheEnclosingMethod() {
        String source = """
                package demo;

                class Sample {
                    void outer() {
                        Runnable lambda = () -> {
                            int a = 1;
                        };
                        Object anonymous = new Object() {
                            @Override
                            public String toString() {
                                return "x";
                            }
                        };
                    }
                }
                """;
        assertEquals(Map.of("demo.Sample#outer()", 11), lengths(source));
    }

    @Test
    void distinguishesOverloadsByTheirSimpleParameterTypes() {
        String source = """
                package demo;

                import java.util.List;

                class Sample {
                    Sample(java.util.Map<String, List<Integer>> map, String... names) {
                    }

                    void put(String key) {
                    }

                    void put(List<String> keys, final int limit) {
                    }
                }
                """;
        assertEquals(Map.of(
                "demo.Sample#Sample(Map,String...)", 2,
                "demo.Sample#put(String)", 2,
                "demo.Sample#put(List,int)", 2), lengths(source));
    }

    @Test
    void measuresMethodsWhateverTheirThrowsClause() {
        String source = """
                package demo;

                class Sample {
                    void one() throws java.io.IOException {
                    }

                    void two(int count)
                            throws java.io.IOException, IllegalStateException {
                        count++;
                    }

                    <T> T three(List<T> values) throws Exception {
                        return values.get(0);
                    }

                    void four() {
                        throw new IllegalStateException("throws");
                    }

                    void five() throws @Deprecated Exception, @Deprecated java.io.IOException {
                        four();
                    }
                }
                """;
        assertEquals(Map.of(
                "demo.Sample#one()", 2,
                "demo.Sample#two(int)", 4,
                "demo.Sample#three(List)", 3,
                "demo.Sample#four()", 3,
                "demo.Sample#five()", 3), lengths(source));
    }

    @Test
    void doesNotCountTheBodyOfALongRecordButCountsItsMethods() {
        StringBuilder source = new StringBuilder("package demo;\n\nrecord Wide(\n");
        for (int index = 0; index < 100; index++) {
            source.append("        int field").append(index).append(index < 99 ? ",\n" : "\n");
        }
        source.append("""
                    ) {
                    Wide {
                        if (field0 < 0) {
                            throw new IllegalArgumentException();
                        }
                    }

                    int first() {
                        return field0;
                    }
                }
                """);
        Map<String, Integer> lengths = lengths(source.toString());
        assertEquals(Map.of("demo.Wide#Wide()", 5, "demo.Wide#first()", 3), lengths);
    }

    @Test
    void ignoresControlBlocksInitializersEnumConstantBodiesAndAnnotationArguments() {
        String source = """
                package demo;

                class Sample {
                    private static final int[] VALUES = {1, 2};

                    static {
                        VALUES[0] = 3;
                    }

                    @SuppressWarnings({"a", "b"})
                    void guarded() {
                        if (VALUES.length > 0) {
                            synchronized (this) {
                            }
                        }
                    }

                    enum Mode {
                        FIRST {
                            @Override
                            int weight() {
                                return 1;
                            }
                        },
                        SECOND;

                        int weight() {
                            return 0;
                        }
                    }
                }
                """;
        assertEquals(Map.of("demo.Sample#guarded()", 6, "demo.Sample.Mode#weight()", 3), lengths(source));
    }

    @Test
    void reportsNoMemberForAnInterfaceWithOnlyAbstractMethods() {
        List<JavaMemberReader.Member> members = JavaMemberReader.read("""
                package demo;

                interface Port {
                    void run();
                }
                """);
        assertTrue(members.isEmpty());
    }
}
