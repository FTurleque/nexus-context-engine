#!/usr/bin/env python3
"""Contrat des seuils de benchmark de performance (performance-benchmark-thresholds)."""
from pathlib import Path
import importlib.util
import re


def main() -> int:
    root = Path.cwd()
    PAGE = "docs/developer/indexing-corpus-limits.md"
    TABLE = "docs/developer/ci-and-supply-chain.md"
    SCRIPT = "scripts/verify-benchmark-thresholds.py"
    WORKFLOWS = {
        "redaction": ".github/workflows/redaction-throughput-benchmark.yml",
        "heap": ".github/workflows/indexing-heap-benchmark.yml",
        "lucene": ".github/workflows/lucene-lifecycle-benchmark.yml",
        "git": ".github/workflows/git-context-cache-qualification.yml",
        "scanner": ".github/workflows/scanner-corpus-benchmark.yml",
    }
    SCANNER_WORKFLOW = WORKFLOWS["scanner"]


    def applied_thresholds() -> dict:
        spec = importlib.util.spec_from_file_location("benchmark_thresholds", root / SCRIPT)
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        mib = module.MIB
        return {
            "redaction-throughput": set(module.REDACTION_MIN_MIB_PER_SECOND.values()),
            "redaction-share": {module.REDACTION_MIN_TOKEN_PASSES_SHARE},
            "heap": {profile: ceiling / mib for profile, ceiling in module.HEAP_MAX_PEAK_LIVE_BYTES.items()},
            "lucene": {module.LUCENE_MIN_SEARCH_P95_IMPROVEMENT},
            "git": {module.GIT_MIN_WARM_P95_IMPROVEMENT},
            "scanner": dict(module.SCANNER_MAX_SCAN_MS),
        }


    def decimal(text: str) -> float:
        return float(text.replace(" ", "").replace(",", "."))


    def stated_thresholds(text: str) -> dict:
        """Thresholds of the table 'Banc | Mesure retenue | Seuil | Marge' of the OpenSpec section."""
        rows = {}
        for line in text.splitlines():
            cells = [cell.strip() for cell in line.strip().strip("|").split("|")]
            if len(cells) != 4 or cells[0] not in ("Redaction", "Heap", "Lucene", "Git", "Scanner"):
                continue
            bench, measure, threshold = cells[0], cells[1], cells[2]
            if bench == "Redaction":
                key = "redaction-share" if "tokenPassesShareOfRedact" in measure else "redaction-throughput"
                match = re.fullmatch(r"au moins ([\d,]+)(?: Mio/s)?", threshold)
                rows[key] = {decimal(match.group(1))} if match else None
            elif bench in ("Lucene", "Git"):
                match = re.fullmatch(r"au moins ([\d,]+)", threshold)
                rows[bench.lower()] = {decimal(match.group(1))} if match else None
            else:
                found = re.findall(r"([\d ]+?)\s*(?:Mio|ms) \(`(ci|full)`\)", threshold)
                rows[bench.lower()] = {profile: decimal(value) for value, profile in found} or None
        return rows


    def budgets_of_page(page: str) -> dict[str, int]:
        match = re.search(r"budget de scan de `ci` : (?P<ci>[\d ]+) ms, `full` : (?P<full>[\d ]+) ms", page)
        if not match:
            raise SystemExit(f"benchmark threshold contract drift: {PAGE} must state 'budget de scan de `ci` : N ms, `full` : N ms'")
        return {name: int(match.group(name).replace(" ", "")) for name in ("ci", "full")}


    def drift(page: str, table: str, workflows: dict[str, str], applied: dict) -> str | None:
        for bench, workflow in WORKFLOWS.items():
            if f"verify-benchmark-thresholds.py {bench} " not in workflows[bench]:
                return f"benchmark threshold contract drift: {workflow} must verify the {bench} report with {SCRIPT}"
        stated = stated_thresholds(table)
        for key, value in applied.items():
            if stated.get(key) is None:
                return f"benchmark threshold contract drift: {TABLE} has no readable threshold for {key} in its OpenSpec table"
            if stated[key] != value:
                return (f"benchmark threshold contract drift: {TABLE} states {stated[key]} for {key} "
                        f"but {SCRIPT} applies {value}")
        budgets = budgets_of_page(page)
        if budgets != applied["scanner"]:
            return (f"benchmark threshold contract drift: {PAGE} states {budgets} but {SCANNER_WORKFLOW} applies "
                    f"{applied['scanner']} through {SCRIPT}")
        cited = re.findall(r"\]\((?:\.\./)+project/history/([\w.-]+\.md)\)", page)
        if not cited:
            return f"benchmark threshold contract drift: {PAGE} must cite the dated measure of docs/project/history/"
        return None


    page = (root / PAGE).read_text(encoding="utf-8")
    table = (root / TABLE).read_text(encoding="utf-8")
    workflows = {bench: (root / path).read_text(encoding="utf-8") for bench, path in WORKFLOWS.items()}
    applied = applied_thresholds()
    problem = drift(page, table, workflows, applied)
    if problem:
        raise SystemExit(problem)
    for history in set(re.findall(r"\]\((?:\.\./)+project/history/([\w.-]+\.md)\)", page)):
        if not (root / "docs/project/history" / history).is_file():
            raise SystemExit(f"benchmark threshold contract drift: {PAGE} cites a missing measure {history}")

    # Self-tests: each divergent copy is rejected and names the file and the threshold.
    for label, changed_page, changed_table, key in (
        ("scanner budget of the limits page", page.replace("`full` : 30 000 ms", "`full` : 31 000 ms", 1), table, "{'ci': 5000, 'full': 31000}"),
        ("redaction throughput", page, table.replace("au moins 1,0 Mio/s", "au moins 2,0 Mio/s", 1), "redaction-throughput"),
        ("redaction share", page, table.replace("| au moins 0,60 |", "| au moins 0,70 |", 1), "redaction-share"),
        ("heap ceiling", page, table.replace("au plus 48 Mio (`ci`)", "au plus 64 Mio (`ci`)", 1), "heap"),
        ("lucene floor", page, table.replace("| au moins 0,50 |", "| au moins 0,40 |", 1), "lucene"),
        ("git floor", page, table.replace("| au moins 0,20 |", "| au moins 0,10 |", 1), "git"),
    ):
        rejected = drift(changed_page, changed_table, workflows, applied)
        if not rejected or key not in rejected or not (PAGE in rejected or TABLE in rejected):
            raise SystemExit(f"benchmark threshold contract self-test: a divergent {label} was not rejected ({rejected!r})")
    silent = dict(workflows, heap=workflows["heap"].replace("verify-benchmark-thresholds.py heap ", "verify-heap.py "))
    rejected = drift(page, table, silent, applied)
    if not rejected or WORKFLOWS["heap"] not in rejected:
        raise SystemExit("benchmark threshold contract self-test: a workflow that no longer verifies its bench was not rejected")
    print("benchmark-threshold-contracts=PASS")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
