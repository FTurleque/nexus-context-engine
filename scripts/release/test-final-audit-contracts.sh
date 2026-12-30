#!/usr/bin/env bash
set -euo pipefail

fail() {
  echo "final-audit-contracts: $*" >&2
  exit 1
}

REST_SECURITY="adapters/rest-quarkus/src/main/java/com/nexus/api/NexusRestSecurity.java"
REST_GUARD="adapters/rest-quarkus/src/main/java/com/nexus/api/NexusRestExposureGuard.java"
REST_DOC="docs/developer/rest-api.md"

for stale in \
  'isStrongRemoteToken' \
  'MIN_REMOTE_TOKEN_ESTIMATED_ENTROPY_BITS' \
  'estimatedShannonEntropyBits'; do
  if grep -R -n --fixed-strings "$stale" adapters/rest-quarkus/src; then
    fail "obsolete REST token entropy identifier remains: $stale"
  fi
done

grep -q 'meetsRemoteTokenPolicy' "$REST_SECURITY" \
  || fail 'structural REST token policy is missing'
grep -q 'cryptographic entropy estimate' "$REST_SECURITY" \
  || fail 'REST token policy must explicitly reject entropy overclaiming'
grep -q 'CSPRNG' "$REST_GUARD" \
  || fail 'REST exposure guard must require CSPRNG generation guidance'
grep -q "ne mesure pas l'entropie cryptographique" "$REST_DOC" \
  || fail 'REST documentation must distinguish structural filtering from entropy'

# AUD-SEC-04: a loopback listener answers only loopback Host values and refuses
# non-loopback web origins, before resource matching, in trust-local and token loopback.
REST_LOOPBACK_FILTER="adapters/rest-quarkus/src/main/java/com/nexus/api/NexusRestLoopbackTransportFilter.java"
REST_EXPOSURE_DOC="docs/developer/rest-exposure-security.md"
test -f "$REST_LOOPBACK_FILTER" || fail 'loopback Host/Origin transport filter is missing'
grep -q '^@PreMatching$' "$REST_LOOPBACK_FILTER" \
  || fail 'loopback transport filter must run before resource matching'
grep -qF 'Set.of("127.0.0.1", "localhost", "[::1]")' "$REST_LOOPBACK_FILTER" \
  || fail 'loopback transport filter must compare Host literally against loopback names'
grep -q 'Response.Status.FORBIDDEN' "$REST_LOOPBACK_FILTER" \
  || fail 'loopback transport filter must refuse with 403'
grep -q 'NexusRestLoopbackTransportFilter' "$REST_DOC" \
  && grep -q 'NexusRestLoopbackTransportFilter' "$REST_EXPOSURE_DOC" \
  || fail 'loopback Host/Origin control must remain documented'
grep -q 'Residual browser risk of trust-local' "$REST_EXPOSURE_DOC" \
  && grep -q 'NEXUS_REST_ALLOWED_PROJECT_ROOTS' "$REST_EXPOSURE_DOC" \
  || fail 'trust-local browser risk and project-root allowlist recommendation must remain documented'

# Post-audit 2026-09-07: JDT LS must never start on an implicitly trusted repository.
JDT_PROCESS="core/src/main/java/com/nexus/index/jdt/BoundedJdtProcessBuilder.java"
grep -q 'NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS' "$JDT_PROCESS" \
  || fail 'JDT LS trusted-project allowlist is missing'
grep -q 'requireTrustedProjectDirectory' "$JDT_PROCESS" \
  || fail 'JDT LS must validate canonical project trust immediately before start'
grep -q 'NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS' docs/developer/jdt-language-server.md \
  || fail 'JDT LS trust boundary must remain documented'
grep -q 'NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS' scripts/compare-jdt.ps1 \
  || fail 'real JDT qualification must exercise the trusted-project boundary'

# Post-audit 2026-09-07: decoded code-intelligence metadata is bounded independently
# from transport size, and SCIP transport configuration may only tighten the ceilings.
METADATA_POLICY="core/src/main/java/com/nexus/index/CodeIntelligenceMetadataPolicy.java"
SNAPSHOT="core/src/main/java/com/nexus/index/CodeIntelligenceSnapshot.java"
SCIP_LIMITS="core/src/main/java/com/nexus/index/scip/ScipIndexLimits.java"
for needle in \
  'MAX_SNAPSHOT_SYMBOLS = 100_000' \
  'MAX_SNAPSHOT_RELATIONS = 250_000' \
  'MAX_SNAPSHOT_METADATA_UTF8_BYTES = 64L * 1024L * 1024L'; do
  grep -q --fixed-strings "$needle" "$METADATA_POLICY" \
    || fail "decoded code-intelligence metadata contract drift: missing $needle"
done
grep -q 'validateSnapshotInput' "$SNAPSHOT" \
  || fail 'snapshot must validate decoded metadata before canonicalization'
grep -q 'MAX_CONFIGURABLE_INDEX_BYTES = DEFAULT_MAX_INDEX_BYTES' "$SCIP_LIMITS" \
  || fail 'SCIP index transport ceiling must not be expandable through environment'
grep -q 'MAX_CONFIGURABLE_MESSAGE_BYTES = DEFAULT_MAX_MESSAGE_BYTES' "$SCIP_LIMITS" \
  || fail 'SCIP message transport ceiling must not be expandable through environment'
grep -q 'métadonnées UTF-8 cumulées/snapshot' docs/developer/code-intelligence.md \
  || fail 'decoded metadata ceiling must remain documented'

# Post-audit 2026-09-07: Windows ACL inspection covers every sensitive path,
# system principals are resolved from well-known SIDs and compared exactly, and
# operators can require fail-closed privacy without relying on translated names.
PRIVATE_STORAGE="core/src/main/java/com/nexus/security/PrivateStoragePolicy.java"
WINDOWS_PRINCIPALS="core/src/main/java/com/nexus/security/WindowsStoragePrincipals.java"
grep -q 'canonicalCurrentUserPrincipal' "$PRIVATE_STORAGE" \
  || fail 'Windows ACL inspection must resolve the current principal canonically'
grep -q 'trustedSystemNames.contains(principal)' "$PRIVATE_STORAGE" \
  || fail 'Windows trusted system principals must be compared exactly after SID resolution'
for sid in 'S-1-5-18' 'S-1-5-32-544' 'S-1-3-0'; do
  grep -q --fixed-strings "$sid" "$WINDOWS_PRINCIPALS" \
    || fail "Windows well-known principal SID must remain pinned: $sid"
done
grep -q 'getUserPrincipalLookupService' "$WINDOWS_PRINCIPALS" \
  || fail 'Windows well-known SIDs must resolve through the filesystem principal lookup service'
grep -q 'NEXUS_REQUIRE_PRIVATE_STORAGE' "$PRIVATE_STORAGE" \
  || fail 'private storage fail-closed opt-in is missing'
grep -q 'enforceAclPrivacy' "$PRIVATE_STORAGE" \
  || fail 'private storage ACL enforcement must remain centralized'
if grep -q 'endsWith("\\\\ADMINISTRATORS")' "$PRIVATE_STORAGE" "$WINDOWS_PRINCIPALS"; then
  fail 'suffix-based Administrators trust must not return'
fi
if grep -q 'endsWith("\\\\" + currentUser)' "$PRIVATE_STORAGE" "$WINDOWS_PRINCIPALS"; then
  fail 'suffix-based current-user ACL trust must not return'
fi

# On filesystems without SecureDirectoryStream, fallback path identity is captured
# before open and revalidated after open so visible component replacement fails closed.
SAFE_FILE_IO="core/src/main/java/com/nexus/security/SafeFileIO.java"
grep -q 'captureFallbackPathSnapshot' "$SAFE_FILE_IO" \
  || fail 'fallback filesystem identity snapshot is missing'
grep -q 'revalidateFallbackPathSnapshot' "$SAFE_FILE_IO" \
  || fail 'fallback filesystem identity must be revalidated after open'
grep -q 'attributes.fileKey()' "$SAFE_FILE_IO" \
  || fail 'fallback filesystem revalidation must use provider identity when available'

# Post-audit 2026-09-10: task-context materialization must be bounded by physical
# operations and elapsed time in addition to cumulative bytes. A corpus of empty
# files must never bypass the work budget.
MATERIALIZATION_LIMITS="core/src/main/java/com/nexus/context/ContextMaterializationLimits.java"
MATERIALIZATION_BUDGET="core/src/main/java/com/nexus/context/ContextMaterializationBudget.java"
for needle in \
  'NEXUS_MAX_CONTEXT_MATERIALIZATION_BYTES' \
  'NEXUS_MAX_CONTEXT_MATERIALIZATION_FILES' \
  'NEXUS_MAX_CONTEXT_MATERIALIZATION_MILLIS' \
  'DEFAULT_MAX_OPENED_FILES = 10_000' \
  'DEFAULT_MAX_DURATION_MILLIS = 30_000L'; do
  grep -q --fixed-strings "$needle" "$MATERIALIZATION_LIMITS" \
    || fail "context materialization hardening contract drift: missing $needle"
done
grep -q 'consumeOpen(path)' "$MATERIALIZATION_BUDGET" \
  || fail 'context materialization must charge every physical file-open attempt'
grep -q 'checkpoint(path)' "$MATERIALIZATION_BUDGET" \
  || fail 'context materialization must enforce an elapsed-time deadline'
grep -q 'NEXUS_MAX_CONTEXT_MATERIALIZATION_FILES' docs/developer/context-building.md \
  || fail 'materialization file-open ceiling must remain documented'
grep -q 'NEXUS_MAX_CONTEXT_MATERIALIZATION_MILLIS' docs/developer/context-building.md \
  || fail 'materialization deadline must remain documented'

# Post-audit 2026-09-07: the provider circuit breaker check/start transition is
# linearized against timeout quarantine; the historical stale-check race must not return.
EXTERNAL_RUNNER="core/src/main/java/com/nexus/index/service/ExternalTaskRunner.java"
grep -q 'ReentrantReadWriteLock' "$EXTERNAL_RUNNER" \
  || fail 'external provider circuit breaker must use a linearization lock'
grep -q 'CIRCUIT_LOCK_STRIPES = 128' "$EXTERNAL_RUNNER" \
  || fail 'external provider circuit breaker lock striping contract drift'
grep -q 'startLock.lock()' "$EXTERNAL_RUNNER" \
  || fail 'external provider start must participate in the circuit lock'
grep -q 'timeoutLock.lock()' "$EXTERNAL_RUNNER" \
  || fail 'timeout quarantine must participate in the circuit lock'

# Real semantic quality is expensive, so it runs on semantic-surface PRs plus a
# periodic/manual cadence. Every run must qualify the exact head with pinned runtime
# and a stable expected model manifest prefix.
SEMANTIC_WORKFLOW=".github/workflows/semantic-search-qualification.yml"
test -f "$SEMANTIC_WORKFLOW" || fail 'real semantic qualification workflow is missing'
grep -q '^  pull_request:$' "$SEMANTIC_WORKFLOW" \
  || fail 'semantic changes must trigger real qualification on pull request'
grep -q 'NEXUS_HEAD_SHA:' "$SEMANTIC_WORKFLOW" \
  || fail 'semantic qualification must resolve an exact head SHA'
grep -q 'Verify exact checkout' "$SEMANTIC_WORKFLOW" \
  || fail 'semantic qualification must verify its exact checkout'
grep -q "OLLAMA_VERSION: '0.33.3'" "$SEMANTIC_WORKFLOW" \
  || fail 'real semantic qualification must use the repository-pinned Ollama version'
grep -q "OLLAMA_MODEL_ID_PREFIX: 'ac6da0dfba84'" "$SEMANTIC_WORKFLOW" \
  || fail 'real semantic qualification must lock the expected model manifest prefix'
grep -q 'RealSemanticSearchBenchmarkTest' "$SEMANTIC_WORKFLOW" \
  || fail 'real semantic qualification must execute the real retrieval benchmark'
grep -q 'Enforce semantic quality floor' "$SEMANTIC_WORKFLOW" \
  || fail 'real semantic qualification must enforce a regression floor'
grep -q 'Summarize embedding throughput' "$SEMANTIC_WORKFLOW" \
  || fail 'real semantic qualification must retain measured embedding throughput'
# BE-0090: reduced `pr` corpus bounded at 45 minutes on pull requests, `full` corpus
# bounded at 180 minutes on main after merge, never cancelled outside pull requests,
# and not required by release.yml.
grep -qF "timeout-minutes: \${{ github.event_name == 'pull_request' && 45 || 180 }}" "$SEMANTIC_WORKFLOW" \
  && grep -q 'budget de \*\*45 minutes\*\* pour le corpus `pr`' docs/developer/ci-and-supply-chain.md \
  && grep -q 'budget de \*\*180 minutes\*\* pour le corpus `full`' docs/developer/ci-and-supply-chain.md \
  || fail 'real semantic qualification time budget per corpus must stay documented with its measurements'
grep -qF "SEMANTIC_CORPUS: \${{ github.event_name == 'pull_request' && 'pr' || inputs.corpus || 'full' }}" "$SEMANTIC_WORKFLOW" \
  || fail 'pull requests must run the pr corpus and other events the full corpus by default'
grep -qF -- '-Dnexus.semantic.realBenchmark.corpus="$SEMANTIC_CORPUS"' "$SEMANTIC_WORKFLOW" \
  || fail 'the selected corpus must reach RealSemanticSearchBenchmarkTest'
python3 - "$SEMANTIC_WORKFLOW" .github/workflows/release.yml <<'PY'
import re
import sys
from pathlib import Path


def block(text: str, key: str) -> str:
    match = re.search(rf"^  {key}:\n((?:(?:    |\s*\n).*\n?)*)", text, re.MULTILINE)
    return match.group(1) if match else ""


workflow = Path(sys.argv[1]).read_text(encoding="utf-8")
push = block(workflow, "push")
pull = block(workflow, "pull_request")
if "      - main\n" not in push or "    paths:\n" not in push:
    raise SystemExit("final-audit-contracts: the full corpus must run on push to main, filtered by the watched paths")
def watched(section: str) -> list[str]:
    paths = re.search(r"^    paths:\n((?:      - .*\n?)+)", section, re.MULTILINE)
    return paths.group(1).split() if paths else []


if not watched(push) or watched(push) != watched(pull):
    raise SystemExit("final-audit-contracts: push and pull_request must watch the same paths")
concurrency = workflow.split("\nconcurrency:\n", 1)[-1].split("\n\n", 1)[0]
if "|| github.sha }}" not in concurrency or "cancel-in-progress: ${{ github.event_name == 'pull_request' }}" not in concurrency:
    raise SystemExit("final-audit-contracts: runs outside pull requests must be grouped by SHA and never cancelled")

release = Path(sys.argv[2]).read_text(encoding="utf-8")
publish = release.split("\n  publish:\n", 1)
if len(publish) != 2:
    raise SystemExit("final-audit-contracts: release.yml publish job not found")
job = re.split(r"\n  [a-z0-9_-]+:\n", publish[1], maxsplit=1)[0]
needs = re.search(r"^    needs:(.*(?:\n      - .*)*)", job, re.MULTILINE)
if needs is None:
    raise SystemExit("final-audit-contracts: release.yml publish job has no needs")
needed = set(re.findall(r"[A-Za-z0-9_-]+", needs.group(1)))
semantic_jobs = set(re.findall(
    r"^  ([A-Za-z0-9_-]+):\n(?:    .*\n)*?    uses: \./\.github/workflows/semantic-search-qualification\.yml",
    release,
    re.MULTILINE))
if needed & (semantic_jobs | {"semantic-search", "semantic-search-qualification", "real-ollama"}):
    raise SystemExit("final-audit-contracts: BE-0090 keeps the real semantic qualification out of publish needs")
PY
grep -q 'BE-0090' docs/developer/semantic-search.md \
  && grep -q "La release n'exige pas la qualification sémantique réelle" docs/developer/semantic-search.md \
  || fail 'docs/developer/semantic-search.md must state the release rule of BE-0090'
grep -Eq '^ollama\.0\.33\.3\.linux-amd64\.sha256=[0-9a-f]{64}$' config/tool-integrity.properties \
  || fail 'Ollama qualification checksum anchor is missing'

# AUD-TST-09: every opt-in measurement test of src/test has an automated launcher,
# and its status is documented in docs/developer/ci-and-supply-chain.md.
MEASUREMENT_WORKFLOW=".github/workflows/measurement-tools.yml"
for launcher in \
  "$MEASUREMENT_WORKFLOW:MinosRealIntegrationTest:validate-minos-integration.ps1" \
  "$MEASUREMENT_WORKFLOW:LargeScaleSearchBaselineTest:LargeScaleSearchBaselineTest" \
  "$MEASUREMENT_WORKFLOW:SmallDeltaIndexingBaselineTest:SmallDeltaIndexingBaselineTest" "$MEASUREMENT_WORKFLOW:ContextRedactionCostBenchmarkTest:-Dtest=ContextRedactionCostBenchmarkTest" ".github/workflows/search-quality.yml:RepositoryReferenceCorpusTest:bash scripts/compare-search-quality.sh" \
  "$SEMANTIC_WORKFLOW:SemanticSearchBenchmarkTest:SemanticSearchBenchmarkTest" \
  "$SEMANTIC_WORKFLOW:RealSemanticRetrievalDiagnosticTest:RealSemanticRetrievalDiagnosticTest" \
  ".github/workflows/redaction-throughput-benchmark.yml:RedactionThroughputBenchmarkTest:-Dtest=RedactionThroughputBenchmarkTest" \
  ".github/workflows/indexing-heap-benchmark.yml:IndexingHeapPeakBenchmarkTest:-Dtest=IndexingHeapPeakBenchmarkTest"; do
  IFS=: read -r workflow test_class needle <<< "$launcher"
  grep -qF -- "$needle" "$workflow" \
    || fail "$test_class must be launched by $workflow"
  grep -qF "\`$test_class\`" docs/developer/ci-and-supply-chain.md \
    || fail "$test_class launcher status must be documented in docs/developer/ci-and-supply-chain.md"
done
grep -qF -- '-Dtest=MinosRealIntegrationTest' scripts/validate-minos-integration.ps1 \
  || fail 'validate-minos-integration.ps1 must run MinosRealIntegrationTest'

# Vector API remains a measured non-adoption decision. It must not silently enter
# production launchers until a new same-runner qualification changes that decision.
grep -q -- '--add-modules=jdk.incubator.vector' docs/developer/runtime-flags-qualification.md \
  || fail 'Vector API comparison contract must remain documented'
grep -q "n'est pas activé par défaut" docs/developer/runtime-flags-qualification.md \
  || fail 'Vector API non-adoption decision must remain explicit'
if grep -q -- '--add-modules=jdk.incubator.vector' distribution/bin/nexus distribution/bin/nexus.cmd; then
  fail 'Vector API must not be enabled in production launchers without a new measured decision'
fi

governance_docs=(
  docs/project/governance/ROADMAP.md
  docs/architecture/overview.md
  docs/architecture/risks/register.md
  docs/architecture/arc42/07-vue-deploiement.md
  docs/architecture/arc42/10-exigences-qualite.md
  docs/architecture/arc42/11-risques-dette.md
  docs/developer/README.md
  docs/developer/architecture-implementation.md
  docs/developer/branch-governance.md
  docs/developer/ci-and-supply-chain.md
  docs/developer/current-limitations.md
)

obsolete_solo_governance='#199|#202|required_approving_review_count|strict_required_status_checks_policy=false'
obsolete_solo_governance+='|resynchroniser une PR avec sa base'

for path in "${governance_docs[@]}"; do
  if grep -Eq 'protected=false|#130 (reste|demeure).*(ouvert|non satisfait)|NXA3-14.*reste.*ouvert' "$path"; then
    fail "stale develop governance state remains in $path"
  fi
  if grep -Eq "$obsolete_solo_governance" "$path"; then
    fail "obsolete solo-maintainer governance finding remains in $path"
  fi
done

grep -q 'un seul mainteneur' docs/developer/branch-governance.md \
  || fail 'branch governance must document the current solo-maintainer model'
grep -q 'ne doivent donc pas remonter' docs/developer/branch-governance.md \
  || fail 'branch governance must prevent obsolete approval findings from resurfacing'
grep -q 'Le ruleset actif `Protect main` cible `main`' docs/architecture/risks/register.md \
  || fail 'risk register must record the effective main protection state'

# --- Sprint 9 : secrets-signature (AUD-DEP-21, AUD-SEC-06, AUD-DEP-03) ---
# AUD-DEP-21: reusable workflows only receive the secrets they declare.
if grep -R -n -E '^[[:space:]]*secrets:[[:space:]]*inherit([[:space:]]|$)' .github/workflows; then
  fail 'secrets: inherit is forbidden in .github/workflows (pass declared secrets by name)'
fi
# AUD-SEC-06 / AUD-DEP-03: Authenticode material is confined to the two signing steps, never on
# pull_request, never published to GITHUB_ENV; publication and release signing use `release`.
python3 - <<'PY' || fail 'Authenticode signing confinement or release environment contract drift'
import re
import sys

def fail(message):
    print(f"secrets-signature: {message}", file=sys.stderr)
    sys.exit(1)

def job_block(lines, job):
    start = next((i for i, line in enumerate(lines) if line.rstrip() == f"  {job}:"), None)
    if start is None:
        fail(f"job {job} not found")
    end = next((i for i in range(start + 1, len(lines)) if re.match(r"^  \S", lines[i])), len(lines))
    return lines[start:end]

installer = open(".github/workflows/windows-installer.yml", encoding="utf-8").read().splitlines()
job = job_block(installer, "windows-installer")
steps_at = next((i for i, line in enumerate(job) if line.rstrip() == "    steps:"), None)
if steps_at is None:
    fail("windows-installer job has no steps")
if any("secrets." in line for line in job[:steps_at]):
    fail("job-level configuration of windows-installer must not reference secrets")
if not any(line.strip() == "name: ${{ inputs.require_authenticode && 'release' || '' }}" for line in job[:steps_at]):
    fail("windows-installer must run in the release environment when require_authenticode is set")

signing_steps = {"Build self-contained Windows distribution", "Build production installer"}
current_step = None
references = {}
for line in job[steps_at:]:
    match = re.match(r"^      - name: (.+)$", line)
    if match:
        current_step = match.group(1).strip()
    if "secrets." in line:
        if current_step not in signing_steps:
            fail(f"step '{current_step}' must not receive secrets")
        if "github.event_name != 'pull_request' && secrets.NEXUS_WINDOWS_SIGNING_PFX_" not in line:
            fail(f"secret reference in '{current_step}' is not excluded from pull_request: {line.strip()}")
        references[current_step] = references.get(current_step, 0) + 1
if references != {name: 2 for name in signing_steps}:
    fail(f"each signing step must map exactly the two PFX secrets: {references}")
if re.search(r"NEXUS_WINDOWS_SIGNING_PFX[^\n]*GITHUB_ENV|GITHUB_ENV[^\n]*NEXUS_WINDOWS_SIGNING_PFX", "\n".join(installer)):
    fail("the PFX path must never be published to GITHUB_ENV")

for script in ("scripts/release/sign-windows-artifact.ps1",
               "scripts/release/build-windows-distribution.ps1",
               "scripts/release/build-windows-installer.ps1"):
    if "GITHUB_ENV" in open(script, encoding="utf-8").read():
        fail(f"{script} must not write to GITHUB_ENV")
signer = open("scripts/release/sign-windows-artifact.ps1", encoding="utf-8").read()
if not re.search(r"finally\s*\{[^}]*Remove-Item -LiteralPath \$materialRoot -Recurse -Force", signer):
    fail("sign-windows-artifact.ps1 must erase the decoded PFX in a finally block")

release = open(".github/workflows/release.yml", encoding="utf-8").read().splitlines()
if not any(line.rstrip() == "    environment: release" for line in job_block(release, "publish")):
    fail("the publish job must declare environment: release")
caller = job_block(release, "windows-installer")
if not any(line.strip() == "require_authenticode: false" for line in caller):
    fail("release.yml publishes unsigned Windows assets: require_authenticode must be false")
if any(line.strip().startswith("secrets:") or "NEXUS_WINDOWS_SIGNING_PFX" in line for line in caller):
    fail("release.yml must not pass any secret to windows-installer.yml")
PY

# --- Sprint 9 : attest-prerelease (AUD-DEP-09, AUD-DEP-02) ---
# AUD-DEP-09: the publish job attests the Windows ZIP and setup.exe by subject-path with the
# same pinned actions/attest as the image, then verifies them before any asset upload.
release_wf=.github/workflows/release.yml
attest_pins="$(grep -Eo 'uses: actions/attest@[0-9a-f]{40} # v[0-9.]+' "$release_wf" | sort -u)"
[[ -n "$attest_pins" && "$(printf '%s\n' "$attest_pins" | wc -l)" -eq 1 ]] \
  || fail 'release.yml must pin every actions/attest step to one single SHA'
grep -Eq 'subject-path: target/windows-release/\*\*/nexus-context-engine-\*-windows-x64\.zip' "$release_wf" \
  || fail 'release.yml must attest the Windows ZIP by subject-path'
grep -Eq 'subject-path: target/windows-release/\*\*/NEXUS-\*-windows-x64-setup\.exe' "$release_wf" \
  || fail 'release.yml must attest the Windows setup.exe by subject-path'
grep -Fq 'gh attestation verify "$asset"' "$release_wf" \
  || fail 'release.yml must verify the Windows asset attestations'
step_line() {
  local line
  line="$(grep -nF -- "- name: $1" "$release_wf" | head -n 1 | cut -d: -f1)"
  [[ -n "$line" ]] || fail "publish step missing: $1"
  printf '%s\n' "$line"
}
zip_attest="$(step_line 'Attest Windows portable ZIP provenance')"
setup_attest="$(step_line 'Attest Windows setup.exe provenance')"
attest_verify="$(step_line 'Verify Windows asset attestations before upload')"
asset_upload="$(step_line 'Publish or resume immutable GitHub Release assets')"
latest_move="$(step_line 'Move latest only after immutable publication attestations and release assets')"
(( zip_attest < attest_verify && setup_attest < attest_verify && attest_verify < asset_upload && asset_upload < latest_move )) \
  || fail 'Windows attestations must be verified before the asset upload and before latest'
# The verification step is blocking: no condition and no continue-on-error until the upload step.
if sed -n "${attest_verify},${asset_upload}p" "$release_wf" | grep -Eq '^ {8}(if|continue-on-error):'; then
  fail 'attestation verification must be unconditional and blocking'
fi

# AUD-DEP-02: a vX.Y.Z-rc.N tag publishes a GitHub pre-release and never moves latest.
grep -Fq -- '-rc\.[1-9][0-9]*' scripts/release/validate-release-tag.sh \
  || fail 'validate-release-tag.sh must accept vX.Y.Z-rc.N pre-release tags'
grep -Fq -- '--prerelease --latest=false' scripts/release/publish-github-release-assets.sh \
  || fail 'publish-github-release-assets.sh must create pre-releases outside latest'
grep -Fq 'NEXUS_PRERELEASE: ${{ steps.channel.outputs.prerelease }}' "$release_wf" \
  || fail 'release.yml latest step must read the validated release channel'
grep -Fq 'latest is left unchanged' "$release_wf" \
  || fail 'release.yml must leave latest unchanged for a pre-release tag'

# --- Sprint 9 : maven-build (AUD-DEP-05, AUD-DEP-06, AUD-DEP-07) ---
python3 - <<'PY' || fail 'Sprint 9 maven-build contract drift (see message above)'
import re
import sys
import xml.etree.ElementTree as ET

NS = {"m": "http://maven.apache.org/POM/4.0.0"}
pom = ET.parse("pom.xml").getroot()


def drift(message):
    print(f"final-audit-contracts: {message}", file=sys.stderr)
    sys.exit(1)


props = pom.find("m:properties", NS)
timestamp = props.findtext("m:project.build.outputTimestamp", default="", namespaces=NS).strip()
if not re.fullmatch(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z", timestamp):
    drift("pom.xml must pin project.build.outputTimestamp as an ISO-8601 UTC instant (AUD-DEP-05)")

managed = {}
for plugin in pom.findall("m:build/m:pluginManagement/m:plugins/m:plugin", NS):
    managed[plugin.findtext("m:artifactId", namespaces=NS)] = plugin.findtext("m:version", default="", namespaces=NS)
for artifact in (
    "maven-clean-plugin",
    "maven-resources-plugin",
    "maven-jar-plugin",
    "maven-install-plugin",
    "maven-deploy-plugin",
    "maven-site-plugin",
):
    version = managed.get(artifact, "")
    if not re.fullmatch(r"\$\{[A-Za-z0-9.-]+\}", version):
        drift(f"pluginManagement must pin {artifact} through a version property (AUD-DEP-06)")
    value = props.findtext(f"m:{version[2:-1]}", default="", namespaces=NS).strip()
    if not re.fullmatch(r"\d+(\.\d+)+", value):
        drift(f"{artifact} must use a stable release version, got {value!r} (AUD-DEP-06)")

rules = None
for plugin in pom.findall("m:build/m:plugins/m:plugin", NS):
    if plugin.findtext("m:artifactId", namespaces=NS) == "maven-enforcer-plugin":
        rules = plugin.find("m:executions/m:execution/m:configuration/m:rules", NS)
if rules is None:
    drift("maven-enforcer-plugin rules are missing from pom.xml")
if rules.findtext("m:requireMavenVersion/m:version", default="", namespaces=NS).strip() != "[3.10.0,)":
    drift("requireMavenVersion must follow the Maven wrapper: [3.10.0,) (AUD-DEP-06)")
for rule in ("requirePluginVersions", "requireUpperBoundDeps"):
    if rules.find(f"m:{rule}", NS) is None:
        drift(f"maven-enforcer-plugin must enforce {rule} (AUD-DEP-06)")

notices = None
for execution in pom.iter("{http://maven.apache.org/POM/4.0.0}execution"):
    if execution.findtext("m:id", namespaces=NS) == "aggregate-third-party-notices":
        notices = execution.find("m:configuration", NS)
if notices is None:
    drift("aggregate-third-party-notices execution is missing from pom.xml")
if notices.findtext("m:failOnBlacklist", default="", namespaces=NS).strip() != "true":
    drift("aggregate-third-party-notices must set failOnBlacklist=true (AUD-DEP-07)")
included = [e.text.strip() for e in notices.findall("m:includedLicenses/m:includedLicense", NS) if e.text and e.text.strip()]
if not included:
    drift("aggregate-third-party-notices must declare a non-empty includedLicenses list (AUD-DEP-07)")
merges = notices.findall("m:licenseMerges/m:licenseMerge", NS)
if not merges:
    drift("aggregate-third-party-notices must normalise licence labels through licenseMerges (AUD-DEP-07)")
for license_name in included:
    if not any(m.text and m.text.split("|")[0].strip() == license_name for m in merges):
        drift(f"whitelisted licence {license_name!r} must be the normalised label of a licenseMerge (AUD-DEP-07)")
PY
grep -q 'project.build.outputTimestamp' docs/developer/release-and-recovery.md \
  || fail 'release procedure must document the outputTimestamp update (AUD-DEP-05)'
grep -q 'requireUpperBoundDeps' .claude/skills/nexus-dependency-bump/SKILL.md \
  || fail 'nexus-dependency-bump must document the requireUpperBoundDeps failure (AUD-DEP-06)'
grep -q 'failOnBlacklist=true' docs/developer/ci-and-supply-chain.md \
  || fail 'ci-and-supply-chain must document the licence whitelist (AUD-DEP-07)'

# Workflows run Maven only through the verified wrapper: requireMavenVersion follows the
# wrapper, and a runner's preinstalled mvn is older.
if grep -R -n -E 'Get-Command mvn\b|command -v mvn\b|(^|[[:space:]&|;(])mvn(\.cmd)?[[:space:]]' .github/workflows; then
  fail 'workflows must call Maven through ./mvnw or .\mvnw.cmd, never an installed mvn'
fi

# --- Sprint 9 : version-from-pom (AUD-QUA-12) ---
# The product version is written only in the pom files. The Linux CI job and
# the Windows gate read it from pom.xml; tool versions (pinned actions, Maven
# wrapper distribution, CycloneDX spec) are not product versions and stay out
# of this check.
product_version="$(sed -n 's:^    <version>\([^<]*\)</version>.*:\1:p' pom.xml | head -n 1 | tr -d '\r')"
[[ -n "$product_version" ]] || fail 'unable to read the product version from pom.xml'
product_version_files=(
  .github/workflows/ci.yml
  scripts/validate-phase-6.ps1
)
for path in "${product_version_files[@]}"; do
  if grep -n -E 'nexus-context-engine-[0-9]+\.[0-9]+\.[0-9]+' "$path"; then
    fail "literal product version in a deliverable name in $path (read it from pom.xml)"
  fi
  if grep -n -F -w -- "$product_version" "$path" \
      | grep -v -E 'uses: [^@]+@[0-9a-f]{40}|apache-maven-[0-9]'; then
    fail "literal product version $product_version in $path (read it from pom.xml)"
  fi
  # Any other bare X.Y.Z (a former or future product version) is refused too;
  # tool versions are recognised by their context and stay allowed.
  if grep -n -E '(^|[^0-9A-Za-z./@+_-])[0-9]+\.[0-9]+\.[0-9]+(-[A-Za-z0-9.]+)?([^0-9A-Za-z.+_]|$)' "$path" \
      | grep -v -E 'uses: [^@]+@[0-9a-f]{40}|apache-maven-[0-9]|java-version:|specVersion|maven\.apache\.org/POM'; then
    fail "literal X.Y.Z version in $path (read the product version from pom.xml)"
  fi
done
grep -q 'NEXUS_VERSION=' .github/workflows/ci.yml \
  || fail 'Linux CI job must export the product version read from pom.xml'
grep -q 'rootPom.project.version' scripts/validate-phase-6.ps1 \
  || fail 'Windows gate must read the product version from pom.xml'

# --- Sprint 9 : adr-publication (AUD-DEP-02, tâche 9.2) ---
# The release publication policy ADR completes GEN-0031 and stays referenced by the
# immutable release publishing guide and by both ADR indexes.
PUBLICATION_ADR_NAME="SEC-0068-publier-les-releases-depuis-un-environnement-protege-avec-des-assets-attestes.md"
PUBLICATION_ADR="docs/architecture/adr/$PUBLICATION_ADR_NAME"
[[ -f "$PUBLICATION_ADR" ]] \
  || fail 'release publication policy ADR SEC-0068 is missing'
grep -q -- '- Complète : \[GEN-0031\]' "$PUBLICATION_ADR" \
  || fail 'SEC-0068 must complete GEN-0031'
for needle in 'environment: release' 'subject-path' 'gh attestation verify' 'vX.Y.Z-rc.N' 'secrets: inherit'; do
  grep -q --fixed-strings "$needle" "$PUBLICATION_ADR" \
    || fail "SEC-0068 publication policy drift: missing $needle"
done
for index in docs/architecture/adr/README.md docs/architecture/arc42/09-decisions.md docs/developer/immutable-release-publishing.md; do
  grep -q --fixed-strings "$PUBLICATION_ADR_NAME" "$index" \
    || fail "SEC-0068 must be referenced from $index"
done
# --- Fin Sprint 9 : adr-publication ---

# GEN-0089: main is the only integration branch; no workflow or Dependabot entry targets develop.
develop_refs="$(grep -rnw 'develop' .github || true)"
if [[ -n "$develop_refs" ]]; then
  fail ".github/ must not target the develop branch (GEN-0089): $develop_refs"
fi

# --- Sprint 15 : release-latest-apres-immuable (AUD-DEP-38) ---
# Every release is published outside latest (make_latest defaults to true on publication), and
# only an immutable final release is then marked latest, after the immutable read.
publish_script=scripts/release/publish-github-release-assets.sh
grep -Fq -- 'gh release edit "$TAG" --draft=false --latest=false' "$publish_script" \
  || fail 'publish-github-release-assets.sh must publish releases outside latest (--draft=false --latest=false)'
immutable_read_line="$(grep -nF -- "--jq '.immutable'" "$publish_script" | head -n 1 | cut -d: -f1)"
latest_mark_line="$(grep -nF -- 'gh release edit "$TAG" --latest >' "$publish_script" | head -n 1 | cut -d: -f1)"
[[ -n "$immutable_read_line" && -n "$latest_mark_line" ]] \
  || fail 'publish-github-release-assets.sh must read immutable and then mark the release latest'
(( immutable_read_line < latest_mark_line )) \
  || fail 'publish-github-release-assets.sh must mark latest only after the immutable read'
# --- Fin Sprint 15 : release-latest-apres-immuable ---

# --- Runtime jlinké et REST Windows ---
# The jlinked runtime must carry the modules the Quarkus fast-jar needs (jdeps never reads it), and
# the distribution build must boot rest/quarkus-run.jar on that runtime before the ZIP is produced.
dist_script=scripts/release/build-windows-distribution.ps1
grep -Fq -- "\$modules = @('java.se', 'jdk.crypto.ec', 'jdk.management', 'jdk.unsupported', 'jdk.zipfs')" "$dist_script" \
  || fail "$dist_script must root jdk.management and jdk.zipfs in the jlinked runtime"
smoke_line="$(grep -nF -- 'Invoke-NexusRestRuntimeSmoke -DistributionRoot' "$dist_script" | head -n 1 | cut -d: -f1)"
zip_line="$(grep -nF -- 'New-PortableZip -SourceDirectory' "$dist_script" | head -n 1 | cut -d: -f1)"
[[ -n "$smoke_line" && -n "$zip_line" ]] \
  || fail "$dist_script must run the REST runtime smoke and build the portable ZIP"
(( smoke_line < zip_line )) \
  || fail "$dist_script must boot the REST adapter on the jlinked runtime before building the ZIP"
for needle in '/q/health/live' '/api/v1/projects' 'jvm_gc_' '/search' '-Dquarkus.http.host=127.0.0.1' \
    "SetEnvironmentVariable(\$name, \$null, 'Process')" 'NEXUS_REST_API_TOKEN' 'NEXUS_REST_TRUST_LOCAL' \
    'Listening on: http://127.0.0.1:' 'Address already in use' 'ConvertTo-NexusProcessArgument'; do
  grep -Fq -- "$needle" "$dist_script" \
    || fail "$dist_script REST runtime smoke must check $needle"
done
# --- Fin Runtime jlinké et REST Windows ---

# --- Bancs de mémoire et de débit exigés par la release (AUD-DEP-06) ---
# Both benchmarks run on the pull requests that touch what they measure, and publish needs them.
# The check proves itself on copies that lack one requirement at a time.
python3 - <<'PY' || fail 'memory and redaction benchmarks must gate pull requests and publish'
import re
import sys
from pathlib import Path

WORKFLOWS = Path(".github/workflows")
SOURCES = "core/src/main/java/com/nexus/"
WATCHED = {
    "indexing-heap-benchmark": [SOURCES + "index/**", SOURCES + "search/**", SOURCES + "security/**",
                                SOURCES + "persistence/sqlite/**"],
    "redaction-throughput-benchmark": [SOURCES + "security/**"],
}


VERIFIED = {
    "indexing-heap-benchmark": ("heap", "indexing-heap-benchmark"),
    "redaction-throughput-benchmark": ("redaction", "redaction-throughput-benchmark"),
}


def block(text, key, indent):
    match = re.search(rf"^{indent}{key}:\n((?:{indent} .*\n|[ ]*\n)*)", text, re.MULTILINE)
    return match.group(1) if match else ""


def steps(text):
    return re.split(r"^(?=      - )", text, flags=re.MULTILINE)[1:]


def problems(release, benchmarks):
    found = []
    if re.search(r"^    if:", block(release, "publish", "  "), re.MULTILINE):
        found.append("publish must have no condition")
    needs = re.findall(r"^      - (\S+)$", block(block(release, "publish", "  "), "needs", "    "), re.MULTILINE)
    for name, paths in WATCHED.items():
        job = block(release, name, "  ")
        if f"    uses: ./.github/workflows/{name}.yml\n" not in job:
            found.append(f"release.yml must call {name}.yml")
        if "    needs: validate-release\n" not in job:
            found.append(f"{name} must wait for validate-release")
        if "    permissions:\n      contents: read\n" not in job or "secrets" in job or ": write" in job:
            found.append(f"{name} must run with contents: read and no secret")
        if re.search(r"^    if:", job, re.MULTILINE):
            found.append(f"{name} must have no condition in release.yml")
        if re.search(r"^    if:", block(benchmarks[name], "benchmark", "  "), re.MULTILINE):
            found.append(f"{name}.yml benchmark job must have no condition")
        if "continue-on-error" in benchmarks[name]:
            found.append(f"{name}.yml must not use continue-on-error")
        for role, command in (("benchmark", "./mvnw "), ("verification", "python3 scripts/verify-benchmark-thresholds.py ")):
            matching = [step for step in steps(benchmarks[name]) if command in step]
            if len(matching) != 1:
                found.append(f"{name}.yml must have one {role} step")
            elif re.search(r"^(?:      - |        )if:", matching[0], re.MULTILINE):
                found.append(f"{name}.yml {role} step must have no condition")
        kind, report = VERIFIED[name]
        if f"        run: python3 scripts/verify-benchmark-thresholds.py {kind} target/{report}.json\n" not in benchmarks[name]:
            found.append(f"{name}.yml must run the threshold script alone on target/{report}.json")
        if name not in needs:
            found.append(f"publish must need {name}")
        triggers = block(benchmarks[name], "on", "")
        if "  workflow_call:\n" not in triggers:
            found.append(f"{name}.yml must be callable (workflow_call)")
        pull_request = block(triggers, "pull_request", "  ")
        for path in paths:
            if f"      - '{path}'\n" not in pull_request:
                found.append(f"{name}.yml must watch {path} on pull requests")
        if "${{ github.workflow }}" not in block(benchmarks[name], "concurrency", ""):
            found.append(f"{name}.yml concurrency group must contain github.workflow")
    return found


release = (WORKFLOWS / "release.yml").read_text(encoding="utf-8")
benchmarks = {name: (WORKFLOWS / f"{name}.yml").read_text(encoding="utf-8") for name in WATCHED}
found = problems(release, benchmarks)
if found:
    sys.exit("release-benchmarks: " + "; ".join(found))

def must_refuse(changed_release, changed_benchmarks, expected):
    if (changed_release, changed_benchmarks) == (release, benchmarks):
        sys.exit(f"release-benchmarks self-test: nothing changed for '{expected}'")
    refused = problems(changed_release, changed_benchmarks)
    if refused != [expected]:
        sys.exit(f"release-benchmarks self-test: expected '{expected}', got {refused}")


must_refuse(release.replace("  publish:\n", "  publish:\n    if: always()\n"), benchmarks, "publish must have no condition")
for name in WATCHED:
    text = benchmarks[name]
    must_refuse(release.replace(f"  {name}:\n", f"  {name}:\n    if: false\n"), benchmarks,
                f"{name} must have no condition in release.yml")
    must_refuse(release, dict(benchmarks, **{name: text.replace("    timeout-minutes:", "    continue-on-error: true\n    timeout-minutes:")}),
                f"{name}.yml must not use continue-on-error")
    must_refuse(release, dict(benchmarks, **{name: text.replace("  benchmark:\n", "  benchmark:\n    if: false\n")}),
                f"{name}.yml benchmark job must have no condition")
    kind, report = VERIFIED[name]
    must_refuse(release, dict(benchmarks, **{name: text.replace(f"{kind} target/{report}.json\n", f"{kind} target/{report}.json || true\n")}),
                f"{name}.yml must run the threshold script alone on target/{report}.json")
    for role, title in (("benchmark", "      - name: Run "), ("verification", "      - name: Verify ")):
        conditional = re.sub(rf"^({title}.*\n)", r"\1        if: github.event_name == 'schedule'\n", text, flags=re.MULTILINE)
        must_refuse(release, dict(benchmarks, **{name: conditional}), f"{name}.yml {role} step must have no condition")

for name, paths in WATCHED.items():
    without_need = problems(release.replace(f"      - {name}\n", ""), benchmarks)
    if without_need != [f"publish must need {name}"]:
        sys.exit(f"release-benchmarks self-test: a publish job without {name} gives {without_need}")
    without_job = problems(release.replace(f"  {name}:\n", "  other:\n"), benchmarks)
    if f"release.yml must call {name}.yml" not in without_job:
        sys.exit(f"release-benchmarks self-test: a release without the {name} job gives {without_job}")
    for path in paths:
        amputated = dict(benchmarks, **{name: benchmarks[name].replace(f"      - '{path}'\n", "")})
        if problems(release, amputated) != [f"{name}.yml must watch {path} on pull requests"]:
            sys.exit(f"release-benchmarks self-test: {name}.yml without {path} is not refused")
PY
# --- Fin Bancs de mémoire et de débit exigés par la release ---

# --- Jeu de requêtes tardives hors CI (semantic-search-qualification) ---
# The late query set is measured on demand only: no workflow selects a query set.
# grep exits with 1 when nothing matches; 2 means that it could not read the directory.
selects_late_queries() {
  local status=0
  grep -rnF 'nexus.semantic.realBenchmark.queries' "$1" || status=$?
  [[ "$status" -le 1 ]] || fail "cannot search $1 for the late query set"
  return "$status"
}
late_probe="$(mktemp -d)"
printf '%s\n' '-Dnexus.semantic.realBenchmark.queries=late' > "$late_probe/workflow.yml"
selects_late_queries "$late_probe" > /dev/null || fail 'self-test: a workflow that selects the late queries must be found'
rm -r -- "$late_probe"
if selects_late_queries .github; then
  fail 'no workflow may set nexus.semantic.realBenchmark.queries (late queries stay out of CI)'
fi
# --- Fin Jeu de requêtes tardives hors CI ---

# --- Comparaison de la recherche à son point de départ (search-quality-reference-corpus) ---
# The workflow measures on pull requests that touch what it measures, without secret nor extra right,
# and nothing hides a failure. The check proves itself on copies that lack one requirement at a time.
SEARCH_QUALITY_SCRIPT="scripts/compare-search-quality.sh"
grep -qF -- '-Dtest=RepositoryReferenceCorpusTest' "$SEARCH_QUALITY_SCRIPT" \
  || fail "$SEARCH_QUALITY_SCRIPT must run RepositoryReferenceCorpusTest"
python3 - <<'PY' || fail 'search-quality.yml must compare the head with its starting point'
import re
import sys
from pathlib import Path

SOURCES = "core/src/main/java/com/nexus/"
WATCHED = [SOURCES + f"{name}/**" for name in (
    "search", "ranking", "index", "scan", "persistence/sqlite", "security", "paths", "config")] + [
    "core/src/main/resources/db/migration/**",
    "core/src/test/java/com/nexus/search/RepositoryReference*.java",
    "core/src/test/java/com/nexus/search/evaluation/**",
    "core/src/test/resources/corpus/repository-reference-*.tsv",
    "scripts/compare-search-quality.sh",
    ".github/workflows/search-quality.yml",
]
COMMAND = '        run: bash scripts/compare-search-quality.sh "$START"\n'


def problems(text):
    found = [f"must watch {path}" for path in WATCHED if f"      - '{path}'\n" not in text]
    if text.count("permissions:") != 1 or "\npermissions:\n  contents: read\n\n" not in text:
        found.append("must run with contents: read only")
    if re.search(r"\bsecrets\b|github\.token|pull_request_target", text):
        found.append("must use no secret nor pull_request_target")
    if "continue-on-error" in text or re.search(r"^    if:", text, re.MULTILINE):
        found.append("must hide no failure nor skip its job")
    steps = [step for step in re.split(r"^(?=      - name:)", text, flags=re.MULTILINE) if COMMAND in step]
    if len(steps) != 1 or re.search(r"^        if:", steps[0], re.MULTILINE):
        found.append("must run the comparison script alone, without condition")
    return found


text = Path(".github/workflows/search-quality.yml").read_text(encoding="utf-8")
if problems(text):
    sys.exit("search-quality: " + "; ".join(problems(text)))
refusals = [(f"      - '{path}'\n", "", f"must watch {path}") for path in WATCHED] + [
    ("  contents: read\n", "  contents: write\n", "must run with contents: read only"),
    ("          START: ", "          TOKEN: ${{ secrets.TOKEN }}\n          START: ", "must use no secret nor pull_request_target"),
    ("    timeout-minutes:", "    continue-on-error: true\n    timeout-minutes:", "must hide no failure nor skip its job"),
    ("    timeout-minutes:", "    if: false\n    timeout-minutes:", "must hide no failure nor skip its job"),
    (COMMAND, COMMAND.replace('"$START"\n', '"$START" || true\n'), "must run the comparison script alone, without condition"),
    (COMMAND, "        if: always()\n" + COMMAND, "must run the comparison script alone, without condition"),
]
for old, new, expected in refusals:
    changed = text.replace(old, new)
    if changed == text or problems(changed) != [expected]:
        sys.exit(f"search-quality self-test: expected '{expected}', got {problems(changed)}")
PY

# The script itself, in a throwaway repository whose wrapper only records its calls: START_OUTCOME and
# HEAD_OUTCOME choose what each side does. A Git hook exports the variables unset here: they would send every
# command of the throwaway repository to the real one.
(
unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE
quality_probe="$(mktemp -d)"
quality_commit() {
  git -c user.name=probe -c user.email=probe@example.test commit -q --allow-empty -m "$1"
}
quality_run() {
  : > "$quality_probe/calls"
  (cd "$quality_probe/repo" \
    && PROBE="$quality_probe" START_OUTCOME="$1" HEAD_OUTCOME="$2" bash "$SEARCH_QUALITY_SCRIPT" "$3") \
    > "$quality_probe/log" 2>&1
}
quality_expect() {
  local label="$1" text="$2" calls="$3"
  grep -qF -- "$text" "$quality_probe/log" && [[ "$(tr '\n' ' ' < "$quality_probe/calls")" == "$calls" ]] \
    && [[ ! -e "$quality_probe/repo/target/quality-start" ]] \
    || { cat "$quality_probe/log" "$quality_probe/calls" >&2; fail "search quality script, $label: unexpected outcome"; }
}
mkdir -p "$quality_probe/repo/scripts"
cp "$SEARCH_QUALITY_SCRIPT" "$quality_probe/repo/scripts/"
cat > "$quality_probe/repo/mvnw" <<'SH'
#!/bin/sh
case "$*" in
  *-Dnexus.search.quality.start=target/quality-start*) side=head; outcome=$HEAD_OUTCOME ;;
  *) side=start; outcome=$START_OUTCOME ;;
esac
echo "$side" >> "$PROBE/calls"
case "$outcome" in skipped) exit 0 ;; unmeasured) exit 1 ;; esac
mkdir -p core/target/search-quality
echo measured > core/target/search-quality/baseline.tsv
if [ "$side" = head ]; then echo compared > core/target/search-quality/comparison.tsv; fi
[ "$outcome" = pass ]
SH
(cd "$quality_probe/repo" && printf 'target/\n' > .gitignore && printf '* -text\n' > .gitattributes \
  && git init -q && git add . && quality_commit start && quality_commit head)
quality_run pass pass 'HEAD^1' || fail 'search quality script: equal sides must pass'
quality_expect 'equal sides' 'aucune valeur sous le point de départ' 'start head '
quality_run below pass 'HEAD^1' || fail 'search quality script: a measured start under the versioned baseline must pass'
quality_expect 'start under the baseline' 'aucune valeur sous le point de départ' 'start head '
if quality_run pass below 'HEAD^1'; then fail 'search quality script: a lower head must fail'; fi
quality_expect 'lower head' 'La tête échoue face au point de départ' 'start head '
if quality_run unmeasured pass 'HEAD^1'; then fail 'search quality script: an unmeasured start must fail'; fi
quality_expect 'unmeasured start' 'aucun verdict sur la tête' 'start '
if quality_run skipped pass 'HEAD^1'; then fail 'search quality script: a skipped start must fail'; fi
quality_expect 'skipped start' 'aucun verdict sur la tête' 'start '
[[ -s "$quality_probe/repo/core/target/search-quality/comparison.tsv" ]] || fail 'search quality script: no earlier report left'
if quality_run pass skipped 'HEAD^1'; then fail 'search quality script: a skipped head must fail despite an earlier report'; fi
quality_expect 'skipped head' 'La mesure de la tête manque' 'start head '
# A start tree deleted by hand leaves its Git entry: the script drops that entry and no other one.
(cd "$quality_probe/repo" && git worktree add -q --detach target/quality-start && git worktree add -q --detach target/other \
  && rm -rf -- target/quality-start target/other)
quality_run pass pass 'HEAD^1' || fail 'search quality script: a start tree deleted by hand must not block it'
quality_expect 'deleted start tree' 'aucune valeur sous le point de départ' 'start head '
quality_trees="$(cd "$quality_probe/repo" && git worktree list --porcelain)"
grep -q '/target/other$' <<< "$quality_trees" || fail 'search quality script: the entry of another tree must stay'
if grep -q '/target/quality-start$' <<< "$quality_trees"; then fail 'search quality script: its own entry must go'; fi
# Another worktree measures at the same time: its own start tree, untracked file included, must survive.
quality_other="$quality_probe/other/target/quality-start"
(cd "$quality_probe/repo" && git worktree add -q --detach ../other && cd ../other \
  && git worktree add -q --detach target/quality-start && echo kept > target/quality-start/untracked)
mkdir "$quality_probe/repo/target/quality-start"
if quality_run pass pass 'HEAD^1'; then fail 'search quality script: an unregistered start directory must fail'; fi
[[ -s "$quality_other/untracked" ]] || fail 'search quality script, unregistered directory: the start tree of another worktree must stay'
rmdir "$quality_probe/repo/target/quality-start"
quality_expect 'unregistered directory' "Un arbre du départ existe déjà" ''
# `mvnw clean` deletes the whole target directory, not only the start tree.
(cd "$quality_probe/repo" && git worktree add -q --detach target/quality-start && rm -rf -- target)
quality_run pass pass 'HEAD^1' || fail 'search quality script: the start tree of another worktree must not block a stale entry'
quality_expect 'stale entry beside another start tree' 'aucune valeur sous le point de départ' 'start head '
[[ -s "$quality_other/untracked" ]] || fail 'search quality script, stale entry: the start tree of another worktree must stay'
for unknown in absent --all; do
  if quality_run pass pass "$unknown"; then fail "search quality script: $unknown is not a commit"; fi
  quality_expect "start $unknown" "Point de départ introuvable : $unknown" ''
done
(cd "$quality_probe/repo" && git update-ref refs/remotes/origin/main HEAD)
quality_run pass pass '' || fail 'search quality script: main itself must be compared with its first parent'
quality_expect 'first parent' "Point de départ : $(cd "$quality_probe/repo" && git rev-parse 'HEAD^1')" 'start head '
(cd "$quality_probe/repo" && quality_commit branch)
quality_run pass pass '' || fail 'search quality script: a branch must be compared with its merge base'
quality_expect 'merge base' "Point de départ : $(cd "$quality_probe/repo" && git rev-parse 'HEAD^1')" 'start head '
rm -rf -- "$quality_probe"
)
# --- Fin Comparaison de la recherche à son point de départ ---

echo 'final-audit-contracts=PASS'
