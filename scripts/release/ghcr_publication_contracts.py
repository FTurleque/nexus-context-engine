#!/usr/bin/env python3
"""Contrat de publication GHCR : seul le workflow de release publie (AUD-DEP-34)."""
import re
from pathlib import Path
from contract_checks import Checker


def main() -> int:
    fail = Checker(Path.cwd(), prefix="ghcr publication contract drift").fail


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
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
