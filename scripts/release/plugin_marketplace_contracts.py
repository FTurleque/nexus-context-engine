#!/usr/bin/env python3
"""Contrat des plugins Claude Code du dépôt : chaque marketplace est épinglé par le SHA complet d'un commit (AUD-DEP-10)."""
import json
import re
from pathlib import Path

from contract_checks import Checker

SETTINGS = ".claude/settings.json"
FULL_SHA = re.compile(r"[0-9a-f]{40}")


def marketplace_errors(settings: dict) -> list[str]:
    """Errors of the declared marketplaces, then of the enabled plugins without a declared marketplace."""
    marketplaces = settings.get("extraKnownMarketplaces", {})
    errors = []
    for name, entry in sorted(marketplaces.items()):
        ref = entry.get("source", {}).get("ref")
        if ref is None:
            errors.append(f"marketplace {name} has no ref, pin the full SHA of a reviewed commit")
        elif not FULL_SHA.fullmatch(str(ref)):
            errors.append(f"marketplace {name} has ref {ref!r}, not the full lowercase SHA of a commit")
    for plugin in sorted(settings.get("enabledPlugins", {})):
        name, separator, marketplace = plugin.rpartition("@")
        if not (name and separator) or marketplace not in marketplaces:
            errors.append(f"plugin {plugin} names no marketplace declared in extraKnownMarketplaces")
    return errors


def main() -> int:
    checks = Checker(Path.cwd(), prefix="plugin marketplace contract drift")
    settings = json.loads(checks.text(SETTINGS))
    if not settings.get("extraKnownMarketplaces"):
        checks.fail(f"{SETTINGS} declares no marketplace")
    for error in marketplace_errors(settings):
        checks.fail(f"{SETTINGS}: {error}")
    print("plugin-marketplace-contract=PASS")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
