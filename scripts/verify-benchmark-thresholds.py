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

# Corpus par format (`NonJavaCorpus` du banc) : autant de valeurs masquées que de valeurs factices semées, et le
# même plancher de débit quand la plus basse mesure le dépasse de 1,69 fois. Celle des scripts (1,25 Mio/s) ne
# le fait pas : leur plancher est cette mesure divisée par 1,69. La part des passes de jetons ne s'applique pas,
# d'autres passes dominent. Relevé : docs/project/history/bancs-code-neuf-mesures-2026-12-29.md.
REDACTION_FORMAT_MIN_MIB_PER_SECOND = {'yaml': 1.0, 'json': 1.0, 'markdown': 1.0, 'script': 0.74}

# Motifs hostiles du banc, et durée admise à la taille double : strictement sous trois fois celle de la taille
# simple plus 200 ms. Une lecture quadratique la quadruple.
REDACTION_HOSTILE_PATTERNS = 18
REDACTION_DOUBLE_SIZE_FACTOR = 3
REDACTION_DOUBLE_SIZE_TOLERANCE_MS = 200

# Pic de heap vivant (octets, après collection forcée) d'un rebuild complet, par profil du banc.
HEAP_MAX_PEAK_LIVE_BYTES = {'ci': 48 * MIB, 'full': 256 * MIB}

# Planchers du gain p95 du prototype persistant (Lucene, par domaine) et du cache chaud (Git).
LUCENE_MIN_SEARCH_P95_IMPROVEMENT = 0.50
GIT_MIN_WARM_P95_IMPROVEMENT = 0.20

# Budget de durée du scan du banc du scanner (ms), par profil.
SCANNER_MAX_SCAN_MS = {'ci': 5_000, 'full': 30_000}

# Types du corpus mixte du scanner : même budget que le corpus Java, chaque fichier généré est retenu.
SCANNER_MIXED_TYPES = ('yaml', 'json', 'markdown', 'script')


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


def redaction_throughput(corpora: dict, corpus: str, floor: float) -> str:
    chars = number(corpora, corpus, 'chars')
    redact_ms = number(corpora, corpus, 'redactMs')
    if redact_ms <= 0:
        raise Failure(f"corpus {corpus} : redactMs={redact_ms} non exploitable")
    throughput = chars / MIB / (redact_ms / 1000.0)
    if throughput < floor:
        raise Failure(f"corpus {corpus} : débit de redaction {throughput:.2f} MiB/s sous le seuil {floor} MiB/s "
                      f"({chars:.0f} caractères en {redact_ms:.1f} ms)")
    return f"redaction-{corpus}-mib-per-second={throughput:.2f} threshold>={floor}"


def verify_redaction(report: dict) -> list[str]:
    lines = []
    corpora = field(report, 'corpora')
    for corpus, floor in REDACTION_MIN_MIB_PER_SECOND.items():
        lines.append(redaction_throughput(corpora, corpus, floor))
        share = number(corpora, corpus, 'tokenPassesShareOfRedact')
        if share < REDACTION_MIN_TOKEN_PASSES_SHARE:
            raise Failure(f"corpus {corpus} : part des passes de jetons {share:.2f} de redact sous le seuil "
                          f"{REDACTION_MIN_TOKEN_PASSES_SHARE} (le pré-filtre ne retire plus le coût des passes)")
        lines.append(f"redaction-{corpus}-token-passes-share={share:.2f} threshold>={REDACTION_MIN_TOKEN_PASSES_SHARE}")
    for corpus, floor in REDACTION_FORMAT_MIN_MIB_PER_SECOND.items():
        seeded = number(corpora, corpus, 'seededValues')
        masked = number(corpora, corpus, 'maskedValues')
        if seeded < 1 or masked != seeded:
            raise Failure(f"corpus {corpus} : {masked:.0f} valeur(s) masquée(s) pour {seeded:.0f} semée(s)")
        lines.append(f"redaction-{corpus}-masked-values={masked:.0f} expected={seeded:.0f}")
        lines.append(redaction_throughput(corpora, corpus, floor))
    lines.extend(verify_hostile_patterns(report))
    return lines


def verify_hostile_patterns(report: dict) -> list[str]:
    patterns = field(report, 'hostilePatterns')
    if not isinstance(patterns, list) or len(patterns) != REDACTION_HOSTILE_PATTERNS:
        measured = len(patterns) if isinstance(patterns, list) else 0
        raise Failure(f"motifs hostiles : {measured} mesuré(s) pour {REDACTION_HOSTILE_PATTERNS} attendu(s)")
    lines = []
    seen = set()
    for entry in patterns:
        name = json.dumps(field(entry, 'pattern'), ensure_ascii=False)
        if name in seen:
            raise Failure(f"motif {name} mesuré deux fois : {REDACTION_HOSTILE_PATTERNS} motifs distincts attendus")
        seen.add(name)
        single_ms = number(entry, 'singleMs')
        double_ms = number(entry, 'doubleMs')
        if single_ms <= 0 or double_ms <= 0:
            raise Failure(f"motif {name} : durées non exploitables ({single_ms} ms puis {double_ms} ms)")
        ceiling = REDACTION_DOUBLE_SIZE_FACTOR * single_ms + REDACTION_DOUBLE_SIZE_TOLERANCE_MS
        if double_ms >= ceiling:
            raise Failure(f"motif {name} : {single_ms:.1f} ms puis {double_ms:.1f} ms à la taille double, "
                          f"au lieu de moins de {ceiling:.1f} ms")
        lines.append(f"redaction-hostile-double-size pattern={name} single-ms={single_ms:.1f} "
                     f"double-ms={double_ms:.1f} threshold<{ceiling:.1f}")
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


def scan_duration(report: dict, *path: str) -> float:
    duration = number(report, *path)
    if duration < 0:
        raise Failure(f"durée négative : {'.'.join(path)}={duration:.0f}")
    return duration


def verify_scanner(report: dict) -> list[str]:
    profile = field(report, 'profile')
    if profile not in SCANNER_MAX_SCAN_MS:
        raise Failure(f"profil inconnu : {profile!r}")
    scan_ms = scan_duration(report, 'scanMs')
    budget = SCANNER_MAX_SCAN_MS[profile]
    if scan_ms > budget:
        raise Failure(f"profil {profile} ({number(report, 'files'):.0f} fichiers) : scanMs={scan_ms:.0f} "
                      f"au-dessus du budget {budget} ms")
    lines = [f"scanner-{profile}-scan-ms={scan_ms:.0f} threshold<={budget}"]
    total = 0
    for kind in SCANNER_MIXED_TYPES:
        generated = number(report, 'mixedCorpus', 'filesByType', kind, 'generated')
        retained = number(report, 'mixedCorpus', 'filesByType', kind, 'retained')
        if generated < 1 or retained != generated:
            raise Failure(f"corpus mixte, type {kind} : {retained:.0f} fichier(s) retenu(s) pour {generated:.0f} généré(s)")
        total += generated
        lines.append(f"scanner-{profile}-mixed-{kind}-files={retained:.0f} expected={generated:.0f}")
    files = number(report, 'files')
    if total != files:
        raise Failure(f"corpus mixte : {total:.0f} fichiers au lieu des {files:.0f} du corpus Java")
    mixed_ms = scan_duration(report, 'mixedCorpus', 'scanMs')
    if mixed_ms > budget:
        raise Failure(f"profil {profile}, corpus mixte ({files:.0f} fichiers) : scanMs={mixed_ms:.0f} "
                      f"au-dessus du budget {budget} ms")
    lines.append(f"scanner-{profile}-mixed-scan-ms={mixed_ms:.0f} threshold<={budget}")
    return lines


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
