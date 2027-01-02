#!/usr/bin/env python3
"""Contrats de la documentation opérationnelle : versions, workflows, scripts PowerShell, ancres d'intégrité."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET
from contract_checks import Checker
from environment_variables import SOURCE_ROOTS, environment_variables


def main() -> int:
    root = Path.cwd()


    checks = Checker(root)
    text, require, forbid = checks.text, checks.require, checks.forbid


    # Dependabot-managed versions live in pom.xml only: the documentation names the property.
    pom = ET.parse(root / "pom.xml").getroot()


    def pom_property(name: str) -> str:
        value = next(
            (
                element.text.strip()
                for element in pom.iter()
                if element.tag.rsplit("}", 1)[-1] == name and element.text and element.text.strip()
            ),
            None,
        )
        if not value:
            raise SystemExit(f"version contract drift: pom.xml does not declare {name}")
        return value


    managed_versions = {
        name: pom_property(name) for name in ("quarkus.platform.version", "mcp.sdk.version")
    }


    # Toolchain / NXA3 baseline
    wrapper = text(".mvn/wrapper/maven-wrapper.properties")
    if "apache-maven-3.10.3-bin.zip" not in wrapper:
        raise SystemExit("wrapper contract drift: expected Maven 3.10.3")

    for path in (
        "README.md",
        "docs/developer/README.md",
        "docs/developer/release-and-recovery.md",
        "docs/developer/ci-and-supply-chain.md",
    ):
        require(path, "Maven 3.10.3")

    # Core must own a standard Maven layout; the historical root src tree must not return.
    if (root / "src").exists():
        raise SystemExit("core layout drift: repository-root src/ must not exist")
    for path in (
        "core/src/main/java/com/nexus/application/NexusApplication.java",
        "core/src/main/resources/db/migration/V005__enforce_symbol_range_constraints.sql",
        "core/src/main/resources/db/migration/V006__invalidate_unredacted_lexical_indexes.sql",
        "core/src/main/resources/db/migration/V007__invalidate_legacy_repository_paths.sql",
        "core/src/main/resources/db/migration/V008__indexed_substring_search.sql",
        "core/src/main/resources/db/migration/V009__invalidate_quoted_secret_indexes.sql",
        "core/src/main/resources/db/migration/V010__invalidate_scalar_secret_indexes.sql",
        "core/src/main/resources/db/migration/V011__invalidate_secret_format_indexes.sql",
        "core/src/main/resources/db/migration/V018__invalidate_sk_token_bound_indexes.sql",
        "core/src/main/resources/db/migration/V019__invalidate_token_context_bound_indexes.sql",
        "core/src/main/resources/db/migration/V020__invalidate_composite_name_indexes.sql",
        "core/src/main/resources/db/migration/V021__invalidate_private_key_marker_indexes.sql",
        "core/src/main/resources/db/migration/V022__invalidate_end_begin_same_line_indexes.sql",
        "core/src/main/resources/db/migration/V023__invalidate_assignment_form_indexes.sql", "core/src/main/resources/db/migration/V024__index_symbols_by_lower_name.sql",
        "core/src/main/resources/db/migration/V025__invalidate_concatenation_and_call_form_indexes.sql",
        "core/src/main/resources/db/migration/V026__invalidate_lexical_analysis_indexes.sql",
        "core/src/main/resources/db/migration/V027__invalidate_configuration_format_indexes.sql",
        "core/src/main/resources/db/migration/V028__invalidate_redacted_value_form_indexes.sql",
        "core/src/test/java/com/nexus/application/NexusApplicationSemanticConfigurationTest.java",
    ):
        if not (root / path).is_file():
            raise SystemExit(f"core layout drift: missing {path}")
    core_pom = text("core/pom.xml")
    for stale in ("<sourceDirectory>", "<testSourceDirectory>", "../src/main", "../src/test"):
        if stale in core_pom:
            raise SystemExit(f"core layout drift: core/pom.xml still contains {stale!r}")

    migrations = sorted((root / "core/src/main/resources/db/migration").glob("V*.sql"))
    if not migrations or migrations[-1].name != "V028__invalidate_redacted_value_form_indexes.sql":
        raise SystemExit(f"schema contract drift: latest migration is {migrations[-1].name if migrations else 'none'}")
    require("docs/developer/release-and-recovery.md", "V005__enforce_symbol_range_constraints.sql")
    require("docs/developer/release-and-recovery.md", "V006__invalidate_unredacted_lexical_indexes.sql")
    require("docs/developer/release-and-recovery.md", "V007__invalidate_legacy_repository_paths.sql")
    require("docs/developer/release-and-recovery.md", "V008__indexed_substring_search.sql")
    for path in (
        "README.md",
        "docs/architecture/overview.md",
        "docs/developer/release-and-recovery.md",
        "docs/developer/ci-and-supply-chain.md",
        "docs/developer/architecture-implementation.md",
        "docs/architecture/arc42/08-concepts-transverses.md",
    ):
        require(path, "start_line >= 1")
        require(path, "end_line >= start_line")

    release_doc = "docs/developer/immutable-release-publishing.md"
    require(release_doc, "image exacte déjà qualifiée")
    require(release_doc, "reprise idempotente")
    for stale in (
        "L'image est reconstruite à partir du commit qualifié",
        "build de l'image de publication exacte",
        "Si un tag immuable existe déjà, une nouvelle exécution échoue",
    ):
        forbid(release_doc, stale)

    release_workflow = text(".github/workflows/release.yml")
    if "- 'v*.*.*'" not in release_workflow:
        raise SystemExit("release trigger contract drift: expected v*.*.* tag trigger")
    if "docker build " in release_workflow or "docker buildx build " in release_workflow:
        raise SystemExit("release contract drift: release.yml must not rebuild the qualified image")

    codeql = text(".github/workflows/codeql.yml")
    for needle in ("github.event.pull_request.head.sha", "Assert exact-head contract"):
        if needle not in codeql:
            raise SystemExit(f"CodeQL exact-head contract drift: missing {needle!r}")

    dependabot = text(".github/dependabot.yml")
    if dependabot.count("target-branch: main") < 3:
        raise SystemExit("Dependabot contract drift: every managed ecosystem must target main")

    require("docs/developer/ci-and-supply-chain.md", "`main` est la seule branche d'intégration")
    require("docs/developer/branch-governance.md", "force pushes")
    require("docs/developer/native-context-discovery-limits.md", "NativeContextDiscoveryBudgetBenchmarkTest")

    for path, properties in (
        ("docs/developer/README.md", ("quarkus.platform.version", "mcp.sdk.version")),
        ("docs/developer/architecture-implementation.md", ("quarkus.platform.version", "mcp.sdk.version")),
        ("docs/developer/rest-api.md", ("quarkus.platform.version",)),
        ("docs/developer/mcp.md", ("mcp.sdk.version",)),
    ):
        for name in properties:
            require(path, name)

    version_literal = re.compile(
        r"\b(?:Quarkus|MCP SDK|SDK MCP|MCP Java)(?:\s+(?:est\s+)?en)?[\s:`(]+v?\d+\.\d+(?:\.\d+)*",
        re.IGNORECASE,
    )
    version_docs = [
        "docs/developer/README.md",
        "docs/developer/architecture-implementation.md",
        "docs/developer/rest-api.md",
        "docs/developer/mcp.md",
        "docs/architecture/overview.md",
        *sorted(
            path.relative_to(root).as_posix()
            for path in (root / "docs/architecture/arc42").glob("*.md")
        ),
    ]
    for path in version_docs:
        content = text(path)
        match = version_literal.search(content)
        if match:
            raise SystemExit(
                f"version contract drift: {path} copies a dependency version ({match.group(0)!r}); "
                "name the pom.xml property instead"
            )
        for name, value in managed_versions.items():
            if re.search(rf"(?<![\w.]){re.escape(value)}(?!\w|\.\w)", content):
                raise SystemExit(
                    f"version contract drift: {path} copies {name} value {value!r}; "
                    "name the pom.xml property instead"
                )

    require("docs/developer/rest-api.md", "quarkus.http.insecure-requests")
    require("docs/developer/rest-api.md", "trusted-proxies")
    require("docs/developer/mcp.md", "100 projets uniques")

    for path in (
        "docs/architecture/overview.md",
        "docs/developer/architecture-implementation.md",
        "docs/developer/context-building.md",
        "docs/developer/large-scale-search.md",
        "docs/developer/mcp.md",
        "docs/developer/rest-api.md",
    ):
        require(path, "100 projets uniques")

    for path in (
        "docs/architecture/overview.md",
        "docs/developer/architecture-implementation.md",
        "docs/developer/context-building.md",
        "docs/developer/native-context-sources.md",
        "docs/developer/ai-skills-registry.md",
    ):
        require(path, "ContextDiscoveryBudget")

    require("docs/developer/git-context.md", "BoundedOutput")
    require("docs/developer/git-context.md", "6 000 caractères")

    # NXA4: management listener must remain separate and loopback-only by default.
    app_props = "adapters/rest-quarkus/src/main/resources/application.properties"
    for needle in (
        "quarkus.management.enabled=true",
        "quarkus.management.host=127.0.0.1",
        "quarkus.management.port=9000",
    ):
        require(app_props, needle)
    for path in (
        "README.md",
        "docs/architecture/overview.md",
        "docs/architecture/arc42/06-vue-execution.md",
        "docs/architecture/arc42/07-vue-deploiement.md",
        "docs/architecture/arc42/08-concepts-transverses.md",
        "docs/architecture/arc42/10-exigences-qualite.md",
        "docs/developer/current-limitations.md",
        "docs/developer/release-and-recovery.md",
        "docs/developer/rest-api.md",
    ):
        require(path, "127.0.0.1:9000")
    require("docs/developer/rest-api.md", "ne sont pas servis par le listener applicatif")

    # NXA4: remote Ollama transport and secret redaction.
    semantic_cfg = "core/src/main/java/com/nexus/search/semantic/SemanticSearchConfiguration.java"
    require(semantic_cfg, "NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA")
    for path in (
        "README.md",
        "docs/architecture/overview.md",
        "docs/architecture/arc42/06-vue-execution.md",
        "docs/architecture/arc42/07-vue-deploiement.md",
        "docs/architecture/arc42/08-concepts-transverses.md",
        "docs/architecture/arc42/10-exigences-qualite.md",
        "docs/developer/current-limitations.md",
        "docs/developer/release-and-recovery.md",
        "docs/developer/rest-api.md",
        "docs/developer/semantic-search.md",
    ):
        require(path, "NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA")

    require("core/src/main/java/com/nexus/security/redaction/SensitiveContentRedactor.java", "[REDACTED]")

    # AUD-SEC-01/02/20/25/26/27: redaction policy v15, V011, V018 to V023, V025, V027 and V028 invalidation, per-file exclusion.
    require("core/src/main/java/com/nexus/security/redaction/SensitiveContentRedactor.java", '"secret-redaction-v15"')
    require("docs/developer/secret-redaction.md", "secret-redaction-v15")
    require("docs/developer/secret-redaction.md", "INDEX_REDACTION_LIMIT")
    require("docs/developer/secret-redaction.md", "SecretRedactionProbeTest")
    require("docs/developer/release-and-recovery.md", "V011__invalidate_secret_format_indexes.sql")
    require("docs/developer/release-and-recovery.md", "V012__index_symbol_relations_by_file.sql")
    require("docs/developer/release-and-recovery.md", "V013__drop_redundant_prefix_indexes.sql")
    require("docs/developer/release-and-recovery.md", "V014__index_staged_analyses.sql")
    require("docs/developer/release-and-recovery.md", "V015__index_symbols_by_file_for_fuzzy_search.sql")
    require("docs/developer/release-and-recovery.md", "V016__index_staged_files_by_project.sql")
    require("docs/developer/release-and-recovery.md", "V017__index_symbols_for_dominant_project_fuzzy_search.sql")
    require("docs/developer/release-and-recovery.md", "V018__invalidate_sk_token_bound_indexes.sql")
    require("docs/developer/release-and-recovery.md", "V019__invalidate_token_context_bound_indexes.sql")
    require("docs/developer/release-and-recovery.md", "V020__invalidate_composite_name_indexes.sql")
    require("docs/developer/release-and-recovery.md", "V021__invalidate_private_key_marker_indexes.sql")
    require("docs/developer/release-and-recovery.md", "V022__invalidate_end_begin_same_line_indexes.sql")
    require("docs/developer/release-and-recovery.md", "V023__invalidate_assignment_form_indexes.sql")
    require("docs/developer/release-and-recovery.md", "V025__invalidate_concatenation_and_call_form_indexes.sql")
    require("docs/developer/release-and-recovery.md", "V026__invalidate_lexical_analysis_indexes.sql")
    require("docs/developer/release-and-recovery.md", "V027__invalidate_configuration_format_indexes.sql")
    require("docs/developer/release-and-recovery.md", "V028__invalidate_redacted_value_form_indexes.sql")
    require("docs/developer/current-limitations.md", "INDEX_REDACTION_LIMIT")

    # NXA4 + audit follow-up: lexical content is redacted before Lucene tokenization.
    lucene = "core/src/main/java/com/nexus/search/lucene/LuceneSearchIndex.java"
    require(lucene, "source.safeContent()"); require("core/src/main/java/com/nexus/index/SearchDocument.java", "SensitiveContentRedactor.redact(content)")
    require("docs/developer/release-and-recovery.md", "anciens segments Lucene")

    # NXA4: external work/JDT framing bounds.
    external_runner = "core/src/main/java/com/nexus/index/service/ExternalTaskRunner.java"
    require(external_runner, "MAX_CONCURRENT_TASKS = 8")
    require(external_runner, "Circuit-breaker ouvert")
    require("docs/developer/release-and-recovery.md", "ExternalTaskRunner.status()")
    for path in (
        "docs/architecture/arc42/06-vue-execution.md",
        "docs/architecture/arc42/10-exigences-qualite.md",
        "docs/architecture/quality/scenarios.md",
        "docs/developer/jdt-language-server.md",
    ):
        require(path, "8 tâches externes")

    jdt_reader = "core/src/main/java/com/nexus/index/jdt/JdtJsonRpcFrameReader.java"
    for needle in (
        "MAX_MESSAGE_BYTES = 16 * 1024 * 1024",
        "MAX_HEADER_BYTES = 64 * 1024",
        "MAX_HEADER_LINE_BYTES = 8 * 1024",
        "MAX_PENDING_MESSAGES = 256",
    ):
        require(jdt_reader, needle)
    for path in (
        "docs/architecture/overview.md",
        "docs/architecture/arc42/06-vue-execution.md",
        "docs/architecture/arc42/08-concepts-transverses.md",
        "docs/architecture/quality/scenarios.md",
        "docs/developer/code-intelligence.md",
        "docs/developer/current-limitations.md",
        "docs/developer/jdt-language-server.md",
    ):
        require(path, "256")

    # JDT LS installer must trust the repository-pinned anchor, not a same-origin checksum.
    install_jdt = text("scripts/install-jdtls.ps1")
    for needle in ("config\\tool-integrity.properties", "Get-PinnedHash", "Verification contre l'ancre SHA-256 versionnee"):
        if needle not in install_jdt:
            raise SystemExit(f"JDT LS integrity contract drift: missing {needle!r}")
    require("docs/developer/jdt-language-server.md", "ancre versionnée dans le repository")
    forbid("docs/developer/jdt-language-server.md", "télécharge le checksum SHA-256 publié")

    # NXA4: Lucene high-cardinality query cap.
    require(lucene, "MAX_ANALYZED_QUERY_TERMS = 128")
    for path in (
        "README.md",
        "docs/architecture/overview.md",
        "docs/architecture/arc42/06-vue-execution.md",
        "docs/architecture/arc42/08-concepts-transverses.md",
        "docs/architecture/arc42/10-exigences-qualite.md",
        "docs/architecture/quality/scenarios.md",
        "docs/developer/code-intelligence.md",
        "docs/developer/current-limitations.md",
        "docs/developer/large-scale-search.md",
    ):
        require(path, "128 termes")

    # NXA4: persistent storage permissions.
    private_storage = "core/src/main/java/com/nexus/security/PrivateStoragePolicy.java"
    require(private_storage, 'PosixFilePermissions.fromString("rwx------")')
    require(private_storage, 'PosixFilePermissions.fromString("rw-------")')
    require(private_storage, "AclFileAttributeView")
    for path in (
        "README.md",
        "docs/architecture/overview.md",
        "docs/architecture/arc42/07-vue-deploiement.md",
        "docs/developer/current-limitations.md",
        "docs/developer/release-and-recovery.md",
    ):
        require(path, "0700")
        require(path, "0600")

    # NXA4: unsupported constraints must fail explicitly.
    context_request = "core/src/main/java/com/nexus/context/ContextRequest.java"
    require(context_request, "Les contraintes ne sont pas encore prises en charge")
    forbid(context_request, "constraints are not supported yet")
    for path in (
        "docs/architecture/overview.md",
        "docs/architecture/arc42/05-vue-blocs.md",
        "docs/architecture/arc42/06-vue-execution.md",
        "docs/architecture/arc42/10-exigences-qualite.md",
        "docs/developer/context-building.md",
        "docs/developer/rest-api.md",
    ):
        require(path, "constraints")

    # Provider names and schema migration checksum naming in the current block view.
    require("docs/architecture/arc42/05-vue-blocs.md", "javaparser|jdtls|scip|minos")
    require("docs/architecture/arc42/05-vue-blocs.md", "script_sha256")
    for stale in ("java_parser|jdt|scip|minos", "string checksum"):
        forbid("docs/architecture/arc42/05-vue-blocs.md", stale)

    # Known stale statements that survived the first NXA3 documentation pass.
    forbid("docs/developer/code-intelligence.md", "planifié en Itération 19")
    forbid("docs/developer/code-intelligence.md", "chargent encore des ensembles projet-wide")
    forbid("docs/architecture/arc42/06-vue-execution.md", "continuer sans résultats JDT")
    forbid("docs/architecture/arc42/06-vue-execution.md", "indexation réussie sans intelligence profonde")

    # Import graph neighbourhood (BE-0087): projected on demand, bounded, never cached.
    require("docs/developer/search-ranking.md", "GraphNeighborhoodProjection.MAX_NEIGHBOR_EDGES")
    require("docs/developer/search-ranking.md", "IndexRepository.findGraphNeighbors")
    for stale in ("ProjectGraph cache", "ProjectGraphBuilder", "Graphe dérivé par génération"):
        forbid("docs/developer/search-ranking.md", stale)

    current_docs = (
        "README.md",
        "docs/project/governance/ROADMAP.md",
        "docs/architecture/overview.md",
        "docs/architecture/README.md",
        "docs/architecture/arc42/05-vue-blocs.md",
        "docs/architecture/arc42/06-vue-execution.md",
        "docs/architecture/arc42/07-vue-deploiement.md",
        "docs/architecture/arc42/08-concepts-transverses.md",
        "docs/architecture/arc42/10-exigences-qualite.md",
        "docs/architecture/arc42/11-risques-dette.md",
        "docs/architecture/quality/scenarios.md",
        "docs/architecture/risks/register.md",
        "docs/developer/README.md",
        "docs/developer/architecture-implementation.md",
        "docs/developer/ci-and-supply-chain.md",
        "docs/developer/release-and-recovery.md",
        "docs/developer/rest-api.md",
        "docs/developer/mcp.md",
        "docs/developer/context-building.md",
        "docs/developer/large-scale-search.md",
        "docs/developer/git-context.md",
        "docs/developer/ai-skills-registry.md",
        "docs/developer/native-context-sources.md",
        "docs/developer/code-intelligence.md",
        "docs/developer/jdt-language-server.md",
        "docs/developer/current-limitations.md",
        "docs/developer/reproduce-and-debug.md",
    )
    # Development version of the first releases (AUD-QUA-27): no current document nor
    # active script names it. The durable pages refer to this constant by name.
    STALE_DEV_VERSION = "0.1.0-SNAPSHOT"
    for path in current_docs:
        for stale in (
            "PR #49",
            "PR #61",
            "courant sur `main`",
            "Quarkus 3.33",
            "MCP SDK     2.0.0",
            "après la campagne NXA3.",
            STALE_DEV_VERSION,
        ):
            forbid(path, stale)


    # Scale benchmark: the pull_request trigger has no paths filter, so the required
    # "Hermetic scale benchmark" check exists on every PR. The detection step's
    # WATCHED_PATHS block is the single list of watched paths; the main push
    # caller must watch exactly that list.
    def trigger_paths(source: str, event: str) -> list[str] | None:
        paths: list[str] | None = None
        in_on = in_event = in_paths = False
        for raw in source.splitlines():
            line = raw.rstrip()
            stripped = line.strip()
            if not stripped or stripped.startswith("#"):
                continue
            indent = len(line) - len(line.lstrip(" "))
            if indent == 0:
                in_on = stripped == "on:"
                in_event = in_paths = False
            elif in_on and indent == 2:
                in_event = stripped == f"{event}:"
                in_paths = False
                if in_event and paths is None:
                    paths = []
            elif in_event and indent == 4:
                in_paths = stripped == "paths:"
            elif in_paths and indent == 6 and stripped.startswith("- "):
                paths.append(stripped[2:].strip().strip("'\""))
        return paths


    def watched_paths(source: str) -> list[str]:
        paths: list[str] = []
        block_indent = None
        lines = source.splitlines()
        for index, raw in enumerate(lines):
            if raw.strip() == "WATCHED_PATHS: |":
                for item in lines[index + 1:]:
                    if not item.strip():
                        break
                    indent = len(item) - len(item.lstrip(" "))
                    if block_indent is None:
                        block_indent = indent
                    if indent != block_indent or block_indent <= len(raw) - len(raw.lstrip(" ")):
                        break
                    paths.append(item.strip())
                break
        return paths


    def check_scale_benchmark_paths(reusable: str, caller: str) -> None:
        pull_request = trigger_paths(reusable, "pull_request")
        if pull_request is None:
            raise SystemExit("scale benchmark contract drift: pull_request trigger not found")
        if pull_request:
            raise SystemExit("scale benchmark contract drift: pull_request trigger must not filter paths")
        watched = watched_paths(reusable)
        push = trigger_paths(caller, "push") or []
        if not watched or not push:
            raise SystemExit("scale benchmark contract drift: watched paths or push paths not found")
        for name, values in (("WATCHED_PATHS", watched), ("push", push)):
            if len(values) != len(set(values)):
                raise SystemExit(f"scale benchmark contract drift: duplicate {name} paths")
        missing = sorted(set(watched) - set(push))
        extra = sorted(set(push) - set(watched))
        if missing or extra:
            raise SystemExit(
                "scale benchmark contract drift: main push paths differ from WATCHED_PATHS"
                f" (missing={missing}, extra={extra})"
            )


    scale_caller_path = ".github/workflows/main-push-scale-benchmark.yml"
    scale_reusable = text(".github/workflows/scale-benchmark.yml")
    scale_caller = text(scale_caller_path)
    check_scale_benchmark_paths(scale_reusable, scale_caller)
    if scale_caller_path not in watched_paths(scale_reusable):
        raise SystemExit("scale benchmark contract drift: WATCHED_PATHS must include the main push caller")
    if f"'{scale_caller_path}'" not in scale_caller.split("pull_request:", 1)[-1]:
        raise SystemExit("scale benchmark contract drift: caller must run on its own pull_request changes")
    if "    name: Hermetic scale benchmark\n" not in scale_reusable:
        raise SystemExit("scale benchmark contract drift: required check name 'Hermetic scale benchmark' changed")
    # github.workflow names the caller under workflow_call: the wrapper and the
    # direct pull_request run must never share (and cancel) a concurrency group.
    if "  group: ${{ github.workflow }}-" not in scale_reusable:
        raise SystemExit("scale benchmark contract drift: concurrency group must start with github.workflow")
    drifted_caller = scale_caller.replace("      - 'config/scale-benchmark-protocol'\n", "", 1)
    drifted_watched = scale_reusable.replace(
        "            config/scale-benchmark-protocol\n",
        "            config/scale-benchmark-protocol\n            config/drift-fixture\n",
        1,
    )
    drifted_trigger = scale_reusable.replace(
        "      - main\n  workflow_dispatch:", "      - main\n    paths:\n      - 'core/**'\n  workflow_dispatch:", 1
    )
    for label, reusable, caller in (
        ("push", scale_reusable, drifted_caller),
        ("WATCHED_PATHS", drifted_watched, scale_caller),
        ("pull_request paths", drifted_trigger, scale_caller),
    ):
        if (reusable, caller) == (scale_reusable, scale_caller):
            raise SystemExit(f"scale benchmark contract self-test: {label} fixture not found")
        try:
            check_scale_benchmark_paths(reusable, caller)
        except SystemExit:
            pass
        else:
            raise SystemExit(f"scale benchmark contract self-test: {label} drift was not detected")
    require("docs/developer/scale-regression-benchmark.md", "conclut en succès sans mesurer")

    # SECURITY.md keeps the alert handling procedure, including test fixtures of the redaction policy.
    for needle in (
        "## Traitement des alertes de sécurité",
        "### Délai de prise en charge",
        "### Alertes Dependabot",
        "### Alertes de secret scanning",
        "`used_in_tests`",
        "core/src/test/java/com/nexus/security/redaction/SensitiveContentRedactorTest.java",
    ):
        require("SECURITY.md", needle)
    # The threat model of instruction injection by an indexed repository is written, with its marking.
    for path in ("SECURITY.md", "docs/developer/current-limitations.md"):
        for needle in (
            "## Modèle de menace : injection d'instructions par un dépôt indexé",
            "`trust` = `untrusted`",
            "SEC-0094",
            "`vendor/`",
        ):
            require(path, needle)
    require("SECURITY.md", "**Conduite attendue de l'agent**")
    if not (root / "core/src/test/java/com/nexus/security/redaction/SensitiveContentRedactorTest.java").is_file():
        raise SystemExit("security contract drift: redaction fixture path cited by SECURITY.md is missing")

    # --- Sprint 10 : repository governance (AUD-DEP-16, AUD-DEP-17) ---
    # The merge-commit-only policy is documented with the GitHub settings that enforce it.
    for needle in (
        "## Méthode d'intégration : merge commit uniquement",
        'allowed_merge_methods = ["merge"]',
        "allow_squash_merge = false",
        "allow_rebase_merge = false",
        "rulesets/20503835",
        ".github/CODEOWNERS",
    ):
        require("docs/developer/branch-governance.md", needle)
    for needle in ('allowed_merge_methods = ["merge"]', "jamais squash/rebase", ".github/CODEOWNERS", "SECURITY.md"):
        require(".claude/skills/nexus-pr-workflow/SKILL.md", needle)

    # SECURITY.md opens a private reporting channel, with supported versions and a response delay.
    for needle in (
        "## Signaler une vulnérabilité",
        "security/advisories/new",
        "pas d'issue publique",
        "### Délai de réponse",
        "## Versions prises en charge",
    ):
        require("SECURITY.md", needle)

    # CODEOWNERS declares an owner for every sensitive path (design D6).
    codeowners = {}
    for line in text(".github/CODEOWNERS").splitlines():
        fields = line.split("#", 1)[0].split()
        if len(fields) >= 2:
            codeowners[fields[0]] = fields[1:]
    for pattern in (
        "/.github/workflows/",
        "/scripts/release/",
        "/config/tool-integrity.properties",
        "/mvnw",
        "/mvnw.cmd",
        "/.mvn/",
        "/packaging/",
    ):
        owners = codeowners.get(pattern, [])
        if not owners or not all(owner.startswith("@") for owner in owners):
            raise SystemExit(f"CODEOWNERS contract drift: {pattern} must have a declared owner")

    # Active PowerShell scripts call Maven only through scripts/lib/NexusScript.psm1 (AUD-QUA-05).


    SHARED_SCRIPT_FUNCTION = re.compile(
        r"^\s*function\s+(Invoke-Maven|Resolve-AbsolutePath|Invoke-NexusJson|Select-MavenCommand)\b",
        re.IGNORECASE,
    )
    MAVEN_TOKEN = r"(?:\.\.?[\\/])?(?:[\w${}:.\\/-]*[\\/])?mvnw?(?:\.cmd)?"
    DIRECT_MAVEN_CALL = (
        re.compile(r"&\s*['\"]?" + MAVEN_TOKEN + r"['\"]?(?:\s|$)", re.IGNORECASE),
        re.compile(r"^\s*" + MAVEN_TOKEN + r"\s", re.IGNORECASE),
        # Command position (AUD-QUA-26): after =, ;, {, (, | or a dot-sourcing '.'.
        # The '.' counts only alone between blanks, so '.\mvnw.cmd' quoted in a
        # sentence is not read as a dot followed by the wrapper.
        re.compile(r"(?:[=;{(|]|(?<!\S)\.(?=\s))\s*['\"]?" + MAVEN_TOKEN + r"['\"]?(?:\s|$)", re.IGNORECASE),
        re.compile(r"Get-Command\s+(?:-Name\s+)?['\"]?mvn", re.IGNORECASE),
        re.compile(r"Start-Process\b.*\bmvnw?(?:\.cmd)?\b", re.IGNORECASE),
        re.compile(r"Join-Path\b.*['\"\s\\/](?:\.\.[\\/])*mvnw?(?:\.cmd)?(?:['\")\s]|$)", re.IGNORECASE),
        # Indirection (AUD-QUA-21, AUD-QUA-26): a variable holding exactly a Maven
        # command name, cmd /c or /k (options and $env:ComSpec included), pwsh or
        # powershell -c/-Command, and Invoke-Expression/iex of a string that names
        # Maven. A message that quotes the wrapper inside a sentence is not a
        # whole-string literal; a message naming both cmd /c and mvn is flagged and
        # belongs in MAVEN_CALL_EXCEPTIONS.
        re.compile(r"\$\{?[\w:]+\}?\s*=\s*(['\"])" + MAVEN_TOKEN + r"\1", re.IGNORECASE),
        re.compile(
            r"(?:\bcmd(?:\.exe)?['\"]?|\$env:ComSpec)(?:\s+/\w+)*\s+/[ck]\b.*\bmvnw?(?:\.cmd)?\b", re.IGNORECASE
        ),
        re.compile(r"\b(?:pwsh|powershell)(?:\.exe)?\b.*\s-c(?:ommand)?\b.*\bmvnw?(?:\.cmd)?\b", re.IGNORECASE),
        re.compile(r"(?:\bInvoke-Expression\b|(?<![\w-])iex\b).*\bmvnw?(?:\.cmd)?\b", re.IGNORECASE),
    )
    # Explicit exceptions: (script path, exact trimmed line). Each entry must still
    # match a line of its script, so a stale exception fails the contract.
    MAVEN_CALL_EXCEPTIONS: set[tuple[str, str]] = set()


    def powershell_maven_violations(relative: str, source: str) -> list[str]:
        violations = []
        for number, line in enumerate(source.splitlines(), 1):
            code = line.split("#", 1)[0] if line.lstrip().startswith("#") else line
            if not code.strip():
                continue
            if SHARED_SCRIPT_FUNCTION.search(code):
                violations.append(f"{relative}:{number}: redefines a NexusScript.psm1 function")
            if (relative, code.strip()) in MAVEN_CALL_EXCEPTIONS:
                continue
            if any(pattern.search(code) for pattern in DIRECT_MAVEN_CALL):
                violations.append(f"{relative}:{number}: calls Maven directly instead of Invoke-Maven")
        return violations


    def active_powershell_scripts() -> list[Path]:
        scripts_root = root / "scripts"
        excluded = (scripts_root / "lib", scripts_root / "archive")
        return sorted(
            path
            for pattern in ("*.ps1", "*.psm1")
            for path in scripts_root.rglob(pattern)
            if not any(parent in excluded for parent in path.parents)
        )


    maven_violations = []
    for script in active_powershell_scripts():
        maven_violations.extend(
            powershell_maven_violations(script.relative_to(root).as_posix(), script.read_text(encoding="utf-8"))
        )
    if maven_violations:
        raise SystemExit("powershell maven contract drift:\n" + "\n".join(maven_violations))
    # No active script, shared module included, names an artefact of the development version.
    def names_stale_version(source: str) -> bool:
        return STALE_DEV_VERSION in source


    if not names_stale_version("$jar = Join-Path $root 'target/nexus-context-engine-" + STALE_DEV_VERSION + "-cli.jar'\n"):
        raise SystemExit("stale version contract self-test: an artefact of the development version was not detected")
    if names_stale_version("java -jar .\\target\\nexus-context-engine-<version>-cli.jar --version\n"):
        raise SystemExit("stale version contract self-test: an artefact named by <version> was rejected")
    for script in [*active_powershell_scripts(), *sorted((root / "scripts" / "lib").glob("*.psm1"))]:
        if names_stale_version(script.read_text(encoding="utf-8")):
            raise SystemExit(
                f"powershell script contract drift: {script.relative_to(root).as_posix()} still contains {STALE_DEV_VERSION!r}"
            )
    for excepted_script, excepted_line in sorted(MAVEN_CALL_EXCEPTIONS):
        lines = [line.strip() for line in text(excepted_script).splitlines()]
        if excepted_line not in lines:
            raise SystemExit(f"powershell maven contract drift: stale exception {excepted_script}: {excepted_line}")
    for label, fixture in (
        ("installed mvn call", "Push-Location $root\n& mvn @arguments\n"),
        ("installed mvn.cmd call", "    & mvn.cmd -q package\n"),
        ("direct wrapper call", "    & .\\mvnw.cmd -B test\n"),
        ("quoted wrapper call", "    & '.\\mvnw.cmd' @mavenArgs\n"),
        ("bare command", "mvn clean install\n"),
        ("wrapper path variable", "$w = (Resolve-Path (Join-Path $PSScriptRoot '..\\mvnw.cmd')).Path\n"),
        ("installed lookup", "$m = Get-Command mvn -ErrorAction SilentlyContinue\n"),
        ("local Invoke-Maven", "function Invoke-Maven {\n}\n"),
        ("local Resolve-AbsolutePath", "function Resolve-AbsolutePath {\n}\n"),
        ("command in a variable", '$m = "mvn"; & $m clean install\n'),
        ("wrapper in a variable", "    $wrapper = '.\\mvnw.cmd'\n"),
        ("cmd /c", "cmd /c mvn clean install\n"),
        ("cmd /d /c", "cmd /d /c mvn verify\n"),
        ("ComSpec", "& $env:ComSpec /c mvn verify\n"),
        ("braced root in a variable", '$m = "${root}/mvnw"\n'),
        ("braced variable name", "${m} = 'mvn'\n"),
        ("unquoted Join-Path", "$m = Join-Path $root mvnw.cmd\n"),
        ("cmd.exe /c", "& cmd.exe /c \"mvnw.cmd -B verify\"\n"),
        ("Invoke-Expression", 'Invoke-Expression "mvn clean install"\n'),
        ("iex", "iex \"$PSScriptRoot\\..\\mvnw.cmd test\"\n"),
        ("assignment", "$output = mvn clean install 2>&1\n"),
        ("semicolon", "Push-Location $root; mvn clean install\n"),
        ("block", "if ($full) { mvn clean install }\n"),
        ("dot-source", ". mvn clean install\n"),
        ("cmd /k", "cmd /k mvn clean install\n"),
        ("pwsh -Command", 'pwsh -Command "mvn clean install"\n'),
        ("powershell -c", "powershell.exe -NoProfile -c 'mvnw.cmd -B verify'\n"),
        ("subexpression", "Write-Output $(mvn -v)\n"),
        ("pipeline", "Get-Content x | mvn -f -\n"),
    ):
        if not powershell_maven_violations(f"fixture/{label}.ps1", fixture):
            raise SystemExit(f"powershell maven contract self-test: {label} was not detected")
    for label, fixture in (
        ("module call", "Invoke-Maven -Arguments @('-q', 'package')\n"),
        ("comment", "# & mvn clean install\n"),
        ("message", 'Write-Error "Lancez d\'abord : .\\\\mvnw.cmd clean package"\n'),
        ("message in a variable", '$hint = "Lancez d\'abord : .\\\\mvnw.cmd clean package"\n'),
        ("test fixture name", "Write-FakeMaven -Directory $root -BaseName 'mvnw' -VersionExitCode 0\n"),
    ):
        if powershell_maven_violations(f"fixture/{label}.ps1", fixture):
            raise SystemExit(f"powershell maven contract self-test: {label} was rejected")
    require(
        "scripts/lib/NexusScript.psm1",
        "Export-ModuleMember -Function Invoke-Maven, Resolve-AbsolutePath, Invoke-NexusJson, Measure-Quality, Get-JavaVersionText, Get-JavaMajorVersion, Remove-NexusBuildOutput, Get-NexusToolIntegrityValue, Get-JavaRuntimeVersion, Assert-NexusBundledJava",
    )
    require("scripts/lib/NexusScript.psm1", "exige le Maven Wrapper verifie")
    require(".github/workflows/ci.yml", "scripts/tests/Test-NexusScript.ps1")
    for retired in range(9, 18):
        if retired == 15:
            continue
        if (root / f"scripts/validate-iteration-{retired}.ps1").exists():
            raise SystemExit(f"script archive drift: scripts/validate-iteration-{retired}.ps1 must live in scripts/archive/")
    require("scripts/archive/README.md", "non maintenus")
    require("docs/developer/ci-and-supply-chain.md", "Les seuls points d'entrée de validation sont `scripts/validate-phase-6.ps1`")

    # The architecture views follow the publication order and the loopback token rule.
    current_errors = [
        *execution_view_errors(text(EXECUTION_VIEW)),
        *context_view_errors(text(CONTEXT_VIEW)),
        *copied_value_errors(root),
        *developer_index_errors(root),
        *variable_page_errors(root),
        *main_notice_errors(root),
        *release_notes_errors(root),
    ]
    if current_errors:
        raise SystemExit("current documentation contract drift:\n" + "\n".join(current_errors))

    print("operational-documentation-contracts=PASS")
    return 0


EXECUTION_VIEW = "docs/architecture/arc42/06-vue-execution.md"
CONTEXT_VIEW = "docs/architecture/arc42/03-contexte-perimetre.md"
DERIVED_COMMIT = re.compile(r"^\s*Index->>Lucene:.*\bcommit\b", re.MULTILINE)
CANONICAL_PUBLICATION = re.compile(r"^\s*Index->>SQLite:.*\bpublication canonique\b", re.MULTILINE)
OPTIONAL_TOKEN = re.compile(r"token[^|\n.;]*(?:optionnel|facultatif)|(?:optionnel|facultatif)[^|\n.;]*token", re.IGNORECASE)


def execution_view_errors(source: str) -> list[str]:
    """`ProjectIndexingService` commits the derived indexes, then publishes the canonical generation."""
    derived, canonical = DERIVED_COMMIT.search(source), CANONICAL_PUBLICATION.search(source)
    if derived and canonical and derived.start() < canonical.start():
        return []
    return [f"{EXECUTION_VIEW} must show the Lucene commit before the canonical SQLite publication"]


def context_view_errors(source: str) -> list[str]:
    """`NexusRestExposureGuard` requires a token on loopback, unless NEXUS_REST_TRUST_LOCAL=true."""
    rest = next((line for line in source.splitlines() if line.startswith("| REST API |")), "")
    errors = []
    if OPTIONAL_TOKEN.search(source):
        errors.append(f"{CONTEXT_VIEW} presents the REST token as optional")
    if "loopback" not in rest or "NEXUS_REST_TRUST_LOCAL=true" not in rest:
        errors.append(f"{CONTEXT_VIEW} must say that REST requires a token on loopback, unless NEXUS_REST_TRUST_LOCAL=true")
    return errors


# `\s` also matches the no-break spaces of French typography.
COVERAGE_METRIC = re.compile(r"(\d+(?:[.,]\d+)?)\s?%\**\s(?:des\s|de\s)?(ligne|branche)s?\b")
COVERAGE_CLAIM = re.compile(r"seuil|minim|plancher|jacoco", re.IGNORECASE)
SENTENCE_END = re.compile(r"\.\s|\n(?=\s*(?:[-*|#>]|\d+\.\s|$))", re.MULTILINE)
# This page also gives the minimum of each module: only a sentence that names the common property is compared there.
COVERAGE_GATES = "docs/developer/adapter-coverage-gates.md"
COVERAGE_PROPERTY = "nexus.coverage."
COVERAGE_MINIMUM = {
    "ligne": re.compile(r"<nexus\.coverage\.line\.minimum>([0-9.]+)<"),
    "branche": re.compile(r"<nexus\.coverage\.branch\.minimum>([0-9.]+)<"),
}
OSV_WORKFLOW = ".github/workflows/osv-scanner.yml"
OSV_PIN = re.compile(r"uses: google/osv-scanner-action/\S+@[0-9a-f]{40} # v(\d+\.\d+\.\d+)")
# Only linking words may separate OSV from its version: "OSV scanne Quarkus v3.2.1" gives another version.
OSV_COPY = re.compile(
    r"\bosv(?:[-\s]scanner)?(?:-action)?\b"
    r"(?:[\s`*(:,@]|\b(?:est|sont|épinglée?s?|fixée?s?|utilisée?s?|en|à|au|sur|la|le|version|tag)\b)*"
    r"\bv(\d+\.\d+\.\d+)", re.IGNORECASE)
PROFILE_SOURCE = "core/src/main/java/com/nexus/search/semantic/SemanticIndexingService.java"
PROFILE_VERSION = re.compile(r"\bCONTENT_PROFILE_VERSION = (\d+);")
PROFILE_NUMBER = re.compile(r"content-v\d+")
# The three pages that may write a profile number, with the sentence that states the current one.
PROFILE_PAGES = {
    "docs/developer/semantic-search.md": re.compile(r"Le profil d'index sémantique est `content-v(\d+)`"),
    "docs/developer/secret-redaction.md": re.compile(r"^`SensitiveContentRedactor` \(.*profil sémantique `content-v(\d+)`", re.MULTILINE),
    "docs/developer/release-and-recovery.md": re.compile(r"Le profil de contenu sémantique courant est `content-v(\d+)`"),
}


def current_pages(root: Path) -> list[str]:
    """README and pages of user/, developer/ and architecture/, without the ADRs and the traceability matrix."""
    pages = [root / "README.md"]
    for space in ("user", "developer", "architecture"):
        pages.extend((root / "docs" / space).rglob("*.md"))
    names = sorted(page.relative_to(root).as_posix() for page in pages)
    return [name for name in names
            if not name.startswith("docs/architecture/adr/") and name != "docs/developer/openspec-traceability.md"]


def single_value(pattern: re.Pattern, source: str, name: str) -> str:
    """The one value that `pattern` finds in a source file: none, or two different ones, is a contract error."""
    values = set(pattern.findall(source))
    if len(values) != 1:
        raise SystemExit(f"{name}: expected one value for {pattern.pattern}, found {sorted(values)}")
    return values.pop()


def coverage_claims(page: str, source: str) -> list[tuple[str, str]]:
    """Percentages of lines or branches in a sentence that gives both, or that names a threshold."""
    claims = []
    for sentence in SENTENCE_END.split(source):
        if page == COVERAGE_GATES and COVERAGE_PROPERTY not in sentence:
            continue
        found = COVERAGE_METRIC.findall(sentence)
        if len({metric for _, metric in found}) == 2 or COVERAGE_CLAIM.search(sentence):
            claims += found
    return claims


def copied_value_errors(root: Path) -> list[str]:
    """Coverage thresholds, OSV version and semantic profile, read from their source and compared to every page."""
    def read(name: str) -> str:
        return (root / name).read_text(encoding="utf-8")

    pom = read("pom.xml")
    coverage = {name: round(float(single_value(COVERAGE_MINIMUM[name], pom, "pom.xml")) * 100) for name in COVERAGE_MINIMUM}
    osv = single_value(OSV_PIN, read(OSV_WORKFLOW), OSV_WORKFLOW)
    profile = single_value(PROFILE_VERSION, read(PROFILE_SOURCE), PROFILE_SOURCE)

    errors = []
    for page in current_pages(root):
        source = read(page)
        errors += [f"{page} gives {copied} % of {metric}s, the common minimum of pom.xml is {coverage[metric]} % "
                   f"(for the minimum of one module, link to {COVERAGE_GATES})"
                   for copied, metric in coverage_claims(page, source) if float(copied.replace(",", ".")) != coverage[metric]]
        errors += [f"{page} gives OSV v{copied}, {OSV_WORKFLOW} pins v{osv}"
                   for copied in OSV_COPY.findall(source) if copied != osv]
        if page not in PROFILE_PAGES:
            errors += [f"{page} copies {copied}: link to docs/developer/semantic-search.md instead"
                       for copied in sorted(set(PROFILE_NUMBER.findall(source)))]
    for page, current in PROFILE_PAGES.items():
        stated = current.findall(read(page))
        if not stated:
            errors.append(f"{page} must state the current semantic profile")
        errors += [f"{page} gives content-v{copied}, {PROFILE_SOURCE} gives content-v{profile}"
                   for copied in stated if copied != profile]
    return errors


DEVELOPER_INDEX = "docs/developer/README.md"
VARIABLE_PAGE = "docs/user/environment-variables.md"
VARIABLE_ROW = re.compile(r"^\| `(NEXUS_[A-Z0-9_]+)` \|")
NUMERIC_DEFAULT = re.compile(r"`(\d+(?:\.\d+)?)`")
# A number of its own, not a part of a model name, a version or an address.
BARE_NUMBER = re.compile(r"(?<![\w.:-])\d")
JAVA_LITERAL = re.compile(r"\d[\d_]*(?:\.\d+)?[LlDd]?")
JAVA_SECONDS = re.compile(r"Duration\.ofSeconds\((.*)\)")


def developer_index_errors(root: Path) -> list[str]:
    """The index links to every other page of docs/developer/."""
    index = root / DEVELOPER_INDEX
    linked = set(re.findall(r"\]\(([\w.-]+\.md)(?:#[^)]*)?\)", index.read_text(encoding="utf-8")))
    return [f"{DEVELOPER_INDEX} does not link to {page.name}"
            for page in sorted(index.parent.glob("*.md")) if page != index and page.name not in linked]


def java_number(root: Path, reference: str) -> float:
    """Value of `Class#CONSTANT`: a numeric literal, a product of them, or `Duration.ofSeconds` of one, in seconds."""
    name, _, constant = reference.partition("#")
    sources = [source for pattern in SOURCE_ROOTS for directory in root.glob(pattern)
               for source in directory.rglob(f"{name}.java")]
    if len(sources) != 1:
        raise ValueError(f"{reference}: expected one {name}.java, found {len(sources)}")
    declared = re.search(rf"\bstatic final \w+ {re.escape(constant)}\s*=\s*([^;]+);", sources[0].read_text(encoding="utf-8"))
    if declared is None:
        raise ValueError(f"{reference}: no such constant")
    expression = " ".join(declared[1].split())
    seconds = JAVA_SECONDS.fullmatch(expression)
    value = 1.0
    for factor in (seconds[1] if seconds else expression).split("*"):
        if JAVA_LITERAL.fullmatch(factor.strip()) is None:
            raise ValueError(f"{reference}: cannot evaluate {expression!r}")
        value *= float(factor.strip().rstrip("LlDd").replace("_", ""))
    return value


def variable_page_errors(root: Path) -> list[str]:
    """The page lists the variables read by the code; a numeric default equals the constant that the row cites."""
    rows: dict[str, list[str]] = {}
    errors = []
    for line in (root / VARIABLE_PAGE).read_text(encoding="utf-8").splitlines():
        match = VARIABLE_ROW.match(line)
        if match is None:
            continue
        cells = [cell.strip() for cell in line.strip().strip("|").split("|")]
        if match[1] in rows:
            errors.append(f"{VARIABLE_PAGE} describes {match[1]} twice")
        if len(cells) != 5 or not all(cells):
            errors.append(f"{VARIABLE_PAGE}: the row of {match[1]} must fill five cells")
        rows[match[1]] = cells
    read = set(environment_variables(root))
    errors += [f"{VARIABLE_PAGE} does not describe {name}" for name in sorted(read - rows.keys())]
    errors += [f"{VARIABLE_PAGE} describes {name}, which the code no longer reads" for name in sorted(rows.keys() - read)]
    for name, cells in sorted(rows.items()):
        if len(cells) != 5:
            continue
        default, reference = NUMERIC_DEFAULT.match(cells[2]), cells[4].strip("`")
        if default is None and "#" not in reference and BARE_NUMBER.search(cells[2]) is None:
            continue
        if default is None or "#" not in reference:
            errors.append(f"{VARIABLE_PAGE}: {name} needs both a numeric default between backticks and the constant that sets it")
            continue
        try:
            expected = java_number(root, reference)
        except ValueError as problem:
            errors.append(f"{VARIABLE_PAGE}: {name}: {problem}")
            continue
        if float(default[1]) != expected:
            errors.append(f"{VARIABLE_PAGE}: {name} defaults to {default[1]}, {reference} is {expected:g}")
    return errors


# Entry pages follow main: their reader may have installed an older version.
MAIN_PAGES = ("README.md", "docs/user/README.md", "docs/user/quickstart.md", "docs/developer/cli.md")
MAIN_NOTICE = ("Cette page décrit `main`, qui peut contenir des fonctions non encore publiées. Pour une version installée, "
               "lire le dépôt à son tag : `https://github.com/FTurleque/nexus-context-engine/tree/vX.Y.Z`.")
RELEASE_NOTES = "docs/user/notes-de-version.md"
# A second-level title that gives a final version: a pre-release has no section of its own.
RELEASE_SECTION = re.compile(r"^## .*?(?<![\w.])(\d+\.\d+\.\d+)(?![-.\w]).*$", re.MULTILINE)
UNPUBLISHED = "non publiée"


def main_notice_errors(root: Path) -> list[str]:
    """Each entry page says that it describes main; line breaks and quote marks do not count."""
    def flat(name: str) -> str:
        source = (root / name).read_text(encoding="utf-8")
        return " ".join(re.sub(r"^> ?", "", source, flags=re.MULTILINE).split())

    return [f"{page} must say that it describes main: {MAIN_NOTICE}" for page in MAIN_PAGES if MAIN_NOTICE not in flat(page)]


def release_notes_errors(root: Path) -> list[str]:
    """The notes have a section for the final version of pom.xml; only a later one, or a pre-release, is marked as unpublished."""
    notes = root / RELEASE_NOTES
    if not notes.is_file():
        return [f"{RELEASE_NOTES} is missing"]
    declared = ET.parse(root / "pom.xml").getroot().findtext("{*}version", "").strip()
    current = declared.partition("-")[0]
    if re.fullmatch(r"\d+\.\d+\.\d+", current) is None:
        return [f"pom.xml: project version {declared!r} is not X.Y.Z or X.Y.Z-<pre-release>"]

    def order(version: str) -> tuple[int, ...]:
        return tuple(int(part) for part in version.split("."))

    titles = {section[1]: section[0] for section in RELEASE_SECTION.finditer(notes.read_text(encoding="utf-8"))}
    errors = [] if current in titles else [f"{RELEASE_NOTES} has no section for version {current}, declared by pom.xml"]
    if declared == current and UNPUBLISHED in titles.get(current, ""):
        errors.append(f"{RELEASE_NOTES}: section {current} is the final version of pom.xml, "
                      f"its title must not say « {UNPUBLISHED} »")
    return errors + [f"{RELEASE_NOTES}: section {version} is above version {current} of pom.xml, "
                     f"its title must say « {UNPUBLISHED} »"
                     for version, title in titles.items() if order(version) > order(current) and UNPUBLISHED not in title]


if __name__ == "__main__":
    raise SystemExit(main())
