#!/usr/bin/env python3
"""Contrats d'hygiène des scripts (AUD-QUA-09) : mode strict, fonctions partagées, Python embarqué, helpers de contrat.

- Tout script PowerShell actif (hors `scripts/archive/`) déclare `Set-StrictMode -Version Latest`.
- `Measure-Quality`, `Get-JavaVersionText`, `Get-JavaMajorVersion`, `Remove-NexusBuildOutput` et
  `Get-NexusToolIntegrityValue` ne sont définis que dans `scripts/lib/` (ou `scripts/archive/`, non maintenu).
- `scripts/release/test-operational-doc-contracts.sh` n'embarque aucun bloc `python3 - <<` : chaque contrat est un
  module testé de `scripts/release/`.
- `require` et `forbid` ne sont définis que dans `scripts/release/contract_checks.py`.
"""
from pathlib import Path
import re

SHARED_FUNCTIONS = (
    "Measure-Quality",
    "Get-JavaVersionText",
    "Get-JavaMajorVersion",
    "Remove-NexusBuildOutput",
    "Get-NexusToolIntegrityValue",
)
SHARED_FUNCTION_DEFINITION = re.compile(
    r"^\s*function\s+(" + "|".join(re.escape(name) for name in SHARED_FUNCTIONS) + r")\b", re.IGNORECASE | re.MULTILINE
)
STRICT_MODE = re.compile(r"^\s*Set-StrictMode\s+-Version\s+Latest\b", re.IGNORECASE | re.MULTILINE)
STRICT_MODE_OFF = re.compile(r"^\s*Set-StrictMode\s+-Off\b", re.IGNORECASE | re.MULTILINE)
# Script kept outside strict mode on purpose: it states `Set-StrictMode -Off` itself and says why. The exception
# fails once the script stops declaring it, so it cannot go stale.
STRICT_MODE_EXCEPTIONS = {
    "scripts/release/test-mcp-protocol.ps1": "JSON-RPC responses carry optional members (result or error, id or not)",
}
EMBEDDED_PYTHON = re.compile(r"^\s*python3?\s+-\s*<<", re.MULTILINE)
CONTRACT_HELPER_DEFINITION = re.compile(r"^\s*def\s+(require|forbid)\s*\(", re.MULTILINE)
OPERATIONAL_CONTRACT = "scripts/release/test-operational-doc-contracts.sh"
CHECKS_MODULE = "scripts/release/contract_checks.py"


def is_active_script(relative: str) -> bool:
    return relative.startswith("scripts/") and not relative.startswith("scripts/archive/")


def is_shared_module(relative: str) -> bool:
    return relative.startswith("scripts/lib/")


def line_of(source: str, offset: int) -> int:
    return source.count("\n", 0, offset) + 1


def powershell_violations(relative: str, source: str) -> list[str]:
    """Violations of one PowerShell script, `relative` being its repository path with `/` separators."""
    if not is_active_script(relative):
        return []
    violations = []
    if relative in STRICT_MODE_EXCEPTIONS:
        if not STRICT_MODE_OFF.search(source):
            violations.append(f"{relative}: stale strict mode exception, the script no longer declares Set-StrictMode -Off")
    elif not STRICT_MODE.search(source):
        violations.append(f"{relative}: Set-StrictMode -Version Latest is missing")
    if not is_shared_module(relative):
        for match in SHARED_FUNCTION_DEFINITION.finditer(source):
            violations.append(
                f"{relative}:{line_of(source, match.start())}: redefines {match.group(1)}, owned by scripts/lib/NexusScript.psm1"
            )
    return violations


def embedded_python_violations(relative: str, source: str) -> list[str]:
    if relative != OPERATIONAL_CONTRACT:
        return []
    return [
        f"{relative}:{line_of(source, match.start())}: embeds a python3 heredoc, move it to a module of scripts/release/"
        for match in EMBEDDED_PYTHON.finditer(source)
    ]


def contract_helper_violations(relative: str, source: str) -> list[str]:
    if not (relative.startswith("scripts/release/") and relative.endswith(".py")) or relative == CHECKS_MODULE:
        return []
    return [
        f"{relative}:{line_of(source, match.start())}: defines {match.group(1)}, use Checker of scripts/release/contract_checks.py"
        for match in CONTRACT_HELPER_DEFINITION.finditer(source)
    ]


def repository_violations(root: Path) -> list[str]:
    violations: list[str] = []
    scripts = root / "scripts"
    for pattern in ("*.ps1", "*.psm1"):
        for path in sorted(scripts.rglob(pattern)):
            relative = path.relative_to(root).as_posix()
            violations.extend(powershell_violations(relative, path.read_text(encoding="utf-8-sig")))
    contract = root / OPERATIONAL_CONTRACT
    if contract.is_file():
        violations.extend(embedded_python_violations(OPERATIONAL_CONTRACT, contract.read_text(encoding="utf-8")))
    for path in sorted((scripts / "release").glob("*.py")):
        relative = path.relative_to(root).as_posix()
        violations.extend(contract_helper_violations(relative, path.read_text(encoding="utf-8")))
    return violations


def main() -> int:
    violations = repository_violations(Path.cwd())
    if violations:
        raise SystemExit("script hygiene contract drift:\n" + "\n".join(violations))
    print("script-hygiene-contracts=PASS")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
