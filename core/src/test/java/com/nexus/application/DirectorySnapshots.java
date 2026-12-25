package com.nexus.application;

import com.nexus.index.FileHasher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

/** Relevés d'arborescence (chemin, empreinte, date) comparés avant et après une opération. */
final class DirectorySnapshots {

    private DirectorySnapshots() {
    }

    static Map<String, String> of(Path root) throws IOException {
        Map<String, String> snapshot = new TreeMap<>();
        try (var paths = Files.walk(root)) {
            for (Path path : paths.toList()) {
                String state = Files.isRegularFile(path)
                        ? FileHasher.sha256(Files.readAllBytes(path)) + "@" + Files.getLastModifiedTime(path)
                        : "directory";
                snapshot.put(root.relativize(path).toString(), state);
            }
        }
        return snapshot;
    }
}
