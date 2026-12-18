#!/usr/bin/env bash
set -euo pipefail

python3 - <<'PY'
from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path.cwd()


def text(path: str) -> str:
    value = (root / path).read_text(encoding="utf-8")
    if not value.strip():
        raise SystemExit(f"empty contract file: {path}")
    return value


def require(path: str, needle: str) -> None:
    if needle not in text(path):
        raise SystemExit(f"documentation contract drift: {path} must contain {needle!r}")


def forbid(path: str, needle: str) -> None:
    if needle in text(path):
        raise SystemExit(f"obsolete documentation contract: {path} still contains {needle!r}")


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
    "core/src/test/java/com/nexus/application/NexusApplicationSemanticConfigurationTest.java",
):
    if not (root / path).is_file():
        raise SystemExit(f"core layout drift: missing {path}")
core_pom = text("core/pom.xml")
for stale in ("<sourceDirectory>", "<testSourceDirectory>", "../src/main", "../src/test"):
    if stale in core_pom:
        raise SystemExit(f"core layout drift: core/pom.xml still contains {stale!r}")

migrations = sorted((root / "core/src/main/resources/db/migration").glob("V*.sql"))
if not migrations or migrations[-1].name != "V024__index_symbols_by_lower_name.sql":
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

require("core/src/main/java/com/nexus/security/SensitiveContentRedactor.java", "[REDACTED]")
require("core/src/main/java/com/nexus/search/semantic/SemanticIndexingService.java", "CONTENT_PROFILE_VERSION = 11")
for path in (
    "README.md",
    "docs/architecture/overview.md",
    "docs/architecture/arc42/08-concepts-transverses.md",
    "docs/architecture/arc42/10-exigences-qualite.md",
    "docs/developer/current-limitations.md",
    "docs/developer/release-and-recovery.md",
    "docs/developer/semantic-search.md",
):
    require(path, "content-v11")

# AUD-SEC-01/02/20/25/26/27: redaction policy v12, V011 and V018 to V023 invalidation, per-file exclusion.
require("core/src/main/java/com/nexus/security/SensitiveContentRedactor.java", '"secret-redaction-v12"')
require("docs/developer/secret-redaction.md", "secret-redaction-v12")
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
    "core/src/test/java/com/nexus/security/SensitiveContentRedactorTest.java",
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
if not (root / "core/src/test/java/com/nexus/security/SensitiveContentRedactorTest.java").is_file():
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
import re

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
    "Export-ModuleMember -Function Invoke-Maven, Resolve-AbsolutePath, Invoke-NexusJson",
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

print("operational-documentation-contracts=PASS")
PY

# Workflow hygiene: no input interpolated in run: blocks, a timeout on every
# non-reusable job, versioned runner images for benchmarks. Each check must
# also reject its negative fixture.
HYGIENE="scripts/release/workflow_hygiene.py"
HYGIENE_FIXTURES="scripts/release/fixtures/workflow-hygiene"
for check in forms inputs timeouts runners credentials contexts toolchain paths; do
  python3 "$HYGIENE" "$check" .github/workflows .github/actions
done
# Valid forms that must stay accepted: defaults.run as a mapping, env: beside a run: block,
# a 'label : value' script line inside a run: | block.
for check in pins forms inputs timeouts credentials contexts; do
  python3 "$HYGIENE" "$check" "$HYGIENE_FIXTURES/valid-defaults-and-env.yml" >/dev/null
done
python3 "$HYGIENE" toolchain "$HYGIENE_FIXTURES/toolchain-valid" >/dev/null
python3 "$HYGIENE" paths "$HYGIENE_FIXTURES/paths-valid" >/dev/null
# A fixture counts as rejected only with exit code 1 and the message of its rule.
for case in \
  "forms|forms-flow-mapping-job.yml|forms-flow-mapping-job.yml:9: unsupported YAML form: job 'b' is not a block mapping" \
  "forms|forms-quoted-key.yml|forms-quoted-key.yml:6: unsupported YAML form: quoted key 'runs-on'" \
  "forms|forms-run-plain-next-line.yml|forms-run-plain-next-line.yml:14: unsupported YAML form: run: followed by a plain scalar" \
  "forms|forms-flow-step.yml|forms-flow-step.yml:13: unsupported YAML form: flow collection" \
  "forms|forms-anchor-alias.yml|forms-anchor-alias.yml:14: unsupported YAML form: anchor, alias or merge key" \
  "forms|forms-run-plain-continuation.yml|forms-run-plain-continuation.yml:13: unsupported YAML form: run: plain scalar continued" \
  "forms|forms-run-quoted-continuation.yml|forms-run-quoted-continuation.yml:13: unsupported YAML form: run: quoted scalar continued" \
  "forms|forms-spaced-run.yml|forms-spaced-run.yml:13: unsupported YAML form: key followed by a space before ':'" \
  "inputs|forms-spaced-run.yml|forms-spaced-run.yml:13: unsupported YAML form: key followed by a space before ':'" \
  "forms|forms-spaced-runs-on.yml|forms-spaced-runs-on.yml:6: unsupported YAML form: key followed by a space before ':'" \
  "timeouts|forms-spaced-runs-on.yml|forms-spaced-runs-on.yml:6: unsupported YAML form: key followed by a space before ':'" \
  "forms|forms-misaligned-job-key.yml|forms-misaligned-job-key.yml:7: unsupported YAML form: job key indented differently from the first key of job 'misaligned'" \
  "pins|forms-flow-step.yml|forms-flow-step.yml:13: unsupported YAML form: flow collection" \
  "inputs|inputs-format-braces.yml|inputs-format-braces.yml:13: an input is interpolated" \
  "inputs|inputs-nested-action|inputs-nested-action/group/tool/action.yml:12: an input is interpolated" \
  "inputs|inputs-in-run.yml|interpolated inside a run" \
  "inputs|inputs-inline-run.yml|interpolated inside a run" \
  "inputs|inputs-event-inputs.yml|interpolated inside a run" \
  "inputs|inputs-github-script.yml|inputs-github-script.yml:17: an input is interpolated" \
  "inputs|inputs-composite-action|inputs-composite-action/action.yml:14: an input is interpolated" \
  "timeouts|timeout-missing.yml|no timeout-minutes" \
  "timeouts|timeout-missing-indent-4.yml|timeout-missing-indent-4.yml:5: job 'deep' has runs-on but no timeout-minutes" \
  "runners|runners/scale-benchmark.yml|unpinned image" \
  "credentials|credentials-missing.yml|credentials-missing.yml:10: actions/checkout step does not set persist-credentials: false" \
  "credentials|credentials-no-with.yml|credentials-no-with.yml:11: actions/checkout step has no with: block" \
  "credentials|credentials-true.yml|credentials-true.yml:10: actions/checkout step sets persist-credentials: true" \
  "credentials|credentials-duplicated.yml|credentials-duplicated.yml:10: actions/checkout step sets persist-credentials 2 times (false, true)" \
  "credentials|credentials-two-with.yml|credentials-two-with.yml:10: actions/checkout step has 2 with: blocks" \
  "contexts|contexts-step-output.yml|contexts-step-output.yml:16: a GitHub context outside the safe list (the expression 'steps.preflight.outputs.version_exists" \
  "contexts|contexts-actor.yml|contexts-actor.yml:15: a GitHub context outside the safe list (the expression 'github.actor" \
  "contexts|contexts-pull-request-field.yml|contexts-pull-request-field.yml:15: a GitHub context outside the safe list (the expression 'github.event.pull_request.title" \
  "contexts|contexts-head-ref.yml|contexts-head-ref.yml:15: a GitHub context outside the safe list (the expression 'github.head_ref" \
  "contexts|contexts-bracket-event.yml|contexts-bracket-event.yml:15: a GitHub context outside the safe list (the expression 'github.event\['pull_request'\].title" \
  "contexts|contexts-bracket-steps.yml|contexts-bracket-steps.yml:15: a GitHub context outside the safe list (the expression 'steps\['s'\].outputs.x" \
  "contexts|contexts-needs-output.yml|contexts-needs-output.yml:15: a GitHub context outside the safe list (the expression 'needs.b.outputs.x" \
  "contexts|contexts-head-commit.yml|contexts-head-commit.yml:15: a GitHub context outside the safe list (the expression 'github.event.head_commit.message" \
  "contexts|contexts-triggering-actor.yml|contexts-triggering-actor.yml:15: a GitHub context outside the safe list (the expression 'github.triggering_actor" \
  "contexts|contexts-spaced-dot.yml|contexts-spaced-dot.yml:15: a GitHub context outside the safe list (the expression 'github . actor" \
  "contexts|contexts-uppercase.yml|contexts-uppercase.yml:15: a GitHub context outside the safe list (the expression 'GitHub.Head_Ref" \
  "contexts|contexts-function.yml|contexts-function.yml:15: a GitHub context outside the safe list (the expression 'format(" \
  "contexts|contexts-multiline.yml|contexts-multiline.yml:15: a GitHub context outside the safe list (the expression 'github.head_ref" \
  "contexts|contexts-github-script.yml|contexts-github-script.yml:14: a GitHub context outside the safe list (the expression 'github.head_ref" \
  "toolchain|toolchain-floating-jdk|toolchain-floating-jdk/osv-scanner.yml:13: job 'build-sbom' java-version '21' is not an exact version" \
  "toolchain|toolchain-latest-runner|toolchain-latest-runner/ci.yml:15: job 'linux-reactor' runs on unpinned image 'ubuntu-latest'" \
  "toolchain|toolchain-no-java-version|toolchain-no-java-version/ci.yml:14: job 'linux-reactor' declares no java-version" \
  "toolchain|toolchain-job-missing|toolchain-job-missing/ci.yml: required gate job 'linux-reactor' not found" \
  "toolchain|toolchain-divergent-jdk|toolchain-divergent-jdk/ci.yml:21: job 'linux-reactor' java-version '21.0.11+10.0.LTS' differs from windows-gate" \
  "paths|paths-missing-wrapper|paths-missing-wrapper/docker-distribution.yml: the push paths filter lacks '.mvn/\*\*'" \
  "paths|paths-missing-license|paths-missing-license/docker-distribution.yml: the push paths filter lacks 'LICENSE'" \
  "paths|paths-missing-anchor|paths-missing-anchor/windows-installer.yml: the pull_request paths filter lacks 'config/tool-integrity.properties'" \
  "paths|paths-missing-anchor|paths-missing-anchor/main-push-windows-installer.yml: the push paths filter lacks 'config/tool-integrity.properties'" \
  "paths|paths-dead-pattern|paths-dead-pattern/docker-distribution.yml:16: pull_request paths filter 'src/\*\*' is a dead pattern"; do
  IFS='|' read -r check fixture message <<< "$case"
  set +e
  output="$(python3 "$HYGIENE" "$check" "$HYGIENE_FIXTURES/$fixture" 2>&1)"
  status=$?
  set -e
  if [[ "$status" -ne 1 ]] || ! grep -q "$message" <<< "$output"; then
    echo "workflow hygiene fixture $fixture was not rejected by the $check check for '$message' (exit $status)" >&2
    exit 1
  fi
done

# Coverage floors (coverage-gates): every JaCoCo floor has a published reference
# measure and sits at most 3 points under it. The build reports are checked by
# NEXUS CI after the Linux and Windows reactor builds; here only the pom.xml files and the
# page are compared, and each negative fixture must be rejected by its own rule.
COVERAGE_FLOORS="scripts/release/coverage_floors.py"
COVERAGE_FIXTURES="scripts/release/fixtures/coverage-floors"
python3 "$COVERAGE_FLOORS" --skip-reports
for case in \
  "floor-too-low|points under the reference measure" \
  "floor-without-measure|has no row in the reference measure table" \
  "rule-typo|com.nexus.api.NexusRestTransportPolicyTypo: the rule matches no class"; do
  IFS='|' read -r fixture message <<< "$case"
  set +e
  output="$(python3 "$COVERAGE_FLOORS" --root "$COVERAGE_FIXTURES/$fixture" --modules adapters/rest-quarkus \
    --doc coverage.md --platform linux --reports-dir "$COVERAGE_FIXTURES/reports" 2>&1)"
  status=$?
  set -e
  if [[ "$status" -ne 1 ]] || ! grep -qF "$message" <<< "$output"; then
    echo "coverage floors fixture $fixture was not rejected for '$message' (exit $status)" >&2
    exit 1
  fi
done

# --- Sprint 9 : attest-prerelease (AUD-DEP-09) ---
# The consumer verification of published assets stays documented in both release pages.
for doc in docs/developer/immutable-release-publishing.md docs/developer/release-and-recovery.md; do
  if ! grep -Fq 'gh attestation verify <asset> --repo FTurleque/nexus-context-engine' "$doc"; then
    echo "documentation contract drift: $doc must document consumer attestation verification" >&2
    exit 1
  fi
done
if ! grep -Fq '## Vérification consommateur' docs/developer/immutable-release-publishing.md; then
  echo "documentation contract drift: immutable-release-publishing.md must keep its consumer verification section" >&2
  exit 1
fi

# --- Sprint 10 : conteneur (AUD-DEP-04, AUD-SEC-08, AUD-DEP-08, AUD-DEP-18) ---
python3 - <<'PY'
import re
from pathlib import Path

root = Path.cwd()


def text(path: str) -> str:
    target = root / path
    if not target.is_file():
        raise SystemExit(f"docker contract drift: {path} is missing")
    return target.read_text(encoding="utf-8")


def fail(message: str) -> None:
    raise SystemExit(f"docker contract drift: {message}")


# Root owns the image code: no COPY --chown towards /opt/nexus or /usr/local/bin, and the
# runtime UID only owns its data directories.
chown_copy = re.compile(r"^\s*COPY\b[^\n]*--chown[^\n]*\s/(?:opt/nexus|usr/local/bin)\b", re.MULTILINE)
for dockerfile in ("packaging/docker/Dockerfile", "packaging/docker/Dockerfile.runtime"):
    source = text(dockerfile)
    if chown_copy.search(source):
        fail(f"{dockerfile} copies into /opt/nexus or /usr/local/bin with --chown")
    if re.search(r"chown[^\n]*/opt/nexus", source):
        fail(f"{dockerfile} gives /opt/nexus to the runtime UID")
    for needle in (
        "chown 10001:10001 /data/nexus /workspace",
        "chmod -R 0644 /opt/nexus",
        "chmod -R a+X /opt/nexus",
        "/opt/nexus/LICENSE",
        "/opt/nexus/THIRD_PARTY_NOTICES.txt",
        'org.opencontainers.image.source="https://github.com/FTurleque/nexus-context-engine"',
        'org.opencontainers.image.licenses="LicenseRef-NEXUS-Proprietary"',
        'org.opencontainers.image.revision="${NEXUS_IMAGE_REVISION',
        'org.opencontainers.image.version="${NEXUS_IMAGE_VERSION}"',
        "HEALTHCHECK --interval=10s --timeout=5s --start-period=20s --retries=6",
        'CMD ["/usr/local/bin/nexus-healthcheck"]',
        "USER 10001:10001",
    ):
        if needle not in source:
            fail(f"{dockerfile} must contain {needle!r}")

# The negative fixture proves the --chown check is not vacuous.
if not chown_copy.search("COPY --chown=10001:10001 lib/nexus-cli.jar /opt/nexus/lib/nexus-cli.jar\n"):
    fail("the --chown check no longer rejects its negative fixture")

# One ignore file per Dockerfile: a denylist at the root, an allowlist for the runtime image.
root_ignore = [line.strip() for line in text(".dockerignore").splitlines()]
for entry in (".git", "**/target", "**/.env", "**/.env.*", "**/nexus-data", "workspace",
              "docs/project/audits", ".claude/worktrees"):
    if entry not in root_ignore:
        fail(f".dockerignore must exclude {entry}")
for entry in ("pom.xml", "mvnw", ".mvn", "config", "core", "adapters", "distribution", "LICENSE"):
    if entry in root_ignore:
        fail(f".dockerignore must not exclude {entry}, read by ./mvnw -B -DskipTests package")
runtime_ignore = [
    line.strip()
    for line in text("packaging/docker/Dockerfile.runtime.dockerignore").splitlines()
    if line.strip() and not line.lstrip().startswith("#")
]
if not runtime_ignore or runtime_ignore[0] != "*":
    fail("Dockerfile.runtime.dockerignore must start with * (allowlist)")
if any(line.startswith("!docker/") and not line.endswith(".sh") for line in runtime_ignore) or "!docker/" in runtime_ignore:
    fail("Dockerfile.runtime.dockerignore must only re-include the two docker/ scripts")
for entry in ("!lib/nexus-cli.jar", "!rest/", "!LICENSE", "!THIRD_PARTY_NOTICES.txt",
              "!docker/nexus-container-entrypoint.sh", "!docker/nexus-container-healthcheck.sh"):
    if entry not in runtime_ignore:
        fail(f"Dockerfile.runtime.dockerignore must re-include {entry}")
for script in ("scripts/release/build-windows-distribution.ps1", "scripts/release/build-windows-installer.ps1",
               ".github/workflows/docker-distribution.yml"):
    if "Dockerfile.runtime.dockerignore" not in text(script):
        fail(f"{script} must ship Dockerfile.runtime.dockerignore with the runtime payload")

# CI passes the OCI revision and version labels.
workflow = text(".github/workflows/docker-distribution.yml")
for needle in ('--build-arg NEXUS_IMAGE_REVISION="$NEXUS_HEAD_SHA"', '--build-arg NEXUS_IMAGE_VERSION="$NEXUS_IMAGE_VERSION"',
               "{{.State.Health.Status}}", "- '.dockerignore'", "name: Smoke hardened Compose runtime",
               "Dockerfile.probe.dockerignore"):
    if needle not in workflow:
        fail(f"docker-distribution.yml must contain {needle!r}")

# Compose runtime hardening.
compose = text("packaging/docker/docker-compose.yml.template")
for pattern, label in (
    (r"^\s{4}read_only:\s*true\s*$", "read_only: true"),
    # exec: SQLite and JNA load their extracted native libraries from /tmp.
    (r"^\s{4}tmpfs:\s*\n\s+-\s*\"?/tmp:exec\b", "tmpfs: [/tmp:exec]"),
    (r"^\s{4}cap_drop:\s*\n\s+-\s*ALL\s*$", "cap_drop: [ALL]"),
    (r"^\s{4}security_opt:\s*\n\s+-\s*\"?no-new-privileges:true\"?\s*$", "security_opt: [no-new-privileges:true]"),
):
    if not re.search(pattern, compose, re.MULTILINE):
        fail(f"docker-compose.yml.template must declare {label}")

# Current Docker documentation describes the image and runtime hardening.
doc = text("docs/user/docker-installation.md")
for needle in ("Dockerfile.runtime.dockerignore", ".dockerignore", "read_only: true", "cap_drop",
               "no-new-privileges:true", "HEALTHCHECK", "/opt/nexus/THIRD_PARTY_NOTICES.txt",
               "org.opencontainers.image.revision", "appartiennent à root"):
    if needle not in doc:
        fail(f"docs/user/docker-installation.md must mention {needle!r}")

print("docker-image-hardening-contracts=PASS")
PY
# --- Sprint 13 : seul le workflow de release publie dans GHCR (AUD-DEP-34) ---
python3 - <<'PY'
import re
from pathlib import Path


def fail(message: str) -> None:
    raise SystemExit(f"ghcr publication contract drift: {message}")


for workflow in (".github/workflows/docker-distribution.yml",):
    source = Path(workflow).read_text(encoding="utf-8")
    for forbidden in ("docker push", "ghcr.io", "docker login", "imagetools create", "--push"):
        if forbidden in source:
            fail(f"{workflow} must not publish to GHCR ({forbidden!r})")

# The real barrier: only release.yml may hold the packages: write permission.
granting = sorted(
    str(path).replace("\\", "/")
    for pattern in (".github/workflows/*.yml", ".github/workflows/*.yaml", ".github/actions/**/*.yml", ".github/actions/**/*.yaml")
    for path in Path(".").glob(pattern)
    if re.search(r"^\s*packages:\s*write\b", path.read_text(encoding="utf-8"), re.MULTILINE)
)
if granting != [".github/workflows/release.yml"]:
    fail(f"only .github/workflows/release.yml may declare packages: write, found {granting}")

page = "docs/user/docker-installation.md"
doc = Path(page).read_text(encoding="utf-8")
match = re.search(r"^## Publication GHCR\s*$(.*?)(?=^## |\Z)", doc, re.MULTILINE | re.DOTALL)
if not match:
    fail(f"{page} must keep a '## Publication GHCR' section")
section = match.group(1)
latest = section.find("ghcr.io/fturleque/nexus-context-engine:latest")
if latest < 0:
    fail(f"{page} must list the GHCR latest tag in '## Publication GHCR'")
workflows = re.findall(r"\.github/workflows/[\w.-]+\.yml", section[:latest])
if not workflows or workflows[-1] != ".github/workflows/release.yml":
    fail(f"{page} must attribute the GHCR <version> and latest tags to .github/workflows/release.yml")
for sentence in re.split(r"(?<=[.:])\s", section):
    if "docker-distribution.yml" in sentence and re.search(r"\bpublie\b", sentence) \
            and "sans rien publier" not in sentence and "ne publie" not in sentence:
        fail(f"{page} attributes GHCR publication to docker-distribution.yml")

print("ghcr-publication-contracts=PASS")
PY
# --- Sprint 11 : documentation SQLite et instruction primaire (AUD-QUA-13, AUD-QUA-03, AUD-PRF-10) ---
# The FTS5 trigram index shipped by V008 must not be described as a future engine.
if grep -Fq 'nouveau moteur FTS/trigram' docs/developer/current-limitations.md; then
  echo "obsolete documentation contract: current-limitations.md still describes FTS/trigram as a future engine (V008 ships it)" >&2
  exit 1
fi
if ! grep -Fq 'FTS5 trigram livré par la migration V008' docs/developer/current-limitations.md; then
  echo "documentation contract drift: current-limitations.md must scope the watch item beyond the V008 FTS5 trigram index" >&2
  exit 1
fi
# AGENTS.md is the primary agent instruction: Maven only through the verified wrapper.
if grep -Eq '(^|[^A-Za-z0-9_./\-])mvn[[:space:]]' AGENTS.md; then
  echo "documentation contract drift: AGENTS.md must call Maven through ./mvnw (or .\mvnw.cmd), never mvn directly" >&2
  exit 1
fi
if ! grep -Fq '`./mvnw clean install`' AGENTS.md; then
  echo "documentation contract drift: AGENTS.md must prescribe ./mvnw clean install" >&2
  exit 1
fi
# The rollback journal decision (DATA-0088) is referenced by its measures, its benchmark rule and its test.
JOURNAL_ADR='DATA-0088-conserver-le-journal-rollback-sqlite.md'
if [[ ! -f "docs/architecture/adr/$JOURNAL_ADR" ]]; then
  echo "documentation contract drift: missing ADR docs/architecture/adr/$JOURNAL_ADR" >&2
  exit 1
fi
for doc in docs/project/history/scale-regression-results.md docs/developer/scale-regression-benchmark.md; do
  if ! grep -Fq "$JOURNAL_ADR" "$doc"; then
    echo "documentation contract drift: $doc must link the rollback journal decision $JOURNAL_ADR" >&2
    exit 1
  fi
done
if ! grep -Fq 'PRAGMA journal_mode' core/src/test/java/com/nexus/persistence/sqlite/SqliteDatabaseHardeningTest.java \
  || ! grep -Fq 'DATA-0088' core/src/test/java/com/nexus/persistence/sqlite/SqliteDatabaseHardeningTest.java; then
  echo "documentation contract drift: SqliteDatabaseHardeningTest must assert PRAGMA journal_mode and cite DATA-0088" >&2
  exit 1
fi
# --- Sprint 14 : plafond de charge et release immuable (AUD-TST-18, AUD-DEP-37) ---
python3 - <<'PY'
from pathlib import Path
import re

root = Path.cwd()


def text(path: str) -> str:
    value = (root / path).read_text(encoding="utf-8")
    if not value.strip():
        raise SystemExit(f"empty contract file: {path}")
    return value


def require(path: str, needle: str) -> None:
    if needle not in text(path):
        raise SystemExit(f"documentation contract drift: {path} must contain {needle!r}")


# AUD-TST-18: the benchmark page states the 1M population hard ceiling applied by the gate.
def check_population_hard_ceiling(script: str, page: str, page_path: str) -> None:
    match = re.search(r"population_hard_ceiling\s*=\s*\{\s*1_000_000:\s*([\d_]+)\s*,?\s*\}", script)
    if not match:
        raise SystemExit("scale benchmark contract drift: verify-scale-budgets.py must declare population_hard_ceiling for 1M")
    # The page writes milliseconds with a space as thousands separator (48 906 ms).
    expected = f"{int(match.group(1).replace('_', '')):,}".replace(",", " ") + " ms"
    stated = [value + " ms" for value in re.findall(r"plafond absolu de 1M, \*\*([\d ]+) ms\*\*", page)]
    if stated != [expected]:
        raise SystemExit(
            f"scale benchmark contract drift: {page_path} states the 1M population hard ceiling as "
            f"{stated or 'missing'}, scripts/verify-scale-budgets.py applies {expected}"
        )
    if f"min({expected}, max(40 s" not in page:
        raise SystemExit(f"scale benchmark contract drift: {page_path} must give the 1M ceiling formula with {expected}")
    if "plafonds absolus de latence et de population restent inchangés" in page:
        raise SystemExit(f"obsolete documentation contract: {page_path} claims the population ceilings are unchanged")


scale_page_path = "docs/developer/scale-regression-benchmark.md"
scale_gate_script = text("scripts/verify-scale-budgets.py")
scale_page = text(scale_page_path)
check_population_hard_ceiling(scale_gate_script, scale_page, scale_page_path)
for label, script, page in (
    ("page value", scale_gate_script,
     scale_page.replace("plafond absolu de 1M, **48 906 ms**", "plafond absolu de 1M, **50 000 ms**", 1)),
    ("script value", scale_gate_script.replace("1_000_000: 48_906", "1_000_000: 50_000", 1), scale_page),
    ("stale claim", scale_gate_script,
     scale_page + "\nLes plafonds absolus de latence et de population restent inchangés.\n"),
):
    if (script, page) == (scale_gate_script, scale_page):
        raise SystemExit(f"population hard ceiling contract self-test: {label} fixture not found")
    try:
        check_population_hard_ceiling(script, page, scale_page_path)
    except SystemExit:
        pass
    else:
        raise SystemExit(f"population hard ceiling contract self-test: {label} drift was not detected")


# AUD-DEP-37: a failed release resumes without recreating its tag; no current page deletes or moves a v* tag.
recovery_doc = "docs/developer/release-and-recovery.md"
for needle in (
    "### Reprise d'une release échouée",
    "relancer les jobs échoués du même run",
    "Aucun tag `v*` n'est supprimé, déplacé ni recréé.",
):
    require(recovery_doc, needle)
# A v* tag token: v followed by a digit or a glob, optionally under refs/tags/.
version_tag = r"(?:refs/tags/)?v(?:\d|\*)"
tag_deletion = re.compile(
    # git tag with a delete or force flag (-d, --delete, -f, --force, combined short flags such as -fa).
    r"git\s+tag\b[^\n`]*?\s(?:-[a-zA-Z]*[df][a-zA-Z]*|--delete|--force)\b"
    # git push deleting or forcing a version tag.
    rf"|git\s+push\b[^\n`]*?\s(?:--delete|-d|--force|-f)\b[^\n`]*?\s['\"]?{version_tag}"
    rf"|git\s+push\b[^\n`]*?\s['\"]?[+:]{version_tag}"
    r"|gh\s+release\s+delete\b[^\n`]*--cleanup-tag"
    r"|DELETE\b[^\n`]*git/refs/tags/"
)


def tag_deletion_findings(pages):
    return [
        f"{path}:{number}"
        for path, content in pages
        for number, line in enumerate(content.splitlines(), 1)
        if tag_deletion.search(line)
    ]


developer_pages = [
    (path.relative_to(root).as_posix(), path.read_text(encoding="utf-8"))
    for path in sorted((root / "docs/developer").rglob("*.md"))
]
findings = tag_deletion_findings(developer_pages)
if findings:
    raise SystemExit(f"release recovery contract drift: docs/developer/ prescribes deleting or moving a v* tag at {findings}")
for sample in (
    "git tag -d v1.0.0",
    "git tag -d <tag>",
    'git tag --delete "$TAG"',
    "git tag -f v0.2.0 HEAD",
    "git tag -fa v0.2.0 -m x",
    "git tag -a -f v0.2.0",
    "git tag v0.2.0 -f",
    "git push --delete origin v0.2.0",
    "git push origin --delete refs/tags/v0.2.0",
    "git push origin -d v0.2.0",
    "git push origin :refs/tags/v0.2.0",
    "git push --force origin v0.2.0",
    "git push -f origin refs/tags/v0.2.0",
    "git push origin +refs/tags/v0.2.0",
    "gh release delete v0.2.0 --cleanup-tag",
    "gh api -X DELETE repos/o/r/git/refs/tags/v0.2.0",
):
    if not tag_deletion_findings([("sample.md", sample)]):
        raise SystemExit(f"release recovery contract self-test: {sample!r} was not detected")
for sample in (
    "git push origin v0.3.0",
    "git tag v0.3.0",
    "git tag -a v0.3.0 -m release",
    "git push --delete origin feature/x",
    "git push --delete origin vibrant-branch",
    "git push origin -d validate",
    "git push --force-with-lease origin fix/x",
    "gh release delete v0.2.0",
):
    if tag_deletion_findings([("sample.md", sample)]):
        raise SystemExit(f"release recovery contract self-test: {sample!r} was wrongly detected")
print("sprint-14-release-and-scale-contracts=PASS")
PY
# --- Sprint 15 : guides sous le wrapper Maven (AUD-QUA-30) ---
# Current documentation calls Maven only through ./mvnw or .\mvnw.cmd, and exec:java selects core.
python3 - <<'PY'
from pathlib import Path
import re

root = Path.cwd()

MAVEN_DOC_ROOT_FILES = ("README.md", "AGENTS.md", "CONTRIBUTING.md", "SECURITY.md")
MAVEN_DOC_EXCLUDED_DIRS = (
    "docs/architecture/adr/",
    "docs/project/audits/",
    "docs/project/history/",
    "docs/project/rapport-supervisor/",
)
# (document, exact line): the documented fixtures of the DIRECT_MAVEN_CALL script contract.
MAVEN_DOC_EXCEPTIONS: set[tuple[str, str]] = {
    (
        "docs/developer/ci-and-supply-chain.md",
        r"| appel `&` d'un nom ou chemin Maven (`mvn`, `mvn.cmd`, `mvnw`, `mvnw.cmd`), cité ou non | `& mvn @arguments`, `& '.\mvnw.cmd' @mavenArgs` |",
    ),
    (
        "docs/developer/ci-and-supply-chain.md",
        r"| commande Maven en début de ligne | `mvn clean install` |",
    ),
    (
        "docs/developer/ci-and-supply-chain.md",
        r"| nom ou chemin Maven en position de commande après `=`, `;`, `{`, `(` ou `\|`, ou après un `.` de dot-sourcing seul entre blancs | `$output = mvn clean install 2>&1`, `Push-Location $root; mvn clean install`, `if ($full) { mvn clean install }`, `Write-Output $(mvn -v)`, `Get-Content x \| mvn -f -`, `. mvn clean install` |",
    ),
}

# Command position: start of the text (after an optional PS…>, $ or > prompt followed by a blank)
# or after a shell separator.
COMMAND_POSITION = r"(?:^\s*(?:(?:PS[^>\n]*>|\$|>)\s+)?|(?:&&|\|\||[;|&({])\s*)"
DIRECT_MAVEN = re.compile(COMMAND_POSITION + r"(?<![\w./\\-])mvn(?:\.cmd)?(?=\s|$)")
DIRECT_MAVEN_INLINE = re.compile(COMMAND_POSITION + r"(?<![\w./\\-])mvn(?:\.cmd)?(?=\s)")
WRAPPER_MAVEN = re.compile(COMMAND_POSITION + r"(?<![\w/\\-])(?:\.{1,2}[\\/])?mvnw(?:\.cmd)?(?=\s)")
CORE_MODULE = re.compile(r"(?:^|\s)(?:-pl|--projects)(?:\s+|=)core(?=\s|$)")
FENCE = re.compile(r"^\s*(`{3,}|~{3,})(.*)$")
INLINE_CODE = re.compile(r"(`+)(.+?)\1")


def maven_doc_paths() -> list[str]:
    paths = [name for name in MAVEN_DOC_ROOT_FILES if (root / name).is_file()]
    for path in sorted((root / "docs").rglob("*.md")):
        relative = path.relative_to(root).as_posix()
        if not relative.startswith(MAVEN_DOC_EXCLUDED_DIRS):
            paths.append(relative)
    return paths


def maven_doc_findings(text: str) -> list[tuple[int, str, str]]:
    """Return (line number, kind, line) for each direct Maven call or exec:java outside core."""
    findings: list[tuple[int, str, str]] = []
    fence: tuple[str, str] | None = None
    for number, line in enumerate(text.splitlines(), start=1):
        marker = FENCE.match(line)
        if fence is None and marker and not (marker.group(1)[0] == "`" and "`" in marker.group(2)):
            # CommonMark: a backtick fence has no backtick in its info string.
            info = marker.group(2).split()
            fence = (marker.group(1), info[0].lower() if info else "")
            continue
        if fence is not None:
            if marker and marker.group(1)[0] == fence[0][0] and len(marker.group(1)) >= len(fence[0]) \
                    and not marker.group(2).strip():
                fence = None
                continue
            if fence[1] == "mermaid":
                continue
            samples = [(line, DIRECT_MAVEN)]
        else:
            samples = [(match.group(2), DIRECT_MAVEN_INLINE) for match in INLINE_CODE.finditer(line)]
        for sample, direct in samples:
            if direct.search(sample):
                findings.append((number, "direct", line))
                break
            if "exec:java" in sample and WRAPPER_MAVEN.search(sample) and not CORE_MODULE.search(sample):
                findings.append((number, "exec-java", line))
                break
    return findings


for sample, kind in (
    ("```powershell\nmvn clean install\n```", "direct"),
    ("```cmd\nmvn.cmd -q package\n```", "direct"),
    ("```bash\ncd core && mvn test\n```", "direct"),
    ("```powershell\nPS> mvn -v\n```", "direct"),
    ("```powershell\nif ($full) { mvn clean install }\n```", "direct"),
    ("```\nmvn\n```", "direct"),
    ("1. Construire :\n\n   ```powershell\n   mvn clean install\n   ```", "direct"),
    ("Lancer `mvn clean install` avant le self-smoke.", "direct"),
    ("```mvn clean install``` lance le build.\n\n```powershell\n.\\mvnw.cmd clean install\n```\n\nmvn hors code", "direct"),
    ("~~~sh\n$ mvn -B verify\n~~~", "direct"),
    ('```powershell\n.\\mvnw.cmd -q exec:java "-Dexec.args=--help"\n```', "exec-java"),
    ("Lancer `./mvnw -q exec:java -Dexec.args=--help`.", "exec-java"),
):
    kinds = [found[1] for found in maven_doc_findings(sample)]
    if kinds != [kind]:
        raise SystemExit(f"maven wrapper doc contract self-test: {sample!r} was not detected once as {kind} (found {kinds})")
for sample in (
    "```powershell\n.\\mvnw.cmd clean install\n```",
    "```bash\n./mvnw -version\n```",
    "Le hook refuse `mvn` hors wrapper et `mvn.cmd`.",
    "```mermaid\nflowchart TD\n    A[mvn installé] --> B\n```",
    "Lancer mvn clean install en prose hors code.",
    "Voir `.mvn/wrapper/maven-wrapper.properties`.",
    "```powershell\n$mvn = Get-Command mvnw.cmd\nif ($mvn -eq $null) { exit 1 }\n```",
    '```powershell\n.\\mvnw.cmd -q -pl core exec:java "-Dexec.args=--help"\n```',
    "```bash\n./mvnw -q --projects core exec:java -Dexec.args=--help\n```",
    "```powershell\ncmd /c mvnw.cmd -v\n```",
):
    found = maven_doc_findings(sample)
    if found:
        raise SystemExit(f"maven wrapper doc contract self-test: {sample!r} was wrongly detected ({[f[1] for f in found]})")

used_exceptions: set[tuple[str, str]] = set()
errors: list[str] = []
for relative in maven_doc_paths():
    content = (root / relative).read_text(encoding="utf-8").lstrip("﻿")
    for number, kind, line in maven_doc_findings(content):
        if kind == "direct" and (relative, line) in MAVEN_DOC_EXCEPTIONS:
            used_exceptions.add((relative, line))
        elif kind == "direct":
            errors.append(f"documentation contract drift: {relative}:{number}: calls Maven directly instead of ./mvnw or .\\mvnw.cmd")
        else:
            errors.append(f"documentation contract drift: {relative}:{number}: exec:java must select the core module (-pl core)")
for excepted_document, excepted_line in sorted(MAVEN_DOC_EXCEPTIONS - used_exceptions):
    errors.append(f"documentation contract drift: obsolete Maven exception {excepted_document}: {excepted_line}")
if errors:
    raise SystemExit("\n".join(errors))
print("maven-wrapper-doc-contracts=PASS")
PY

# Performance benchmark thresholds (performance-benchmark-thresholds): every threshold the page
# docs/developer/ci-and-supply-chain.md states (table of the OpenSpec section) is the one
# scripts/verify-benchmark-thresholds.py applies, each workflow calls the script for its bench, the
# scanner budget of docs/developer/indexing-corpus-limits.md matches too, and the page cites a dated
# measure of docs/project/history/. A divergent copy must be rejected.
python3 - <<'PY'
from pathlib import Path
import importlib.util
import re

root = Path.cwd()
PAGE = "docs/developer/indexing-corpus-limits.md"
TABLE = "docs/developer/ci-and-supply-chain.md"
SCRIPT = "scripts/verify-benchmark-thresholds.py"
WORKFLOWS = {
    "redaction": ".github/workflows/redaction-throughput-benchmark.yml",
    "heap": ".github/workflows/indexing-heap-benchmark.yml",
    "lucene": ".github/workflows/lucene-lifecycle-benchmark.yml",
    "git": ".github/workflows/git-context-cache-qualification.yml",
    "scanner": ".github/workflows/scanner-corpus-benchmark.yml",
}
SCANNER_WORKFLOW = WORKFLOWS["scanner"]


def applied_thresholds() -> dict:
    spec = importlib.util.spec_from_file_location("benchmark_thresholds", root / SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    mib = module.MIB
    return {
        "redaction-throughput": set(module.REDACTION_MIN_MIB_PER_SECOND.values()),
        "redaction-share": {module.REDACTION_MIN_TOKEN_PASSES_SHARE},
        "heap": {profile: ceiling / mib for profile, ceiling in module.HEAP_MAX_PEAK_LIVE_BYTES.items()},
        "lucene": {module.LUCENE_MIN_SEARCH_P95_IMPROVEMENT},
        "git": {module.GIT_MIN_WARM_P95_IMPROVEMENT},
        "scanner": dict(module.SCANNER_MAX_SCAN_MS),
    }


def decimal(text: str) -> float:
    return float(text.replace(" ", "").replace(",", "."))


def stated_thresholds(text: str) -> dict:
    """Thresholds of the table 'Banc | Mesure retenue | Seuil | Marge' of the OpenSpec section."""
    rows = {}
    for line in text.splitlines():
        cells = [cell.strip() for cell in line.strip().strip("|").split("|")]
        if len(cells) != 4 or cells[0] not in ("Redaction", "Heap", "Lucene", "Git", "Scanner"):
            continue
        bench, measure, threshold = cells[0], cells[1], cells[2]
        if bench == "Redaction":
            key = "redaction-share" if "tokenPassesShareOfRedact" in measure else "redaction-throughput"
            match = re.fullmatch(r"au moins ([\d,]+)(?: Mio/s)?", threshold)
            rows[key] = {decimal(match.group(1))} if match else None
        elif bench in ("Lucene", "Git"):
            match = re.fullmatch(r"au moins ([\d,]+)", threshold)
            rows[bench.lower()] = {decimal(match.group(1))} if match else None
        else:
            found = re.findall(r"([\d ]+?)\s*(?:Mio|ms) \(`(ci|full)`\)", threshold)
            rows[bench.lower()] = {profile: decimal(value) for value, profile in found} or None
    return rows


def budgets_of_page(page: str) -> dict[str, int]:
    match = re.search(r"budget de scan de `ci` : (?P<ci>[\d ]+) ms, `full` : (?P<full>[\d ]+) ms", page)
    if not match:
        raise SystemExit(f"benchmark threshold contract drift: {PAGE} must state 'budget de scan de `ci` : N ms, `full` : N ms'")
    return {name: int(match.group(name).replace(" ", "")) for name in ("ci", "full")}


def drift(page: str, table: str, workflows: dict[str, str], applied: dict) -> str | None:
    for bench, workflow in WORKFLOWS.items():
        if f"verify-benchmark-thresholds.py {bench} " not in workflows[bench]:
            return f"benchmark threshold contract drift: {workflow} must verify the {bench} report with {SCRIPT}"
    stated = stated_thresholds(table)
    for key, value in applied.items():
        if stated.get(key) is None:
            return f"benchmark threshold contract drift: {TABLE} has no readable threshold for {key} in its OpenSpec table"
        if stated[key] != value:
            return (f"benchmark threshold contract drift: {TABLE} states {stated[key]} for {key} "
                    f"but {SCRIPT} applies {value}")
    budgets = budgets_of_page(page)
    if budgets != applied["scanner"]:
        return (f"benchmark threshold contract drift: {PAGE} states {budgets} but {SCANNER_WORKFLOW} applies "
                f"{applied['scanner']} through {SCRIPT}")
    cited = re.findall(r"\]\((?:\.\./)+project/history/([\w.-]+\.md)\)", page)
    if not cited:
        return f"benchmark threshold contract drift: {PAGE} must cite the dated measure of docs/project/history/"
    return None


page = (root / PAGE).read_text(encoding="utf-8")
table = (root / TABLE).read_text(encoding="utf-8")
workflows = {bench: (root / path).read_text(encoding="utf-8") for bench, path in WORKFLOWS.items()}
applied = applied_thresholds()
problem = drift(page, table, workflows, applied)
if problem:
    raise SystemExit(problem)
for history in set(re.findall(r"\]\((?:\.\./)+project/history/([\w.-]+\.md)\)", page)):
    if not (root / "docs/project/history" / history).is_file():
        raise SystemExit(f"benchmark threshold contract drift: {PAGE} cites a missing measure {history}")

# Self-tests: each divergent copy is rejected and names the file and the threshold.
for label, changed_page, changed_table, key in (
    ("scanner budget of the limits page", page.replace("`full` : 30 000 ms", "`full` : 31 000 ms", 1), table, "{'ci': 5000, 'full': 31000}"),
    ("redaction throughput", page, table.replace("au moins 1,0 Mio/s", "au moins 2,0 Mio/s", 1), "redaction-throughput"),
    ("redaction share", page, table.replace("| au moins 0,60 |", "| au moins 0,70 |", 1), "redaction-share"),
    ("heap ceiling", page, table.replace("au plus 48 Mio (`ci`)", "au plus 64 Mio (`ci`)", 1), "heap"),
    ("lucene floor", page, table.replace("| au moins 0,50 |", "| au moins 0,40 |", 1), "lucene"),
    ("git floor", page, table.replace("| au moins 0,20 |", "| au moins 0,10 |", 1), "git"),
):
    rejected = drift(changed_page, changed_table, workflows, applied)
    if not rejected or key not in rejected or not (PAGE in rejected or TABLE in rejected):
        raise SystemExit(f"benchmark threshold contract self-test: a divergent {label} was not rejected ({rejected!r})")
silent = dict(workflows, heap=workflows["heap"].replace("verify-benchmark-thresholds.py heap ", "verify-heap.py "))
rejected = drift(page, table, silent, applied)
if not rejected or WORKFLOWS["heap"] not in rejected:
    raise SystemExit("benchmark threshold contract self-test: a workflow that no longer verifies its bench was not rejected")
print("benchmark-threshold-contracts=PASS")
PY

# The unit tests of the benchmark threshold script run on every change of NEXUS CI and of
# .claude/scripts/contracts.sh, not only in the two dedicated benchmark workflows.
python3 -m unittest discover -s scripts/tests -p 'test_benchmark_thresholds.py'

# AUD-PRF-02: the documented default of NEXUS_OLLAMA_TIMEOUT_SECONDS is the one the provider applies.
python3 - <<'PY'
from pathlib import Path
import re

root = Path.cwd()
PROVIDER = "core/src/main/java/com/nexus/search/semantic/ollama/OllamaEmbeddingProvider.java"
PAGE = "docs/developer/semantic-search.md"


def drift(source: str, page: str):
    code = re.findall(r"DEFAULT_TIMEOUT\s*=\s*Duration\.ofSeconds\((\d+)\)", source)
    if len(code) != 1:
        return f"ollama timeout contract drift: {PROVIDER} must declare one DEFAULT_TIMEOUT in seconds"
    documented = re.findall(r"^NEXUS_OLLAMA_TIMEOUT_SECONDS\s+(\d+) par défaut", page, re.MULTILINE)
    if documented != code:
        return (
            f"ollama timeout contract drift: {PAGE} states the default of NEXUS_OLLAMA_TIMEOUT_SECONDS as "
            f"{documented or 'missing'}, {PROVIDER} applies {code[0]}"
        )
    return None


provider_source = (root / PROVIDER).read_text(encoding="utf-8")
semantic_page = (root / PAGE).read_text(encoding="utf-8")
problem = drift(provider_source, semantic_page)
if problem:
    raise SystemExit(problem)
# Self-tests: a divergent page value and a divergent code value are both rejected.
for label, changed_source, changed_page in (
    ("page value", provider_source, semantic_page.replace("TIMEOUT_SECONDS            120 par défaut", "TIMEOUT_SECONDS            60 par défaut", 1)),
    ("code value", re.sub(r"DEFAULT_TIMEOUT = Duration\.ofSeconds\(\d+\)", "DEFAULT_TIMEOUT = Duration.ofSeconds(90)", provider_source, 1), semantic_page),
):
    if (changed_source, changed_page) == (provider_source, semantic_page):
        raise SystemExit(f"ollama timeout contract self-test: {label} fixture not found")
    rejected = drift(changed_source, changed_page)
    if not rejected or "ollama timeout contract drift" not in rejected:
        raise SystemExit(f"ollama timeout contract self-test: a divergent {label} was not rejected ({rejected!r})")
print("ollama-timeout-contract=PASS")
PY

# AUD-PRF-01: the migration of the lower-case name indexes (V024) is documented with its recovery.
python3 - <<'PY'
from pathlib import Path

root = Path.cwd()
recovery = (root / "docs/developer/release-and-recovery.md").read_text(encoding="utf-8")
for needle in ("V024__index_symbols_by_lower_name.sql", "idx_symbols_lower_name", "idx_symbols_file_lower_name"):
    if needle not in recovery:
        raise SystemExit(f"documentation contract drift: docs/developer/release-and-recovery.md must contain {needle!r}")
print("lower-name-index-contract=PASS")
PY
