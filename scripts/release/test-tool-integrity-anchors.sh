#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
ROOT="$(CDPATH= cd -- "${SCRIPT_DIR}/../.." && pwd)"
VERIFY="${SCRIPT_DIR}/verify-pinned-checksum.sh"
CACHE_VERIFY="${SCRIPT_DIR}/ToolArchiveVerifier.java"
INTEGRITY="${ROOT}/config/tool-integrity.properties"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

chmod +x "$VERIFY"
printf 'nexus-integrity-fixture\n' > "$TMP/fixture.txt"
SHA256="$(sha256sum "$TMP/fixture.txt" | awk '{print $1}')"
SHA512="$(sha512sum "$TMP/fixture.txt" | awk '{print $1}')"

"$VERIFY" sha256 "$SHA256" "$TMP/fixture.txt"
"$VERIFY" sha512 "$SHA512" "$TMP/fixture.txt"

if "$VERIFY" sha256 "0000000000000000000000000000000000000000000000000000000000000000" "$TMP/fixture.txt"; then
  echo 'mismatch SHA-256 unexpectedly accepted' >&2
  exit 1
fi
if "$VERIFY" sha512 "00000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000" "$TMP/fixture.txt"; then
  echo 'mismatch SHA-512 unexpectedly accepted' >&2
  exit 1
fi

# mvnw reads this file inside a Linux container: a CRLF checkout would append a
# carriage return to every hash and break the Docker build.
tr -d '\r' < "$ROOT/.gitattributes" | grep -qxF '/config/tool-integrity.properties text eol=lf'
grep -Eq '^maven\.3\.10\.3\.sha512=[0-9a-f]{128}$' "$INTEGRITY"
grep -Eq '^jdtls\.1\.60\.0-202606262232\.sha256=[0-9a-f]{64}$' "$INTEGRITY"
grep -Eq '^ollama\.0\.33\.3\.linux-amd64\.sha256=[0-9a-f]{64}$' "$INTEGRITY"
grep -Eq '^minos\.1\.2\.0\.windows-x64\.sha256=[0-9a-f]{64}$' "$INTEGRITY"
grep -qF "MINOS_VERSION: '1.2.0'" "$ROOT/.github/workflows/measurement-tools.yml"
grep -qF 'minos.$env:MINOS_VERSION.windows-x64.sha256' "$ROOT/.github/workflows/measurement-tools.yml"

# Archgate: version fixed in the repository, release archive verified before
# extraction, and the CI job installs through that verifier only.
ARCHGATE_VERSION="$(awk -F= '$1 == "archgate.version" { sub(/\r$/, "", $2); print $2 }' "$INTEGRITY")"
printf '%s\n' "$ARCHGATE_VERSION" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$'
tr -d '\r' < "$INTEGRITY" | grep -Eq "^archgate\\.${ARCHGATE_VERSION}\\.linux-x64\\.sha256=[0-9a-f]{64}\$"
grep -qF 'scripts/release/install-archgate.sh' "$ROOT/.github/workflows/ci.yml"
# --base HEAD runs every rule; the default base would run only the ADRs touched by the diff.
grep -qF 'archgate check --base HEAD' "$ROOT/.github/workflows/ci.yml"
INSTALL_ARCHGATE="${SCRIPT_DIR}/install-archgate.sh"
mkdir -p "$TMP/archgate-src"
printf '#!/bin/sh\necho fake-archgate\n' > "$TMP/archgate-src/archgate"
tar -czf "$TMP/archgate.tar.gz" -C "$TMP/archgate-src" archgate
ARCHGATE_SHA="$(sha256sum "$TMP/archgate.tar.gz" | awk '{print $1}')"
printf 'archgate.version=9.9.9\narchgate.9.9.9.linux-x64.sha256=%s\n' "$ARCHGATE_SHA" > "$TMP/archgate-ok.properties"
NEXUS_TOOL_INTEGRITY="$TMP/archgate-ok.properties" ARCHGATE_ARCHIVE="$TMP/archgate.tar.gz" \
  sh "$INSTALL_ARCHGATE" "$TMP/archgate-ok" >/dev/null
test -x "$TMP/archgate-ok/archgate"
ALTERED_SHA="$(printf '%s' "$ARCHGATE_SHA" | tr '0-9a-f' '1-9a-f0')"
printf 'archgate.version=9.9.9\narchgate.9.9.9.linux-x64.sha256=%s\n' "$ALTERED_SHA" > "$TMP/archgate-altered.properties"
if NEXUS_TOOL_INTEGRITY="$TMP/archgate-altered.properties" ARCHGATE_ARCHIVE="$TMP/archgate.tar.gz" \
  sh "$INSTALL_ARCHGATE" "$TMP/archgate-altered" >/dev/null 2>&1; then
  echo 'Archgate archive with an altered pinned SHA-256 unexpectedly installed' >&2
  exit 1
fi
if [ -e "$TMP/archgate-altered/archgate" ]; then
  echo 'Archgate binary extracted despite a SHA-256 mismatch' >&2
  exit 1
fi

grep -q 'MAVEN_VERSION="3.10.3"' "$ROOT/mvnw"
grep -q 'MAVEN_VERSION=3.10.3' "$ROOT/mvnw.cmd"

# Both wrappers must keep the repository-pinned digest as the trust anchor and
# verify the extracted cache itself before executing Maven.
grep -q 'verify-pinned-checksum.sh' "$ROOT/mvnw"
grep -q 'ToolArchiveVerifier.java' "$ROOT/mvnw"
grep -q 'verify_installation' "$ROOT/mvnw"
grep -q 'System.Security.Cryptography.SHA512' "$ROOT/mvnw.cmd"
grep -q 'ComputeHash' "$ROOT/mvnw.cmd"
grep -q 'tool-integrity.properties' "$ROOT/mvnw.cmd"
grep -q 'ToolArchiveVerifier.java' "$ROOT/mvnw.cmd"
grep -q 'Cache Maven extrait altere' "$ROOT/mvnw.cmd"

# Unix bootstrap must remain usable in minimal JDK/Maven images where unzip is
# absent: use unzip when present, otherwise the standard JDK jar tool. Because
# jar does not restore POSIX modes, the Maven launcher must be made executable
# explicitly after extraction.
grep -q 'command -v unzip' "$ROOT/mvnw"
grep -q 'command -v jar' "$ROOT/mvnw"
grep -q 'jar xf "${ARCHIVE}"' "$ROOT/mvnw"
grep -q 'chmod +x "${MAVEN_HOME}/bin/mvn"' "$ROOT/mvnw"

# Windows bootstrap resilience must not regress to a single HTTP client: curl is
# preferred, then PowerShell is a fallback, and verification happens afterwards.
grep -q 'WHERE curl.exe' "$ROOT/mvnw.cmd"
grep -q 'GOTO DOWNLOAD_POWERSHELL' "$ROOT/mvnw.cmd"
grep -q '^:DOWNLOAD_POWERSHELL' "$ROOT/mvnw.cmd"
grep -q '^:VERIFY_MAVEN' "$ROOT/mvnw.cmd"

# JDT LS must not trust an already extracted plugins directory. The pinned
# archive is cached, re-hashed, staged and only then replaces the installation.
grep -q '\.cache' "$ROOT/scripts/install-jdtls.ps1"
grep -q 'Test-PinnedArchive' "$ROOT/scripts/install-jdtls.ps1"
grep -q 'Reconstruction depuis l.archive SHA-256 verifiee' "$ROOT/scripts/install-jdtls.ps1"
grep -q 'stagingDirectory' "$ROOT/scripts/install-jdtls.ps1"

# Prove the extracted-cache verifier detects both mutations and unexpected
# files. This runs before Maven itself is bootstrapped and therefore exercises
# the Java source-file verifier exactly as mvnw does.
mkdir -p "$TMP/archive-root/tool/bin" "$TMP/extracted"
printf 'trusted-tool\n' > "$TMP/archive-root/tool/bin/tool"
(
  cd "$TMP/archive-root"
  jar cf "$TMP/tool.zip" tool
)
cp -R "$TMP/archive-root/tool" "$TMP/extracted/tool"
java "$CACHE_VERIFY" zip "$TMP/tool.zip" "$TMP/extracted/tool" 'tool/'

printf 'tampered\n' >> "$TMP/extracted/tool/bin/tool"
if java "$CACHE_VERIFY" zip "$TMP/tool.zip" "$TMP/extracted/tool" 'tool/'; then
  echo 'tampered extracted tool cache unexpectedly accepted' >&2
  exit 1
fi

rm -rf "$TMP/extracted/tool"
cp -R "$TMP/archive-root/tool" "$TMP/extracted/tool"
printf 'unexpected\n' > "$TMP/extracted/tool/extra.txt"
if java "$CACHE_VERIFY" zip "$TMP/tool.zip" "$TMP/extracted/tool" 'tool/'; then
  echo 'unexpected file in extracted tool cache unexpectedly accepted' >&2
  exit 1
fi

if grep -q 'MAVEN_DIST_SHA512_URL' "$ROOT/mvnw"; then
  echo 'mvnw still trusts a remote checksum URL' >&2
  exit 1
fi
if grep -q 'MAVEN_DIST_SHA512_URL' "$ROOT/mvnw.cmd"; then
  echo 'mvnw.cmd still trusts a remote checksum URL' >&2
  exit 1
fi
if grep -q '\$checksumUrl' "$ROOT/scripts/install-jdtls.ps1"; then
  echo 'JDT LS installer still trusts a remote checksum URL' >&2
  exit 1
fi

# GitHub Actions pins: full SHA + '# vX.Y.Z', one comment per SHA and one
# major version per action. The upstream tag of each pin is compared over the
# network by .github/workflows/action-pin-upstream.yml (workflow_hygiene.py
# upstream); here the comparison runs on recorded git ls-remote outputs.
HYGIENE="${SCRIPT_DIR}/workflow_hygiene.py"
HYGIENE_FIXTURES="${SCRIPT_DIR}/fixtures/workflow-hygiene"
python3 "$HYGIENE" pins "$ROOT/.github/workflows" "$ROOT/.github/actions"
python3 "$HYGIENE" forms "$ROOT/.github/workflows" "$ROOT/.github/actions"
grep -qF 'workflow_hygiene.py upstream .github/workflows .github/actions' \
  "$ROOT/.github/workflows/action-pin-upstream.yml"
UPSTREAM="${HYGIENE_FIXTURES}/upstream"
for fixture in match annotated; do
  python3 "$HYGIENE" upstream --recorded "$UPSTREAM/recorded" "$UPSTREAM/${fixture}.yml" >/dev/null
done
for case in \
  'sha-changed|actions/checkout@0000000000000000000000000000000000000001 is not the commit of upstream tag v7.0.1 (3d3c42e5aac5ba805825da76410c181273ba90b1)' \
  'annotated-tag-object|actions/github-script@d746ffe35508b1917358783b479e04febd2b8f71 is not the commit of upstream tag v9.0.0 (3a2844b7e9c422d3c10d287c895573f7108da1b3)' \
  'tag-missing|tag v7.9.9 not found upstream'; do
  fixture="${case%%|*}"
  message="${case#*|}"
  set +e
  output="$(python3 "$HYGIENE" upstream --recorded "$UPSTREAM/recorded" "$UPSTREAM/${fixture}.yml" 2>&1)"
  status=$?
  set -e
  if [ "$status" -ne 1 ] || ! printf '%s\n' "$output" | grep -qF "$message"; then
    echo "upstream pin fixture ${fixture} was not rejected for '${message}' (exit ${status})" >&2
    exit 1
  fi
done
for case in \
  'forms-flow-mapping-job.yml|forms|is not a block mapping' \
  'forms-quoted-key.yml|forms|quoted key' \
  'forms-run-plain-next-line.yml|forms|followed by a plain scalar' \
  'forms-spaced-run.yml|forms|key followed by a space before' \
  'forms-spaced-run.yml|inputs|key followed by a space before' \
  'forms-spaced-runs-on.yml|timeouts|key followed by a space before' \
  'forms-misaligned-job-key.yml|forms|job key indented differently from the first key' \
  'timeout-missing-indent-4.yml|timeouts|has runs-on but no timeout-minutes' \
  'inputs-github-script.yml|inputs|an input is interpolated' \
  'inputs-composite-action|inputs|an input is interpolated'; do
  fixture="${case%%|*}"
  rest="${case#*|}"
  check="${rest%%|*}"
  message="${rest#*|}"
  set +e
  output="$(python3 "$HYGIENE" "$check" "$HYGIENE_FIXTURES/${fixture}" 2>&1)"
  status=$?
  set -e
  if [ "$status" -ne 1 ] || ! printf '%s\n' "$output" | grep -qF "$message"; then
    echo "workflow hygiene fixture ${fixture} was not rejected by ${check} for '${message}' (exit ${status})" >&2
    exit 1
  fi
done
# Each negative fixture must be rejected by its own rule: exit code 1 and the
# rule's message, so a missing fixture or another rule cannot satisfy the case.
for case in \
  'pins-comment-mismatch|is commented' \
  'pins-version-two-shas|is pinned on' \
  'pins-two-majors|several major versions' \
  'pins-not-a-version|version comment' \
  'pins-tag-reference|not pinned by a full commit SHA'; do
  fixture="${case%%|*}"
  message="${case#*|}"
  set +e
  output="$(python3 "$HYGIENE" pins "$HYGIENE_FIXTURES/${fixture}.yml" 2>&1)"
  status=$?
  set -e
  if [ "$status" -ne 1 ] || ! printf '%s\n' "$output" | grep -q "$message"; then
    echo "workflow pin fixture ${fixture} was not rejected for '${message}' (exit ${status})" >&2
    exit 1
  fi
done

# mvnw.cmd extracts Maven through .NET ZipFile: Expand-Archive fails under Windows PowerShell 5.1
# on recent windows-2025 runner images ("Cannot find an overload for ExtractToDirectory").
grep -q 'System.IO.Compression.ZipFile' "$ROOT/mvnw.cmd"
if grep -q 'Expand-Archive' "$ROOT/mvnw.cmd"; then
  echo "mvnw.cmd must not extract Maven with Expand-Archive" >&2
  exit 1
fi

# mvnw retries a Maven Central download refused with HTTP 429 or a transient error,
# like mvnw.cmd does with curl.exe --retry.
grep -q 'curl -fsSL --retry 8 --retry-max-time 300 --retry-all-errors' "$ROOT/mvnw"
grep -q 'wget -q --tries=24 --waitretry=60 --retry-on-http-error=429' "$ROOT/mvnw"

# Windows installer prerequisites (AUD-DEP-07): config/tool-integrity.properties is the only place
# that writes their SHA-256. scripts/ and packaging/ read it; distribution/README.md may quote it.
INSTALLER_PREREQ_KEYS='^(docker-desktop\.[0-9]+\.windows\.sha256|ollama\.[0-9.]+\.windows-setup\.sha256)='
tr -d '\r' < "$INTEGRITY" | grep -Ec "$INSTALLER_PREREQ_KEYS" | grep -qx 2
tr -d '\r' < "$INTEGRITY" | grep -E '^(docker-desktop\.version|docker-desktop\.build|ollama\.windows-setup\.version)=[0-9.]+$' | wc -l | grep -qx 3
find_copied_prerequisite_hash() {
  # $1 = directory to scan, $2 = integrity file; prints the files that repeat a pinned hash.
  for hash in $(tr -d '\r' < "$2" | grep -E "$INSTALLER_PREREQ_KEYS" | cut -d= -f2); do
    printf '%s\n' "$hash" | grep -Eq '^[0-9a-f]{64}$' || return 1
    grep -rlF "$hash" "$1" || true
  done
}
for scanned in "$ROOT/scripts" "$ROOT/packaging"; do
  copied="$(find_copied_prerequisite_hash "$scanned" "$INTEGRITY")" || {
    echo 'a pinned installer prerequisite SHA-256 in config/tool-integrity.properties is not 64 lowercase hexadecimal characters' >&2
    exit 1
  }
  if [ -n "$copied" ]; then
    printf 'Installer prerequisite SHA-256 copied outside config/tool-integrity.properties: %s\n' "$copied" >&2
    exit 1
  fi
done
for hash in $(tr -d '\r' < "$INTEGRITY" | grep -E "$INSTALLER_PREREQ_KEYS" | cut -d= -f2); do
  grep -qF "$hash" "$ROOT/distribution/README.md" || {
    echo "distribution/README.md does not quote the pinned prerequisite SHA-256 ${hash}" >&2
    exit 1
  }
done
# Negative fixture: a script that repeats a pinned hash is named by the check.
mkdir -p "$TMP/copied-scripts"
HASH_TO_COPY="$(tr -d '\r' < "$INTEGRITY" | grep -E '^docker-desktop\.[0-9]+\.windows\.sha256=' | cut -d= -f2)"
printf '$expected = "%s"\n' "$HASH_TO_COPY" > "$TMP/copied-scripts/copied.ps1"
if [ "$(find_copied_prerequisite_hash "$TMP/copied-scripts" "$INTEGRITY")" != "$TMP/copied-scripts/copied.ps1" ]; then
  echo 'a pinned prerequisite SHA-256 copied into a script was not named by the check' >&2
  exit 1
fi

# Negative fixture: a malformed pinned hash makes the scan fail instead of being skipped.
sed 's/^\(docker-desktop\.[0-9]*\.windows\.sha256\)=.*/\1=not-a-sha256/' "$INTEGRITY" > "$TMP/malformed-integrity.properties"
if find_copied_prerequisite_hash "$TMP/copied-scripts" "$TMP/malformed-integrity.properties" >/dev/null 2>&1; then
  echo 'a malformed pinned prerequisite SHA-256 was not rejected by the scan' >&2
  exit 1
fi

# Maven Wrapper cache of GitHub Actions: a restored archive is kept only if it matches the pinned
# SHA-512; a tampered, symbolic or non-regular one is removed before the wrapper runs.
CACHE_ROOT="$TMP/maven-cache-root"
CACHE_DIR="$TMP/maven-cache-home/.m2/wrapper/dists/nexus/apache-maven-9.9.9"
CACHE_ZIP="$CACHE_DIR/apache-maven-9.9.9-bin.zip"
mkdir -p "$CACHE_ROOT/scripts/release" "$CACHE_ROOT/config" "$CACHE_DIR"
cp "$SCRIPT_DIR/maven-wrapper-cache.sh" "$VERIFY" "$CACHE_ROOT/scripts/release/"
printf 'MAVEN_VERSION="9.9.9"\n' > "$CACHE_ROOT/mvnw"
printf 'maven.9.9.9.sha512=%s\r\n' "$SHA512" > "$CACHE_ROOT/config/tool-integrity.properties"
maven_cache() {
  HOME="$TMP/maven-cache-home" bash "$CACHE_ROOT/scripts/release/maven-wrapper-cache.sh" "$1" 2>&1
}
test "$(maven_cache resolve)" = "$(printf 'version=9.9.9\nsha512=%s' "$SHA512")"
maven_cache verify | grep -q 'Aucune archive Maven en cache'
cp "$TMP/fixture.txt" "$CACHE_ZIP"
maven_cache verify | grep -q "conforme à l'ancre SHA-512"
test -f "$CACHE_ZIP"
printf 'tampered\n' >> "$CACHE_ZIP"
maven_cache verify | grep -q '::warning::Archive Maven du cache altérée'
test ! -e "$CACHE_ZIP"
mkdir "$CACHE_ZIP"
maven_cache verify | grep -q '::warning::Archive Maven du cache altérée'
test ! -e "$CACHE_ZIP"
printf 'maven.9.9.9.sha512=not-a-sha512\n' > "$CACHE_ROOT/config/tool-integrity.properties"
if maven_cache resolve >/dev/null; then
  echo 'a malformed Maven SHA-512 anchor was accepted for the cache key' >&2
  exit 1
fi
# A prefix match would restore the archive of another Maven version.
if grep -q '^ *restore-keys:' "$ROOT/.github/actions/maven-wrapper-cache/action.yml"; then
  echo 'the Maven Wrapper cache must be restored by its exact key' >&2
  exit 1
fi
for workflow in "$ROOT"/.github/workflows/*.yml; do
  if grep -q 'uses: actions/setup-java@' "$workflow" \
    && ! grep -q 'uses: \./\.github/actions/maven-wrapper-cache' "$workflow"; then
    echo "workflow sets up Java without the verified Maven Wrapper cache: $workflow" >&2
    exit 1
  fi
done

# Cached dependencies have no pinned anchor: the required checks of main and the distributed
# builds resolve theirs from Maven Central, and so does every run on a release tag.
DEPENDENCY_CACHE="$ROOT/.github/actions/maven-dependency-cache/action.yml"
for workflow in ci codeql osv-scanner scale-benchmark windows-installer docker-distribution release; do
  if grep -q 'maven-dependency-cache' "$ROOT/.github/workflows/${workflow}.yml"; then
    echo "workflow must not use cached Maven dependencies: ${workflow}.yml" >&2
    exit 1
  fi
done
grep -B 2 'uses: actions/cache@' "$DEPENDENCY_CACHE" | grep -qF "if: \${{ !startsWith(github.ref, 'refs/tags/') }}"
grep -qF 'rm -rf -- "$HOME/.m2/repository/io/github/fturleque"' "$DEPENDENCY_CACHE"

# A Maven Central HTTP 429 lasted at least 165 s on a release runner: both wrappers and Maven itself
# wait longer than that. curl backs off exponentially (1 + 2 + ... + 128 s) and obeys Retry-After,
# unless --retry-delay fixes the interval.
grep -q 'curl.exe .*--retry 8 --retry-max-time 300 --retry-all-errors' "$ROOT/mvnw.cmd"
if grep -q -- '--retry-delay' "$ROOT/mvnw" "$ROOT/mvnw.cmd"; then
  echo 'the Maven wrappers must keep the exponential backoff of curl (no --retry-delay)' >&2
  exit 1
fi
maven_retry_window_seconds() {
  # Resolver waits interval x attempt number before each retry; prints the total for one artifact.
  tr -d '\r' < "$1" | awk -F= '
    $1 == "-Daether.transport.http.retryHandler.count" { count = $2 }
    $1 == "-Daether.transport.http.retryHandler.interval" { interval = $2 }
    END { printf "%d\n", interval * count * (count + 1) / 2 / 1000 }'
}
test "$(maven_retry_window_seconds "$ROOT/.mvn/maven.config")" -ge 300 || {
  echo '.mvn/maven.config must keep retrying a refused artifact for at least 300 s' >&2
  exit 1
}
# Negative fixture: the defaults of Maven (3 retries, 5 s) are below the required window.
printf '%s\n' '-Daether.transport.http.retryHandler.count=3' \
  '-Daether.transport.http.retryHandler.interval=5000' > "$TMP/maven.config"
test "$(maven_retry_window_seconds "$TMP/maven.config")" = 30

# AUD-DEP-02: a weekly job compares the declared Java with the latest Temurin 21, never on a pull
# request. Offline, the comparison runs on recorded Adoptium answers.
JAVA_UPSTREAM_JOB="$(tr -d '\r' < "$ROOT/.github/workflows/action-pin-upstream.yml" | sed -n '/^  java-upstream:$/,$p')"
printf '%s\n' "$JAVA_UPSTREAM_JOB" | grep -qxF "    if: \${{ github.event_name != 'pull_request' }}"
printf '%s\n' "$JAVA_UPSTREAM_JOB" | grep -qF 'workflow_hygiene.py java-upstream'
JAVA_FIXTURES="${HYGIENE_FIXTURES}/java-runtime"
for case in \
  'valid|published|0|workflow-hygiene-java-upstream=PASS' \
  'outdated|published|1|java.runtime.version is 21.0.12+8-LTS, the latest published Temurin 21 is 21.0.13.1+2-LTS' \
  'valid|unreadable|2|source unavailable, nothing was compared' \
  'valid|empty|2|source unavailable, nothing was compared'; do
  IFS='|' read -r declared answer expected message <<EOF
$case
EOF
  set +e
  output="$(python3 "$HYGIENE" java-upstream --root "$JAVA_FIXTURES/$declared" --recorded "$JAVA_FIXTURES/upstream/${answer}.json" 2>&1)"
  status=$?
  set -e
  if [ "$status" -ne "$expected" ] || ! printf '%s\n' "$output" | grep -qF "$message"; then
    echo "java-upstream fixture ${declared}/${answer} did not give exit ${expected} and '${message}' (exit ${status})" >&2
    exit 1
  fi
done
# Adoptium does not answer: a closed local proxy refuses the live request before it leaves the machine.
set +e
output="$(env -u NO_PROXY -u no_proxy HTTPS_PROXY=http://127.0.0.1:1 https_proxy=http://127.0.0.1:1 \
  python3 "$HYGIENE" java-upstream --root "$JAVA_FIXTURES/valid" 2>&1)"
status=$?
set -e
if [ "$status" -ne 2 ] || ! printf '%s\n' "$output" | grep -qF 'source unavailable, nothing was compared: Adoptium did not answer'; then
  echo "java-upstream without an answer did not give exit 2 (exit ${status}): ${output}" >&2
  exit 1
fi

# AUD-DEP-01: the Java read inside an image must be the declared one. A fake docker prints the
# settings of the version named by the image tag.
VERIFY_IMAGE_JAVA="${SCRIPT_DIR}/verify-image-java.sh"
mkdir -p "$TMP/fake-docker"
cat > "$TMP/fake-docker/docker" <<'EOF'
#!/bin/sh
case "$*" in
  *image:broken*) echo 'no java here' >&2; exit 127 ;;
  *image:silent*) exit 0 ;;
  *image:other*) version=21.0.12+8-LTS ;;
  *) version=21.0.13.1+2-LTS ;;
esac
printf 'Property settings:\n    java.runtime.version = %s\n' "$version" >&2
EOF
chmod +x "$TMP/fake-docker/docker"
verify_image_java() {
  PATH="$TMP/fake-docker:$PATH" NEXUS_TOOL_INTEGRITY="$JAVA_FIXTURES/valid/config/tool-integrity.properties" \
    bash "$VERIFY_IMAGE_JAVA" "$1" 2>&1
}
verify_image_java image:declared | grep -qF 'image-java=21.0.13.1+2-LTS'
for case in \
  "image:other|runs Java '21.0.12+8-LTS', expected '21.0.13.1+2-LTS'" \
  "image:silent|runs Java 'unreadable', expected '21.0.13.1+2-LTS'" \
  'image:broken|java did not start'; do
  if output="$(verify_image_java "${case%%|*}")" || ! printf '%s\n' "$output" | grep -qF "${case#*|}"; then
    echo "verify-image-java.sh did not reject ${case%%|*} for '${case#*|}': ${output}" >&2
    exit 1
  fi
done
# Both images are checked in the job that builds them, before the export of the qualified one.
DISTRIBUTION="$ROOT/.github/workflows/docker-distribution.yml"
test "$(grep -c 'bash scripts/release/verify-image-java.sh' "$DISTRIBUTION")" -eq 2
LAST_JAVA_CHECK="$(grep -n 'bash scripts/release/verify-image-java.sh' "$DISTRIBUTION" | tail -n 1 | cut -d: -f1)"
test "$LAST_JAVA_CHECK" -lt "$(grep -n 'name: Export exact qualified image' "$DISTRIBUTION" | cut -d: -f1)"
# The Windows distribution applies the same rule to the runtime it ships (tests: Test-NexusScript.ps1).
grep -qF 'Assert-NexusBundledJava -JavaExecutable $runtimeJava' "$ROOT/scripts/release/build-windows-distribution.ps1"

# Claude Code plugins carry hooks that run on the workstation: every marketplace is pinned by the
# full SHA of a reviewed commit, and an enabled plugin belongs to a declared marketplace.
MARKETPLACES="$ROOT/scripts/release/plugin_marketplace_contracts.py"
(cd "$ROOT" && python3 "$MARKETPLACES")
MARKETPLACE_TREE="$TMP/marketplaces"
mkdir -p "$MARKETPLACE_TREE/.claude"
for case in \
  '"registre": {"source": {"repo": "a/b"}}|outil@registre|marketplace registre has no ref' \
  '"registre": {"source": {"repo": "a/b", "ref": "main"}}|outil@registre|has ref '"'main'" \
  '"registre": {"source": {"repo": "a/b", "ref": "0123456789ab"}}|outil@registre|has ref '"'0123456789ab'" \
  '"registre": {"source": {"ref": "0123456789abcdef0123456789abcdef01234567"}}|outil@absent|plugin outil@absent names no marketplace'; do
  rest="${case#*|}"
  printf '{"extraKnownMarketplaces": {%s}, "enabledPlugins": {"%s": true}}\n' "${case%%|*}" "${rest%%|*}" \
    > "$MARKETPLACE_TREE/.claude/settings.json"
  if output="$(cd "$MARKETPLACE_TREE" && python3 "$MARKETPLACES" 2>&1)" || ! printf '%s\n' "$output" | grep -qF "${rest#*|}"; then
    echo "plugin_marketplace_contracts.py did not report '${rest#*|}': ${output}" >&2
    exit 1
  fi
done

printf 'Pinned tool integrity anchor tests passed\n'
