#!/usr/bin/env bash
set -euo pipefail

python3 -m unittest discover -s scripts/tests -p 'test_contract*.py'

python3 scripts/release/operational_doc_contracts.py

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
  "credentials|credentials-no-with.yml|credentials-no-with.yml:11: actions/checkout step has no with: block" "credentials|credentials-no-with-uppercase.yml|credentials-no-with-uppercase.yml:11: actions/checkout step has no with: block" \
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
python3 scripts/release/docker_contracts.py
# --- Sprint 13 : seul le workflow de release publie dans GHCR (AUD-DEP-34) ---
python3 scripts/release/ghcr_publication_contracts.py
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
python3 scripts/release/benchmark_release_contracts.py
# --- Sprint 15 : guides sous le wrapper Maven (AUD-QUA-30) ---
# Current documentation calls Maven only through ./mvnw or .\mvnw.cmd, and exec:java selects core.
python3 scripts/release/maven_doc_contracts.py

# Performance benchmark thresholds (performance-benchmark-thresholds): every threshold the page
# docs/developer/ci-and-supply-chain.md states (table of the OpenSpec section) is the one
# scripts/verify-benchmark-thresholds.py applies, each workflow calls the script for its bench, the
# scanner budget of docs/developer/indexing-corpus-limits.md matches too, and the page cites a dated
# measure of docs/project/history/. A divergent copy must be rejected.
python3 scripts/release/benchmark_threshold_contracts.py

# The unit tests of the benchmark threshold script run on every change of NEXUS CI and of
# .claude/scripts/contracts.sh, not only in the two dedicated benchmark workflows.
python3 -m unittest discover -s scripts/tests -p 'test_benchmark_thresholds.py'

# AUD-PRF-02: the documented default of NEXUS_OLLAMA_TIMEOUT_SECONDS is the one the provider applies.
python3 scripts/release/ollama_timeout_contracts.py

# AUD-PRF-01: the migration of the lower-case name indexes (V024) is documented with its recovery.
python3 scripts/release/lower_name_index_contracts.py

# AUD-QUA-09: strict mode in every active PowerShell script, shared functions defined once in
# scripts/lib/, no embedded Python in this script, contract helpers defined once in contract_checks.py.
python3 scripts/release/script_hygiene_contracts.py

# AUD-DEP-01, AUD-DEP-03: every Java 21 step and both runtime images are the Java declared in
# config/tool-integrity.properties. Each negative fixture is rejected with the message of its rule.
python3 "$HYGIENE" java-runtime .github/workflows .github/actions
JAVA_FIXTURES="$HYGIENE_FIXTURES/java-runtime"
python3 "$HYGIENE" java-runtime --root "$JAVA_FIXTURES/valid" "$JAVA_FIXTURES/valid-with-java-24.yml" \
  | grep -qxF 'workflow-hygiene-java-runtime=PASS (1 Java 21 steps)'
for case in \
  "valid|floating.yml|floating.yml:15: java-version '21' differs from java.setup-java.version ('21.0.13+100000002.0.LTS')" \
  "valid|partial.yml|partial.yml:15: java-version '21.0.12+101.0.LTS' differs from java.setup-java.version ('21.0.13+100000002.0.LTS')" \
  "valid|expression.yml|expression.yml:15: unsupported form: java-version '\${{ matrix.java }}' is not a literal version" \
  "valid|version-file.yml|version-file.yml:15: unsupported form: java-version-file" \
  "valid|version-file.yml|version-file.yml:12: unsupported form: actions/setup-java step without a literal java-version" \
  "valid|setup-java-case.yml|setup-java-case.yml:12: unsupported form: actions/setup-java step without a literal java-version" \
  "valid|only-java-24.yml|no Java 21 step found" \
  "other-tag|valid-with-java-24.yml|packaging/docker/Dockerfile.runtime:1: image tag '21.0.12_8-jre-ubi10-minimal' is not Java 21.0.13.1+2-LTS (expected 21.0.13.1_2-jre-...)" \
  "one-dockerfile|valid-with-java-24.yml|packaging/docker/Dockerfile and packaging/docker/Dockerfile.runtime start from different runtime images" \
  "other-digest|valid-with-java-24.yml|packaging/docker/Dockerfile and packaging/docker/Dockerfile.runtime start from different runtime images"; do
  IFS='|' read -r root fixture message <<< "$case"
  set +e
  output="$(python3 "$HYGIENE" java-runtime --root "$JAVA_FIXTURES/$root" "$JAVA_FIXTURES/$fixture" 2>&1)"
  status=$?
  set -e
  if [[ "$status" -ne 1 ]] || ! grep -qF "$message" <<< "$output"; then
    echo "java-runtime fixture $root/$fixture was not rejected for '$message' (exit $status)" >&2
    exit 1
  fi
done
