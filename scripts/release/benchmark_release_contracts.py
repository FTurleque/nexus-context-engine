#!/usr/bin/env python3
"""Contrats du plafond de charge et de la récupération de release (AUD-TST-18, AUD-DEP-37)."""
from pathlib import Path
import re
from contract_checks import Checker


def main() -> int:
    root = Path.cwd()


    checks = Checker(root)
    text, require = checks.text, checks.require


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
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
