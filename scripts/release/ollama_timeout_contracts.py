#!/usr/bin/env python3
"""Contrat du délai par défaut de NEXUS_OLLAMA_TIMEOUT_SECONDS (AUD-PRF-02)."""
from pathlib import Path
import re


def main() -> int:
    root = Path.cwd()
    PROVIDER = "core/src/main/java/com/nexus/search/semantic/ollama/OllamaEmbeddingProvider.java"
    PAGE = "docs/developer/semantic-search.md"


    def drift(source: str, page: str):
        code = re.findall(r"DEFAULT_TIMEOUT\s*=\s*Duration\.ofSeconds\((\d+)\)", source)
        if len(code) != 1:
            return f"ollama timeout contract drift: {PROVIDER} must declare one DEFAULT_TIMEOUT in seconds"
        documented = re.findall(r"^NEXUS_OLLAMA_TIMEOUT_SECONDS\s+(\d+) par défaut", page, re.MULTILINE)
        if documented != code:
            return (
                f"ollama timeout contract drift: {PAGE} states the default of NEXUS_OLLAMA_TIMEOUT_SECONDS as "
                f"{documented or 'missing'}, {PROVIDER} applies {code[0]}"
            )
        return None


    provider_source = (root / PROVIDER).read_text(encoding="utf-8")
    semantic_page = (root / PAGE).read_text(encoding="utf-8")
    problem = drift(provider_source, semantic_page)
    if problem:
        raise SystemExit(problem)
    # Self-tests: a divergent page value and a divergent code value are both rejected.
    for label, changed_source, changed_page in (
        ("page value", provider_source, semantic_page.replace("TIMEOUT_SECONDS            120 par défaut", "TIMEOUT_SECONDS            60 par défaut", 1)),
        ("code value", re.sub(r"DEFAULT_TIMEOUT = Duration\.ofSeconds\(\d+\)", "DEFAULT_TIMEOUT = Duration.ofSeconds(90)", provider_source, 1), semantic_page),
    ):
        if (changed_source, changed_page) == (provider_source, semantic_page):
            raise SystemExit(f"ollama timeout contract self-test: {label} fixture not found")
        rejected = drift(changed_source, changed_page)
        if not rejected or "ollama timeout contract drift" not in rejected:
            raise SystemExit(f"ollama timeout contract self-test: a divergent {label} was not rejected ({rejected!r})")
    print("ollama-timeout-contract=PASS")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
