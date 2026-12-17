#!/usr/bin/env python3
"""Vérifie le rapport d'un banc de performance secondaire contre son seuil versionné.

Usage : verify-benchmark-thresholds.py <banc> <rapport.json>

Bancs : redaction, heap, lucene, git, scanner (le benchmark d'échelle relève de
verify-scale-budgets.py). Les seuils sont les constantes ci-dessous ; la page
docs/developer/ci-and-supply-chain.md#openspec-performance-benchmark-thresholds les
énonce avec le relevé daté qui les fonde.

Code de sortie : 0 mesure dans le seuil ; 1 seuil franchi, rapport absent ou champ
manquant ; 2 banc inconnu ou usage invalide.
"""

import json
import math
import sys
from pathlib import Path

MIB = 1024 * 1024

# Débit de redaction (`SensitiveContentRedactor.redact`), en MiB de caractères par seconde, par
# corpus du banc, et part minimale des neuf passes de jetons sans filtre dans `redact`.
REDACTION_MIN_MIB_PER_SECOND = {'ordinaryCode1MiB': 1.0, 'indexingHeapSyntheticCorpus': 1.0}
REDACTION_MIN_TOKEN_PASSES_SHARE = 0.60

# Pic de heap vivant (octets, après collection forcée) d'un rebuild complet, par profil du banc.
HEAP_MAX_PEAK_LIVE_BYTES = {'ci': 48 * MIB, 'full': 256 * MIB}

# Planchers du gain p95 du prototype persistant (Lucene, par domaine) et du cache chaud (Git).
LUCENE_MIN_SEARCH_P95_IMPROVEMENT = 0.50
GIT_MIN_WARM_P95_IMPROVEMENT = 0.20

# Budget de durée du scan du banc du scanner (ms), par profil.
SCANNER_MAX_SCAN_MS = {'ci': 5_000, 'full': 30_000}


class Failure(Exception):
    """Mesure hors seuil, rapport absent ou champ manquant."""


def field(report: dict, *path: str):
    """Valeur imbriquée du rapport, ou Failure nommant le champ absent."""
    value = report
    for key in path:
        if not isinstance(value, dict) or key not in value or value[key] is None:
            raise Failure(f"champ absent du rapport : {'.'.join(path)}")
        value = value[key]
    return value


def number(report: dict, *path: str) -> float:
    value = field(report, *path)
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        raise Failure(f"champ non numérique : {'.'.join(path)}={value!r}")
    if not math.isfinite(value):
        raise Failure(f"champ non fini : {'.'.join(path)}={value!r}")
    return float(value)


def verify_redaction(report: dict) -> list[str]:
    lines = []
    corpora = field(report, 'corpora')
    for corpus, floor in REDACTION_MIN_MIB_PER_SECOND.items():
        chars = number(corpora, corpus, 'chars')
        redact_ms = number(corpora, corpus, 'redactMs')
        if redact_ms <= 0:
            raise Failure(f"corpus {corpus} : redactMs={redact_ms} non exploitable")
        throughput = chars / MIB / (redact_ms / 1000.0)
        if throughput < floor:
            raise Failure(f"corpus {corpus} : débit de redaction {throughput:.2f} MiB/s sous le seuil {floor} MiB/s "
                          f"({chars:.0f} caractères en {redact_ms:.1f} ms)")
        lines.append(f"redaction-{corpus}-mib-per-second={throughput:.2f} threshold>={floor}")
        share = number(corpora, corpus, 'tokenPassesShareOfRedact')
        if share < REDACTION_MIN_TOKEN_PASSES_SHARE:
            raise Failure(f"corpus {corpus} : part des passes de jetons {share:.2f} de redact sous le seuil "
                          f"{REDACTION_MIN_TOKEN_PASSES_SHARE} (le pré-filtre ne retire plus le coût des passes)")
        lines.append(f"redaction-{corpus}-token-passes-share={share:.2f} threshold>={REDACTION_MIN_TOKEN_PASSES_SHARE}")
    return lines


def verify_heap(report: dict) -> list[str]:
    profile = field(report, 'profile')
    if profile not in HEAP_MAX_PEAK_LIVE_BYTES:
        raise Failure(f"profil inconnu : {profile!r}")
    files = number(report, 'files')
    peak = number(report, 'peakLiveHeapBytes')
    probes = number(report, 'liveProbes')
    # Le pic vivant ne vient que de la sonde périodique : sans sonde, il vaut 0 et passerait tous les seuils.
    if probes < 1 or peak <= 0:
        raise Failure(f"profil {profile} : aucune mesure de heap vivant (liveProbes={probes:.0f}, "
                      f"peakLiveHeapBytes={peak:.0f}), le rebuild est trop court pour être sondé")
    ceiling = HEAP_MAX_PEAK_LIVE_BYTES[profile]
    if peak > ceiling:
        raise Failure(f"profil {profile} : pic de heap vivant {peak / MIB:.1f} MiB pour {files:.0f} fichiers "
                      f"au-dessus du seuil {ceiling / MIB:.0f} MiB")
    return [f"heap-{profile}-peak-live-mib={peak / MIB:.1f} files={files:.0f} probes={probes:.0f} "
            f"threshold<={ceiling / MIB:.0f}"]


def verify_lucene(report: dict) -> list[str]:
    lines = []
    for domain in ('lexical', 'semantic'):
        gain = number(report, domain, 'search', 'p95ImprovementRatio')
        if gain < LUCENE_MIN_SEARCH_P95_IMPROVEMENT:
            raise Failure(f"domaine {domain} : gain p95 de la recherche {gain:.3f} sous le plancher "
                          f"{LUCENE_MIN_SEARCH_P95_IMPROVEMENT}")
        lines.append(f"lucene-{domain}-search-p95-improvement={gain:.3f} threshold>={LUCENE_MIN_SEARCH_P95_IMPROVEMENT}")
    return lines


def verify_git(report: dict) -> list[str]:
    gain = number(report, 'latency', 'warmP95ImprovementRatio')
    if gain < GIT_MIN_WARM_P95_IMPROVEMENT:
        raise Failure(f"cache Git : gain p95 à chaud {gain:.3f} sous le plancher {GIT_MIN_WARM_P95_IMPROVEMENT}")
    return [f"git-warm-p95-improvement={gain:.3f} threshold>={GIT_MIN_WARM_P95_IMPROVEMENT}"]


def verify_scanner(report: dict) -> list[str]:
    profile = field(report, 'profile')
    if profile not in SCANNER_MAX_SCAN_MS:
        raise Failure(f"profil inconnu : {profile!r}")
    scan_ms = number(report, 'scanMs')
    budget = SCANNER_MAX_SCAN_MS[profile]
    if scan_ms > budget:
        raise Failure(f"profil {profile} ({number(report, 'files'):.0f} fichiers) : scanMs={scan_ms:.0f} "
                      f"au-dessus du budget {budget} ms")
    return [f"scanner-{profile}-scan-ms={scan_ms:.0f} threshold<={budget}"]


BENCHES = {
    'redaction': verify_redaction,
    'heap': verify_heap,
    'lucene': verify_lucene,
    'git': verify_git,
    'scanner': verify_scanner,
}


def verify(bench: str, report_path: Path) -> list[str]:
    path = Path(report_path)
    if not path.is_file() or path.stat().st_size == 0:
        raise Failure(f"rapport absent ou vide : {path}")
    try:
        report = json.loads(path.read_text(encoding='utf-8'))
    except ValueError as error:
        raise Failure(f"rapport illisible : {path} ({error})") from error
    if not isinstance(report, dict):
        raise Failure(f"rapport illisible : {path} n'est pas un objet JSON")
    return BENCHES[bench](report)


def main(arguments: list[str]) -> int:
    if len(arguments) != 2 or arguments[0] not in BENCHES:
        print(__doc__, file=sys.stderr)
        return 2
    try:
        lines = verify(arguments[0], Path(arguments[1]))
    except Failure as failure:
        print(f"benchmark threshold ({arguments[0]}) : {failure}", file=sys.stderr)
        return 1
    for line in lines:
        print(line)
    print(f"benchmark-thresholds-{arguments[0]}=PASS")
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
