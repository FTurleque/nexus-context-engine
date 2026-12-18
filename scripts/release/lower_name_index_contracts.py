#!/usr/bin/env python3
"""Contrat de la migration V024 des index de noms en minuscules (AUD-PRF-01)."""
from pathlib import Path


def main() -> int:
    root = Path.cwd()
    recovery = (root / "docs/developer/release-and-recovery.md").read_text(encoding="utf-8")
    for needle in ("V024__index_symbols_by_lower_name.sql", "idx_symbols_lower_name", "idx_symbols_file_lower_name"):
        if needle not in recovery:
            raise SystemExit(f"documentation contract drift: docs/developer/release-and-recovery.md must contain {needle!r}")
    print("lower-name-index-contract=PASS")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
