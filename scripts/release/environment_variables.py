#!/usr/bin/env python3
"""Variables `NEXUS_*` lues par le code de production : littéraux Java de `core` et des adaptateurs, sources de test exclues (AUD-DEP-08, AUD-DEP-09)."""
import re
from pathlib import Path

SOURCE_ROOTS = ("core/src/main", "adapters/*/src/main")
LITERAL = re.compile(r'"(NEXUS_[A-Z0-9_]*[A-Z0-9])"')


def environment_variables(root: Path) -> list[str]:
    """Sorted names of the `"NEXUS_*"` literals of the production sources under `root`."""
    names: set[str] = set()
    for pattern in SOURCE_ROOTS:
        for directory in root.glob(pattern):
            for source in directory.rglob("*.java"):
                names.update(LITERAL.findall(source.read_text(encoding="utf-8")))
    return sorted(names)


if __name__ == "__main__":
    print("\n".join(environment_variables(Path.cwd())))
