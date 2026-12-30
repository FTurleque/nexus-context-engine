#!/usr/bin/env python3
"""Contrats du conteneur : durcissement de l'image, utilisateur d'exécution, documentation (AUD-DEP-04, AUD-SEC-08, AUD-DEP-08, AUD-DEP-18)."""
import re
from pathlib import Path
from contract_checks import Checker
from environment_variables import environment_variables


FROM_LINE = re.compile(r"^\s*FROM\s+(?:--\S+\s+)*(?P<image>\S+)(?:\s+AS\s+(?P<stage>\S+))?", re.IGNORECASE)
FLAGGED_INSTRUCTION = re.compile(r"^\s*(?:ONBUILD\s+)?(?P<name>COPY|RUN)\s+(?P<flags>(?:--\S+\s+)+)", re.IGNORECASE)
PINNED_IMAGE = re.compile(r"^[a-z0-9][\w./-]*(?::\d+/[\w./-]+)?:(?P<tag>[\w.-]+)@sha256:[0-9a-f]{64}$")
DEPENDABOT_JAVA_IGNORE = re.compile(
    r"^      - dependency-name: \"?eclipse-temurin\"?\n        update-types: \[\"version-update:semver-major\"\]$",
    re.MULTILINE,
)
# No update-types: the Java line is in the tag suffix, which Dependabot moves on a minor update.
DEPENDABOT_MAVEN_IGNORE = re.compile(r"^      - dependency-name: \"?maven\"?\n(?!        )", re.MULTILINE)
BUILDER_IMAGE = re.compile(r"^FROM\s+maven:[\w.]+-eclipse-temurin-21@sha256:", re.MULTILINE)


def instructions(source: str):
    """(line number, text) of each instruction: comments dropped, continued lines joined."""
    start, text = 0, ""
    for number, line in enumerate(source.splitlines(), 1):
        if line.lstrip().startswith("#") or not (text or line.strip()):
            continue
        start = start if text else number
        text += line.rstrip()
        if text.endswith("\\"):
            text = text[:-1]
            continue
        yield start, text
        text = ""
    if text:
        yield start, text


def stage_sources(instruction: str) -> list[tuple[str, str]]:
    """(form, source) of each `COPY --from=` and `RUN --mount=...from=` flag of an instruction."""
    match = FLAGGED_INSTRUCTION.match(instruction)
    if not match:
        return []
    flags = match.group("flags").replace('"', "").replace("'", "").split()
    if match.group("name").upper() == "COPY":
        return [("COPY --from=", flag.split("=", 1)[1]) for flag in flags if flag.lower().startswith("--from=")]
    mounts = [flag.split("=", 1)[1].split(",") for flag in flags if flag.lower().startswith("--mount=")]
    return [("RUN --mount from=", option.split("=", 1)[1]) for mount in mounts for option in mount if option.lower().startswith("from=")]


def base_images(relative: str, source: str) -> tuple[int, list[str]]:
    """Number of external images of a Dockerfile, and the errors of those not written in FROM with tag and digest."""
    stages: set[str] = set()
    count = 0
    errors = []
    for number, line in instructions(source):
        for form, name in stage_sources(line):
            if name.lower() not in stages:
                errors.append(f"{relative}:{number}: {form}{name!r} names no stage declared above, write its image in FROM")
        match = FROM_LINE.match(line)
        if not match:
            continue
        image = match.group("image")
        if image.lower() not in stages:
            count += 1
            if "$" in image:
                errors.append(f"{relative}:{number}: base image {image!r} comes from a variable, write it in FROM")
            elif not PINNED_IMAGE.match(image):
                errors.append(f"{relative}:{number}: base image {image!r} must carry its tag and its sha256 digest")
        if match.group("stage"):
            stages.add(match.group("stage").lower())
    return count, errors


def dependabot_errors(relative: str, source: str) -> list[str]:
    """Errors of the docker entry: it watches /packaging/docker and stays on the Java 21 line."""
    entries = [entry for entry in re.split(r"(?m)^  - (?=package-ecosystem:)", source) if entry.startswith("package-ecosystem: docker\n")]
    if len(entries) != 1 or not re.search(r"(?m)^    directory: /packaging/docker$", entries[0]):
        return [f"{relative} must declare one docker entry on /packaging/docker"]
    if not DEPENDABOT_JAVA_IGNORE.search(entries[0]):
        return [f"{relative}: the docker entry must ignore version-update:semver-major of eclipse-temurin"]
    if not DEPENDABOT_MAVEN_IGNORE.search(entries[0]):
        return [f"{relative}: the docker entry must ignore every update of maven"]
    return []


# Variables lues par le code et volontairement absentes du Compose, avec leur raison.
JDTLS_REASON = "l'image n'embarque pas JDT LS"
LOOPBACK_REASON = "lue seulement pour une écoute loopback ; le conteneur écoute sur 0.0.0.0"
COMPOSE_EXCLUSIONS = {
    "NEXUS_JDTLS_HOME": JDTLS_REASON,
    "NEXUS_JDTLS_JAVA": JDTLS_REASON,
    "NEXUS_JDTLS_MAX_SYMBOLS": JDTLS_REASON,
    "NEXUS_JDTLS_TIMEOUT_SECONDS": JDTLS_REASON,
    "NEXUS_JDTLS_TRUSTED_PROJECT_ROOTS": JDTLS_REASON,
    "NEXUS_REST_HARDEN_LOCAL": LOOPBACK_REASON,
    "NEXUS_REST_TRUST_LOCAL": LOOPBACK_REASON,
}
# Variables lues que le Compose ne laisse pas vides : valeur exacte attendue, et sa raison. Le message
# d'une variable obligatoire (`:?`) n'est pas comparé.
CONTAINER_REASON = "imposée par l'image et ses montages"
BOUND_REASON = "valeur chiffrée dans le Compose, réglable dans .env"
COMPOSE_ASSIGNED = {
    "NEXUS_HOME": ("/data/nexus", CONTAINER_REASON),
    "NEXUS_REST_ALLOWED_PROJECT_ROOTS": ('"/workspace"', CONTAINER_REASON),
    "NEXUS_DOCKER_HOST_FORWARD_ADDRESS": ('"${NEXUS_DOCKER_BIND_ADDRESS:-127.0.0.1}"', "dérivée de l'adresse publiée"),
    "NEXUS_RUNTIME": ('"${NEXUS_RUNTIME:-docker}"', "le Compose lance toujours un conteneur"),
    "NEXUS_REST_EXPOSURE_MODE": ('"${NEXUS_REST_EXPOSURE_MODE:-loopback-forward}"', "publication sur l'hôte loopback par défaut"),
    "NEXUS_REST_API_TOKEN": ('"${NEXUS_REST_API_TOKEN:?}"', "obligatoire : le conteneur écoute hors loopback"),
    "NEXUS_MAX_FILE_SIZE_BYTES": ('"${NEXUS_MAX_FILE_SIZE_BYTES:-8388608}"', BOUND_REASON),
    "NEXUS_MAX_CONTEXT_MATERIALIZATION_BYTES": ('"${NEXUS_MAX_CONTEXT_MATERIALIZATION_BYTES:-67108864}"', BOUND_REASON),
    "NEXUS_MAX_SCIP_INDEX_BYTES": ('"${NEXUS_MAX_SCIP_INDEX_BYTES:-268435456}"', BOUND_REASON),
    "NEXUS_MAX_SCIP_MESSAGE_BYTES": ('"${NEXUS_MAX_SCIP_MESSAGE_BYTES:-16777216}"', BOUND_REASON),
    "NEXUS_CODE_INTELLIGENCE_TIMEOUT_SECONDS": ('"${NEXUS_CODE_INTELLIGENCE_TIMEOUT_SECONDS:-180}"', BOUND_REASON),
    "NEXUS_MAX_CONCURRENT_INDEXING": ('"${NEXUS_MAX_CONCURRENT_INDEXING:-2}"', BOUND_REASON),
}
COMPOSE_ENVIRONMENT = re.compile(r"^    environment:\n(?P<entries>(?:      .*\n)+)", re.MULTILINE)


def compose_environment_errors(compose: str, read: list[str], exclusions: dict[str, str],
                               assigned: dict[str, tuple[str, str]]) -> list[str]:
    """Errors of the environment block: every variable the code reads is excluded, or transmitted under its own name and
    empty by default, unless `assigned` names its exact value."""
    if not read:
        return ["no NEXUS_* variable found in the production sources"]
    block = COMPOSE_ENVIRONMENT.search(compose)
    transmitted = dict(re.findall(r"(?m)^      (NEXUS_\w+): *(.*)$", block.group("entries"))) if block else {}
    errors = [f"docker-compose.yml.template neither transmits nor excludes {name}, read by the code"
              for name in read if name not in transmitted and name not in exclusions]
    errors += [f"COMPOSE_EXCLUSIONS keeps {name}, which the code no longer reads" for name in sorted(exclusions) if name not in read]
    errors += [f"COMPOSE_EXCLUSIONS keeps {name}, which docker-compose.yml.template transmits" for name in sorted(exclusions) if name in transmitted]
    errors += [f"COMPOSE_ASSIGNED keeps {name}, which the code no longer reads or the template no longer transmits"
               for name in sorted(assigned) if name not in read or name not in transmitted]
    for name in read:
        expected = assigned[name][0] if name in assigned else f'"${{{name}:-}}"'
        if name in transmitted and re.sub(r":\?[^}]*", ":?", transmitted[name]) != expected:
            errors.append(f"docker-compose.yml.template must set {name} to {expected}")
    return errors


def check_dockerfiles(checks: Checker) -> None:
    text, fail = checks.text, checks.fail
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


def check_ignore_files(checks: Checker) -> None:
    text, fail = checks.text, checks.fail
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


def check_workflow(checks: Checker) -> None:
    text, fail = checks.text, checks.fail
    # CI passes the OCI revision and version labels.
    workflow = text(".github/workflows/docker-distribution.yml")
    for needle in ('--build-arg NEXUS_IMAGE_REVISION="$NEXUS_HEAD_SHA"', '--build-arg NEXUS_IMAGE_VERSION="$NEXUS_IMAGE_VERSION"',
                   "{{.State.Health.Status}}", "- '.dockerignore'", "name: Smoke hardened Compose runtime",
                   "Dockerfile.probe.dockerignore"):
        if needle not in workflow:
            fail(f"docker-distribution.yml must contain {needle!r}")


def check_compose(checks: Checker) -> None:
    text, fail = checks.text, checks.fail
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


def check_documentation(checks: Checker) -> None:
    text, fail = checks.text, checks.fail
    # Current Docker documentation describes the image and runtime hardening.
    doc = text("docs/user/docker-installation.md")
    for needle in ("Dockerfile.runtime.dockerignore", ".dockerignore", "read_only: true", "cap_drop",
                   "no-new-privileges:true", "HEALTHCHECK", "/opt/nexus/THIRD_PARTY_NOTICES.txt",
                   "org.opencontainers.image.revision", "appartiennent à root"):
        if needle not in doc:
            fail(f"docs/user/docker-installation.md must mention {needle!r}")


def check_base_images(checks: Checker) -> None:
    text, fail = checks.text, checks.fail
    # Base images written in FROM (Dependabot follows no variable) and kept on the Java 21 line.
    images = 0
    for dockerfile in ("packaging/docker/Dockerfile", "packaging/docker/Dockerfile.runtime"):
        count, errors = base_images(dockerfile, text(dockerfile))
        images += count
        for error in errors:
            fail(error)
    if images != 3:
        fail(f"expected 3 external base images in packaging/docker, found {images}")
    if not BUILDER_IMAGE.search(text("packaging/docker/Dockerfile")):
        fail("packaging/docker/Dockerfile: the builder must be a maven image on eclipse-temurin 21")
    for error in dependabot_errors(".github/dependabot.yml", text(".github/dependabot.yml")):
        fail(error)


def check_environment(checks: Checker) -> None:
    fail = checks.fail
    compose = checks.text("packaging/docker/docker-compose.yml.template")
    # Variables of the code: a value set in .env that never reaches the container is silently lost.
    for error in compose_environment_errors(compose, environment_variables(checks.root), COMPOSE_EXCLUSIONS, COMPOSE_ASSIGNED):
        fail(error)


def main() -> int:
    checks = Checker(Path.cwd(), prefix="docker contract drift", reject_empty=False)
    for check in (check_dockerfiles, check_ignore_files, check_workflow, check_compose, check_documentation,
                  check_base_images, check_environment):
        check(checks)
    print("docker-image-hardening-contracts=PASS")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
