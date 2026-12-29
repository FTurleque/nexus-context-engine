package com.nexus.benchmark;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Fichiers synthétiques des formats que NEXUS indexe hors de Java, avec un nombre connu de valeurs factices. */
enum NonJavaCorpus {

    YAML("yml", """
            # Deploiement du service %1$d
            services:
              service-%1$d:
                image: registry.example.invalid/service:%1$d
                ports:
                  - "8080:8080"
                environment:
                  - name: LOG_LEVEL
                    value: info
                  - name: DB_PASSWORD
                    value: FAKE1
                healthcheck:
                  interval: 30s
                  retries: 3
            datasource:
              url: jdbc:postgresql://db.example.invalid/base%1$d
              password: FAKE1
            """, 2),
    JSON("json", """
            {
              "service": "service-%1$d",
              "replicas": 3,
              "endpoints": ["/health", "/orders", "/invoices"],
              "limits": {"memory": "512Mi", "cpu": 2, "enabled": true},
              "database": {
                "host": "db.example.invalid",
                "port": 5432,
                "password": "FAKE1"
              },
              "environment": [
                {"name": "LOG_LEVEL", "value": "info"},
                {"name": "API_TOKEN", "value": "FAKE1"}
              ]
            }
            """, 2),
    MARKDOWN("md", """
            # Service %1$d

            Ce guide explique comment installer le service, le configurer et lire ses journaux.

            - Installer les dependances avant le premier lancement.
            - Relire la configuration du port et du niveau de journalisation.

            | Option | Role |
            |---|---|
            | `port` | port d'ecoute |

            ```bash
            export DB_PASSWORD=FAKE1
            ./service --port 8080 --verbose
            ```
            """, 1),
    SCRIPT("sh", """
            #!/usr/bin/env bash
            set -euo pipefail
            TARGET="build/service-%1$d"
            export API_TOKEN=FAKE1
            for file in "$TARGET"/*.log; do
              if [[ -s "$file" ]]; then
                gzip --keep "$file"
              fi
            done
            curl -u admin:FAKE1 https://service.example.invalid/reload
            """, 2);

    /** Valeur factice semée dans chaque bloc : aucune ne reste dans un document masqué. */
    static final String FAKE_VALUE = "FAKE1";

    private final String extension;
    private final String block;
    private final int valuesPerBlock;

    NonJavaCorpus(String extension, String block, int valuesPerBlock) {
        this.extension = extension;
        this.block = block;
        this.valuesPerBlock = valuesPerBlock;
    }

    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    String extension() {
        return extension;
    }

    /** Document de {@code blocks} blocs, distinct pour chaque {@code index}. */
    String document(int index, int blocks) {
        StringBuilder content = new StringBuilder(blocks * (block.length() + 8));
        for (int number = 0; number < blocks; number++) {
            content.append(block.formatted(index * blocks + number));
        }
        return content.toString();
    }

    int seededValues(int blocks) {
        return blocks * valuesPerBlock;
    }

    /** Documents d'environ {@code documentChars} caractères, jusqu'à {@code totalChars} au moins. */
    Documents documents(int totalChars, int documentChars) {
        int blocks = Math.max(1, documentChars / block.length());
        List<String> documents = new ArrayList<>();
        long chars = 0;
        while (chars < totalChars) {
            String document = document(documents.size(), blocks);
            documents.add(document);
            chars += document.length();
        }
        return new Documents(documents, documents.size() * seededValues(blocks));
    }

    record Documents(List<String> contents, int seededValues) {
    }
}
