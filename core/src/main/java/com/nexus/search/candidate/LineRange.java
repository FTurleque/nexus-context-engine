package com.nexus.search.candidate;

/** Plage de lignes d'un fichier, à partir de 1, bornes comprises. */
public record LineRange(int startLine, int endLine) {

    public LineRange {
        requireValid(startLine, endLine);
    }

    public static void requireValid(int startLine, int endLine) {
        if (startLine < 1 || endLine < startLine) {
            throw new IllegalArgumentException("invalid line range: " + startLine + "-" + endLine);
        }
    }
}
