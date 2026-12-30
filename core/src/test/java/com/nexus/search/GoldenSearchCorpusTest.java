package com.nexus.search;

import com.nexus.config.NexusPaths;
import com.nexus.index.IndexRepository;
import com.nexus.index.scan.ProjectScanners;
import com.nexus.index.service.ProjectIndexingServices;
import com.nexus.index.java.JavaParserLanguageAnalyzer;
import com.nexus.index.markdown.MarkdownLanguageAnalyzer;
import com.nexus.persistence.sqlite.SqliteDatabase;
import com.nexus.persistence.sqlite.SqliteIndexRepository;
import com.nexus.persistence.sqlite.SqliteProjectRepository;
import com.nexus.project.ProjectDescriptor;
import com.nexus.project.ProjectRegistry;
import com.nexus.project.ProjectRepository;
import com.nexus.ranking.DeterministicContextRanker;
import com.nexus.ranking.RankedCandidate;
import com.nexus.ranking.graph.GraphCandidateEnricher;
import com.nexus.search.evaluation.SearchQualityMetrics;
import com.nexus.search.lucene.LuceneFileSearchStrategy;
import com.nexus.search.lucene.LuceneSearchIndex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GoldenSearchCorpusTest {

    private static final int K = 3;
    private static final String CORPUS_RESOURCE = "/corpus/search-golden-queries.tsv";
    private static final int COLUMNS = 3;

    @TempDir
    Path temporaryDirectory;

    /**
     * Liste fermée des familles, avec leurs seuils : nombre de requêtes, rappel@K et MRR.
     *
     * <p>{@code anglais} porte les douze requêtes d'origine, qui gardent aussi leurs seuils de précision et de
     * nDCG. Un seuil se pose à la mesure tronquée à deux décimales et ne s'abaisse pas.</p>
     */
    private enum Family {
        ANGLAIS("anglais", 12, 1.00d, 0.91d),
        FRANCAIS("francais", 7, 1.00d, 1.00d),
        CONFIGURATION("configuration", 7, 1.00d, 0.92d);

        private static final double ENGLISH_MINIMUM_PRECISION = 0.38d;
        private static final double ENGLISH_MINIMUM_NDCG = 0.93d;

        private final String id;
        private final int minimumQueries;
        private final double minimumRecall;
        private final double minimumReciprocalRank;

        Family(String id, int minimumQueries, double minimumRecall, double minimumReciprocalRank) {
            this.id = id;
            this.minimumQueries = minimumQueries;
            this.minimumRecall = minimumRecall;
            this.minimumReciprocalRank = minimumReciprocalRank;
        }
    }

    private record GoldenQuery(String query, Set<String> relevantPaths, Family family) {
    }

    private record Ranking(GoldenQuery golden, List<String> paths) {
    }

    private record Quality(int queries, double precision, double recall, double reciprocalRank, double ndcg) {
    }

    @Test
    void keepsRelevantFilesHighlyRankedForRepresentativeQueries() throws Exception {
        List<Ranking> rankings = measure(loadCorpus());

        List<String> failures = new ArrayList<>();
        for (Family family : Family.values()) {
            Quality quality = quality(family, rankings);
            System.out.printf(Locale.ROOT,
                    "NEXUS quality baseline: family=%s, corpus=%d, mean precision@%d=%.4f, mean recall@%d=%.4f, MRR=%.4f, nDCG@%d=%.4f%n",
                    family.id, quality.queries(), K, quality.precision(), K, quality.recall(),
                    quality.reciprocalRank(), K, quality.ndcg());
            failures.addAll(failures(family, quality));
        }
        assertEquals(List.of(), failures);
    }

    @Test
    void aCompetingConfigurationAheadOfEveryEnglishAnswerFails() throws Exception {
        List<Ranking> degraded = loadCorpus().stream()
                .map(golden -> new Ranking(golden, Stream.concat(
                        Stream.of("config/application.yml"), golden.relevantPaths().stream().sorted()).toList()))
                .toList();

        List<String> failures = failures(Family.ANGLAIS, quality(Family.ANGLAIS, degraded));

        assertEquals(List.of("anglais MRR : mesuré 0.5000 < seuil 0.91"), failures.stream()
                .filter(failure -> failure.startsWith("anglais MRR")).toList());
    }

    @Test
    void rejectsAnUnknownFamilyAndAnIncompleteLine() throws Exception {
        String corpus = RepositoryReferenceCorpus.readResource(CORPUS_RESOURCE);

        String unknown = loadFailure(corpus + "\nma requête\tdocs/security.md\tfamille-inconnue\n");
        assertTrue(unknown.contains("ma requête") && unknown.contains("famille-inconnue"), unknown);
        for (String line : List.of("ma requête\tdocs/security.md", "ma requête\tdocs/security.md\t ", "ma requête\t\tanglais")) {
            assertTrue(loadFailure(corpus + "\n" + line + "\n").contains("ma requête"), line);
        }
    }

    @Test
    void rejectsAnEmptiedFamily() throws Exception {
        String corpus = RepositoryReferenceCorpus.readResource(CORPUS_RESOURCE).lines()
                .filter(line -> !line.endsWith("\tfrancais"))
                .collect(Collectors.joining("\n"));

        String message = loadFailure(corpus);

        assertTrue(message.contains("francais : 0 requête"), message);
    }

    private List<Ranking> measure(List<GoldenQuery> corpus) throws Exception {
        Path projectRoot = Files.createDirectories(temporaryDirectory.resolve("project"));
        writeFixtures(projectRoot);
        writeConfigurationFixtures(projectRoot);
        writeFrenchFixtures(projectRoot);

        NexusPaths paths = new NexusPaths(temporaryDirectory.resolve("nexus-home"));
        SqliteDatabase database = new SqliteDatabase(paths);
        ProjectRepository projectRepository = new SqliteProjectRepository(database);
        IndexRepository indexRepository = new SqliteIndexRepository(database);
        ProjectDescriptor registered = new ProjectRegistry(projectRepository).register(projectRoot, "demo");
        LuceneSearchIndex searchIndex = new LuceneSearchIndex(paths);
        ProjectIndexingServices.of(
                projectRepository,
                indexRepository,
                ProjectScanners.withDefaults(),
                List.of(new JavaParserLanguageAnalyzer(), new MarkdownLanguageAnalyzer()),
                searchIndex).index(registered.id());
        ProjectDescriptor project = projectRepository.findById(registered.id()).orElseThrow();
        assertEquals(writtenPaths(projectRoot), new TreeSet<>(indexRepository.findFiles(project.id()).keySet()),
                "every fixture must be indexed: a file left out would not compete");

        SearchService service = new SearchService(
                List.of(
                        new LuceneFileSearchStrategy(searchIndex),
                        new SymbolSearchStrategy(indexRepository)),
                List.of(new GraphCandidateEnricher(indexRepository)),
                new DeterministicContextRanker());
        List<Ranking> rankings = new ArrayList<>();
        for (GoldenQuery golden : corpus) {
            rankings.add(new Ranking(golden, distinctPaths(project, service.search(project, golden.query(), 20, false))));
        }
        return rankings;
    }

    private static Set<String> writtenPaths(Path projectRoot) throws IOException {
        try (Stream<Path> files = Files.walk(projectRoot)) {
            return files.filter(Files::isRegularFile)
                    .map(file -> projectRoot.relativize(file).toString().replace('\\', '/'))
                    .collect(Collectors.toCollection(TreeSet::new));
        }
    }

    private static Quality quality(Family family, List<Ranking> rankings) {
        List<Ranking> selected = rankings.stream().filter(ranking -> ranking.golden().family() == family).toList();
        return new Quality(
                selected.size(),
                mean(selected, ranking -> SearchQualityMetrics.precisionAtK(
                        ranking.paths(), ranking.golden().relevantPaths(), K)),
                mean(selected, ranking -> SearchQualityMetrics.recallAtK(
                        ranking.paths(), ranking.golden().relevantPaths(), K)),
                mean(selected, ranking -> SearchQualityMetrics.reciprocalRank(
                        ranking.paths(), ranking.golden().relevantPaths())),
                mean(selected, ranking -> SearchQualityMetrics.ndcgAtK(
                        ranking.paths(), ranking.golden().relevantPaths(), K)));
    }

    /** Moyennes d'une famille comparées à ses seuils : une ligne par métrique sous le sien. */
    private static List<String> failures(Family family, Quality quality) {
        List<String> failures = new ArrayList<>();
        requireAtLeast(failures, family, "rappel@" + K, quality.recall(), family.minimumRecall);
        requireAtLeast(failures, family, "MRR", quality.reciprocalRank(), family.minimumReciprocalRank);
        if (family == Family.ANGLAIS) {
            requireAtLeast(failures, family, "précision@" + K, quality.precision(), Family.ENGLISH_MINIMUM_PRECISION);
            requireAtLeast(failures, family, "nDCG@" + K, quality.ndcg(), Family.ENGLISH_MINIMUM_NDCG);
        }
        return failures;
    }

    private static double mean(List<Ranking> rankings, ToDoubleFunction<Ranking> metric) {
        return rankings.stream().mapToDouble(metric).average().orElseThrow();
    }

    private static void requireAtLeast(
            List<String> failures, Family family, String metric, double measured, double minimum) {
        if (measured < minimum) {
            failures.add(String.format(Locale.ROOT, "%s %s : mesuré %.4f < seuil %.2f",
                    family.id, metric, measured, minimum));
        }
    }

    private static void writeFixtures(Path projectRoot) throws Exception {
        write(projectRoot, "src/main/java/demo/pdf/PdfUploadService.java", """
                package demo.pdf;
                import demo.storage.DocumentRepository;
                public class PdfUploadService {
                    private final DocumentRepository repository = new DocumentRepository();
                    public void uploadPdf(byte[] content) {
                        repository.saveDocument(content);
                    }
                }
                """);
        write(projectRoot, "src/main/java/demo/storage/DocumentRepository.java", """
                package demo.storage;
                public class DocumentRepository {
                    public void saveDocument(byte[] content) {}
                }
                """);
        write(projectRoot, "src/main/java/demo/web/UnrelatedController.java", """
                package demo.web;
                public class UnrelatedController {
                    public void health() {}
                }
                """);
        write(projectRoot, "src/main/java/demo/security/JwtTokenValidator.java", """
                package demo.security;
                public class JwtTokenValidator {
                    public boolean validateBearerToken(String token) {
                        return token != null && !token.isBlank(); // signature and expiration validation fixture
                    }
                }
                """);
        write(projectRoot, "src/main/java/demo/order/OrderCheckoutService.java", """
                package demo.order;
                import demo.payment.PaymentGatewayClient;
                public class OrderCheckoutService {
                    private final PaymentGatewayClient paymentGateway = new PaymentGatewayClient();
                    public void checkoutOrder(String orderId) {
                        paymentGateway.capturePayment(orderId);
                    }
                }
                """);
        write(projectRoot, "src/main/java/demo/payment/PaymentGatewayClient.java", """
                package demo.payment;
                public class PaymentGatewayClient {
                    public void capturePayment(String orderId) {
                        // retry timeout payment gateway fixture
                    }
                }
                """);
        write(projectRoot, "src/main/java/demo/inventory/InventoryReservationService.java", """
                package demo.inventory;
                public class InventoryReservationService {
                    public void reserveStock(String sku) {
                        // warehouse stock reservation fixture
                    }
                }
                """);
        write(projectRoot, "src/main/java/demo/profile/UserProfileController.java", """
                package demo.profile;
                public class UserProfileController {
                    public void updateProfileAvatar(String userId, String avatarUrl) {}
                }
                """);
        write(projectRoot, "src/main/java/demo/audit/AuditEventRepository.java", """
                package demo.audit;
                public class AuditEventRepository {
                    public void persistSecurityAuditEvent(String event) {}
                }
                """);
        write(projectRoot, "src/main/java/demo/cache/CacheEvictionJob.java", """
                package demo.cache;
                public class CacheEvictionJob {
                    public void evictExpiredCacheEntries() {}
                }
                """);
        write(projectRoot, "docs/security.md", """
                # Remote security

                Remote deployments require bearer token rotation and TLS termination.
                Never expose a remote endpoint without an explicit trust boundary.
                """);
    }

    /** Configurations courtes et script qui portent les mots des requêtes : ils concurrencent les sources. */
    private static void writeConfigurationFixtures(Path projectRoot) throws Exception {
        write(projectRoot, "config/application.yml", """
                server:
                  port: 8443
                management:
                  health:
                    enabled: true   # answered by the health controller
                upload:
                  pdf:
                    max-size: 20MB
                    directory: /var/lib/demo/documents
                inventory:
                  warehouse: north
                  stock:
                    reserve-minutes: 15
                """);
        write(projectRoot, "config/payment.properties", """
                # Payment gateway used by the order checkout
                payment.gateway.url=https://payments.example.test
                payment.capture.timeout=5s
                payment.capture.retry=3
                payment.currency=EUR
                """);
        write(projectRoot, "config/cache.yml", """
                cache:
                  entries:
                    maximum: 5000
                    expired:
                      evict-every: 10m
                """);
        write(projectRoot, "config/security.yml", """
                jwt:
                  issuer: demo
                  clock-skew: 30s
                bearer:
                  validate-expiration: true
                """);
        write(projectRoot, "config/audit.json", """
                {
                  "audit": {
                    "security": { "persist": true, "event": ["login", "export"] },
                    "retentionDays": 365
                  }
                }
                """);
        write(projectRoot, "config/profile.json", """
                {
                  "profile": {
                    "avatar": { "update": true, "maxWidth": 512, "formats": ["png", "webp"] }
                  }
                }
                """);
        write(projectRoot, "scripts/reload-tls.sh", """
                #!/usr/bin/env bash
                # Reload the TLS certificate of the remote endpoint after a bearer rotation.
                set -euo pipefail
                systemctl reload demo-proxy
                """);
    }

    /** Contenus en français, écrits sans accents comme beaucoup de sources, et leurs configurations concurrentes. */
    private static void writeFrenchFixtures(Path projectRoot) throws Exception {
        write(projectRoot, "docs/restauration.md", """
                # Procedure de restauration

                Apres une panne, arreter le service, restaurer la derniere sauvegarde puis relancer l'indexation.
                Controler ensuite que les commandes en cours sont toujours presentes.
                """);
        write(projectRoot, "docs/journaux.md", """
                # Journaux d'acces

                Les journaux d'acces sont conserves un an sur le serveur, puis supprimes chaque nuit.
                """);
        write(projectRoot, "src/main/java/demo/invoice/InvoiceRounding.java", """
                package demo.invoice;
                public class InvoiceRounding {
                    /** Regle d'arrondi des montants factures : au centime le plus proche. */
                    public long roundToCents(double amount) {
                        return Math.round(amount * 100);
                    }
                }
                """);
        write(projectRoot, "src/main/java/demo/invoice/UnpaidInvoiceReminder.java", """
                package demo.invoice;
                public class UnpaidInvoiceReminder {
                    /** Relance le client quand le delai d'une facture impayee est depasse. */
                    public void remindCustomer(String invoiceId) {}
                }
                """);
        write(projectRoot, "src/main/java/demo/account/InactiveAccountJob.java", """
                package demo.account;
                public class InactiveAccountJob {
                    /** Desactive un compte inactif depuis plus de six mois. */
                    public void disableInactiveAccounts() {}
                }
                """);
        write(projectRoot, "src/main/java/demo/contract/EarlyTerminationFee.java", """
                package demo.contract;
                public class EarlyTerminationFee {
                    /** Penalite de resiliation anticipee, au prorata des mois restants. */
                    public long feeInCents(int remainingMonths, long monthlyCents) {
                        return remainingMonths * monthlyCents / 2;
                    }
                }
                """);
        write(projectRoot, "config/contrat.yml", """
                contrat:
                  resiliation:
                    preavis-jours: 30
                  penalite:
                    retard-pourcent: 10
                """);
        write(projectRoot, "config/facturation.properties", """
                # Facturation : delai de relance d'une facture impayee, en jours
                facture.relance.delai=15
                facture.arrondi=centime
                """);
        write(projectRoot, "config/exploitation.yml", """
                sauvegarde:
                  heure: "02:30"
                  copies: 14
                journaux:
                  niveau: info
                compte:
                  inactif-apres-jours: 180
                """);
        write(projectRoot, "scripts/verifier-sauvegarde.sh", """
                #!/usr/bin/env bash
                # Verifie la taille et la date de la sauvegarde quotidienne.
                set -euo pipefail
                find /var/backups/demo -name '*.zip' -mtime -1 -size +1M | grep -q .
                """);
    }

    private static List<String> distinctPaths(ProjectDescriptor project, List<RankedCandidate> results) {
        Set<String> paths = new LinkedHashSet<>();
        for (RankedCandidate result : results) {
            paths.add(project.rootPath().relativize(result.candidate().path()).toString().replace('\\', '/'));
        }
        return List.copyOf(paths);
    }

    private static List<GoldenQuery> loadCorpus() throws IOException {
        return parse(RepositoryReferenceCorpus.readResource(CORPUS_RESOURCE));
    }

    private static List<GoldenQuery> parse(String content) {
        List<GoldenQuery> corpus = RepositoryReferenceCorpus.dataLines(content).stream()
                .map(GoldenSearchCorpusTest::parseGoldenQuery)
                .toList();
        for (Family family : Family.values()) {
            long queries = corpus.stream().filter(golden -> golden.family() == family).count();
            if (queries < family.minimumQueries) {
                throw new IllegalStateException("Famille " + family.id + " : " + queries + " requête(s), au moins "
                        + family.minimumQueries + " attendues");
            }
        }
        return corpus;
    }

    private static GoldenQuery parseGoldenQuery(String line) {
        String[] columns = line.split("\\t", -1);
        if (columns.length != COLUMNS || Arrays.stream(columns).anyMatch(String::isBlank)) {
            throw new IllegalStateException("Ligne de corpus invalide, attendu « requête, chemins, famille » : " + line);
        }
        Family family = Arrays.stream(Family.values())
                .filter(candidate -> candidate.id.equals(columns[2]))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Famille inconnue pour la requête « " + columns[0] + " » : " + columns[2]));
        return new GoldenQuery(columns[0], Set.of(columns[1].split(";", -1)), family);
    }

    private static String loadFailure(String corpus) {
        return assertThrows(IllegalStateException.class, () -> parse(corpus)).getMessage();
    }

    private static void write(Path root, String relativePath, String content) throws Exception {
        Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
