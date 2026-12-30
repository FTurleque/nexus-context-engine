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
    SCALE_PAGE = "docs/developer/scale-regression-benchmark.md"
    SCALE_SCRIPT = "scripts/verify-scale-budgets.py"
    WORKFLOWS = {
        "redaction": ".github/workflows/redaction-throughput-benchmark.yml",
        "heap": ".github/workflows/indexing-heap-benchmark.yml",
        "lucene": ".github/workflows/lucene-lifecycle-benchmark.yml",
        "git": ".github/workflows/git-context-cache-qualification.yml",
        "scanner": ".github/workflows/scanner-corpus-benchmark.yml",
    }
    SCANNER_WORKFLOW = WORKFLOWS["scanner"]


    def load(script: str):
        spec = importlib.util.spec_from_file_location("benchmark_thresholds", root / script)
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        return module


    def applied_thresholds() -> dict:
        module = load(SCRIPT)
        mib = module.MIB
        return {
            "redaction-throughput": {**module.REDACTION_MIN_MIB_PER_SECOND,
                                     **module.REDACTION_FORMAT_MIN_MIB_PER_SECOND},
            "redaction-hostile": {"patterns": module.REDACTION_HOSTILE_PATTERNS,
                                  "factor": module.REDACTION_DOUBLE_SIZE_FACTOR,
                                  "tolerance-ms": module.REDACTION_DOUBLE_SIZE_TOLERANCE_MS},
            "redaction-share": {module.REDACTION_MIN_TOKEN_PASSES_SHARE},
            "heap": {profile: ceiling / mib for profile, ceiling in module.HEAP_MAX_PEAK_LIVE_BYTES.items()},
            "lucene": {module.LUCENE_MIN_SEARCH_P95_IMPROVEMENT},
            "git": {module.GIT_MIN_WARM_P95_IMPROVEMENT},
            "scanner": dict(module.SCANNER_MAX_SCAN_MS),
        }


    def applied_scale_limits() -> dict:
        module = load(SCALE_SCRIPT)
        return {
            "Pas SQLite du premier saut": module.STRUCTURAL_GRAPH_MAX_STEPS["firstHopSteps"],
            "Pas SQLite du second saut": module.STRUCTURAL_GRAPH_MAX_STEPS["secondHopSteps"],
            "Appels au fournisseur, première indexation": module.SEMANTIC_SEGMENT_MAX_PROVIDER_CALLS,
            "Segments envoyés, première indexation": module.SEMANTIC_SEGMENT_SHAPE["expectedSegments"],
            "Segments envoyés pour le fichier à la borne et pour le fichier au-delà":
                module.SEMANTIC_SEGMENT_SHAPE["maxSegmentsPerFile"],
            "Segments envoyés après la modification d'un fichier":
                module.SEMANTIC_SEGMENT_SHAPE["expectedReindexedSegments"],
        }


    def decimal(text: str) -> float:
        return float(text.replace(" ", "").replace(",", "."))


    def stated_thresholds(text: str) -> dict:
        """Thresholds of the table 'Banc | Mesure retenue | Seuil | Marge' of the OpenSpec section."""
        rows = {}
        for line in text.splitlines():
            cells = [cell.strip() for cell in line.strip().strip("|").split("|")]
            if len(cells) != 4 or cells[0] not in ("Redaction", "Redaction hostile", "Heap", "Lucene", "Git", "Scanner"):
                continue
            bench, measure, threshold = cells[0], cells[1], cells[2]
            if bench == "Redaction" and "tokenPassesShareOfRedact" in measure:
                match = re.fullmatch(r"au moins ([\d,]+)", threshold)
                rows["redaction-share"] = {decimal(match.group(1))} if match else None
            elif bench == "Redaction":
                floors = re.findall(r"au moins ([\d,]+) Mio/s \(([^)]+)\)", threshold)
                rows["redaction-throughput"] = {
                    corpus: decimal(value) for value, corpora in floors for corpus in re.findall(r"`(\w+)`", corpora)
                } or None
            elif bench == "Redaction hostile":
                patterns = re.search(r"\((\d+)\)", measure)
                match = re.fullmatch(r"moins de (\d+) fois la taille simple, plus (\d+) ms", threshold)
                rows["redaction-hostile"] = {
                    "patterns": int(patterns.group(1)), "factor": int(match.group(1)), "tolerance-ms": int(match.group(2)),
                } if patterns and match else None
            elif bench in ("Lucene", "Git"):
                match = re.fullmatch(r"au moins ([\d,]+)", threshold)
                rows[bench.lower()] = {decimal(match.group(1))} if match else None
            else:
                found = re.findall(r"([\d ]+?)\s*(?:Mio|ms) \(`(ci|full)`\)", threshold)
                rows[bench.lower()] = {profile: decimal(value) for value, profile in found} or None
        return rows


    def scale_drift(text: str, limits: dict) -> str | None:
        """Table 'Compte | Règle | Relevé': a ceiling is 1.20 times its measure, any other count is an equality."""
        rows = {}
        for line in text.splitlines():
            cells = [cell.strip() for cell in line.strip().strip("|").split("|")]
            if len(cells) == 3 and cells[0] in limits:
                rows[cells[0]] = cells[1:]
        for label, limit in limits.items():
            if label not in rows:
                return f"benchmark threshold contract drift: {SCALE_PAGE} has no row '{label}'"
            rule, measure = rows[label]
            stated = re.search(r"\d[\d ]*", rule)
            measured = re.match(r"\d[\d ]*", measure)
            if not stated or not measured or int(stated.group().replace(" ", "")) != limit:
                return (f"benchmark threshold contract drift: {SCALE_PAGE} states '{rule}' for '{label}' "
                        f"but {SCALE_SCRIPT} applies {limit}")
            count = int(measured.group().replace(" ", ""))
            if limit != (count * 6 // 5 if rule.startswith("au plus") else count):
                return (f"benchmark threshold contract drift: {SCALE_PAGE} measures {count} for '{label}', "
                        f"which does not give the limit {limit}")
        return None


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
    scale_page = (root / SCALE_PAGE).read_text(encoding="utf-8")
    scale_limits = applied_scale_limits()
    problem = drift(page, table, workflows, applied) or scale_drift(scale_page, scale_limits)
    if problem:
        raise SystemExit(problem)
    for history in set(re.findall(r"\]\((?:\.\./)+project/history/([\w.-]+\.md)\)", page)):
        if not (root / "docs/project/history" / history).is_file():
            raise SystemExit(f"benchmark threshold contract drift: {PAGE} cites a missing measure {history}")

    # Self-tests: each divergent copy is rejected and names the file and the threshold.
    for label, changed_page, changed_table, key in (
        ("scanner budget of the limits page", page.replace("`full` : 30 000 ms", "`full` : 31 000 ms", 1), table, "{'ci': 5000, 'full': 31000}"),
        ("redaction throughput", page, table.replace("au moins 1,0 Mio/s", "au moins 2,0 Mio/s", 1), "redaction-throughput"),
        ("script redaction floor", page, table.replace("au moins 0,74 Mio/s", "au moins 0,50 Mio/s", 1), "redaction-throughput"),
        ("list of redaction corpora", page, table.replace("`yaml`, ", "", 1), "redaction-throughput"),
        ("hostile factor", page, table.replace("moins de 3 fois la taille simple", "moins de 4 fois la taille simple", 1), "redaction-hostile"),
        ("hostile tolerance", page, table.replace("plus 200 ms |", "plus 400 ms |", 1), "redaction-hostile"),
        ("hostile pattern count", page, table.replace("motif hostile (18)", "motif hostile (17)", 1), "redaction-hostile"),
        ("redaction share", page, table.replace("| au moins 0,60 |", "| au moins 0,70 |", 1), "redaction-share"),
        ("heap ceiling", page, table.replace("au plus 48 Mio (`ci`)", "au plus 64 Mio (`ci`)", 1), "heap"),
        ("lucene floor", page, table.replace("| au moins 0,50 |", "| au moins 0,40 |", 1), "lucene"),
        ("git floor", page, table.replace("| au moins 0,20 |", "| au moins 0,10 |", 1), "git"),
    ):
        rejected = drift(changed_page, changed_table, workflows, applied)
        if not rejected or key not in rejected or not (PAGE in rejected or TABLE in rejected):
            raise SystemExit(f"benchmark threshold contract self-test: a divergent {label} was not rejected ({rejected!r})")
    # A script that relaxes one floor to a value another corpus already has is refused too.
    relaxed = dict(applied, **{"redaction-throughput": dict(applied["redaction-throughput"], yaml=0.74)})
    if "redaction-throughput" not in (drift(page, table, workflows, relaxed) or ""):
        raise SystemExit("benchmark threshold contract self-test: a relaxed yaml floor was not rejected")
    for label, limit in scale_limits.items():
        if label not in (scale_drift(scale_page, dict(scale_limits, **{label: limit + 1})) or ""):
            raise SystemExit(f"benchmark threshold contract self-test: a relaxed '{label}' was not rejected")
    both = scale_drift(scale_page.replace("au plus 334", "au plus 400"),
                       dict(scale_limits, **{"Appels au fournisseur, première indexation": 400}))
    if "does not give the limit 400" not in (both or ""):
        raise SystemExit("benchmark threshold contract self-test: a ceiling away from its measure was not rejected")
    silent = dict(workflows, heap=workflows["heap"].replace("verify-benchmark-thresholds.py heap ", "verify-heap.py "))
    rejected = drift(page, table, silent, applied)
    if not rejected or WORKFLOWS["heap"] not in rejected:
        raise SystemExit("benchmark threshold contract self-test: a workflow that no longer verifies its bench was not rejected")
    print("benchmark-threshold-contracts=PASS")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
