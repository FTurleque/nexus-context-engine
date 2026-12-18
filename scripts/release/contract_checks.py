#!/usr/bin/env python3
"""Primitives communes des contrats documentaires : lecture d'un fichier, présence et absence d'un motif.

Chaque module de contrat (`*_contracts.py`) crée un `Checker` sur la racine du dépôt avec le préfixe de
message de son domaine, puis appelle `text`, `require`, `forbid` et `fail`. Un contrat qui échoue sort par
`SystemExit` avec un message `<préfixe>: <détail>`, comme les blocs Python que `test-operational-doc-contracts.sh`
embarquait avant leur extraction.
"""
from pathlib import Path
from typing import NoReturn


class Checker:
    def __init__(
        self,
        root: Path,
        prefix: str = "documentation contract drift",
        forbid_prefix: str = "obsolete documentation contract",
        reject_empty: bool = True,
    ) -> None:
        self.root = root
        self.prefix = prefix
        self.forbid_prefix = forbid_prefix
        self.reject_empty = reject_empty

    def fail(self, message: str) -> NoReturn:
        raise SystemExit(f"{self.prefix}: {message}")

    def text(self, path: str) -> str:
        target = self.root / path
        if not target.is_file():
            self.fail(f"{path} is missing")
        value = target.read_text(encoding="utf-8")
        if self.reject_empty and not value.strip():
            raise SystemExit(f"empty contract file: {path}")
        return value

    def require(self, path: str, needle: str) -> None:
        if needle not in self.text(path):
            self.fail(f"{path} must contain {needle!r}")

    def forbid(self, path: str, needle: str) -> None:
        if needle in self.text(path):
            raise SystemExit(f"{self.forbid_prefix}: {path} still contains {needle!r}")
