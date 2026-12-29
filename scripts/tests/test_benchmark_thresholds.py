"""Contrats des seuils des bancs secondaires : dans le seuil, hors seuil, rapport incomplet, banc inconnu."""

import contextlib
import copy
import importlib.util
import io
import json
from pathlib import Path
import tempfile
import unittest

SPEC = importlib.util.spec_from_file_location(
    'benchmark_thresholds', Path(__file__).resolve().parents[1] / 'verify-benchmark-thresholds.py')
THRESHOLDS = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(THRESHOLDS)

MIB = 1024 * 1024

FORMATS = ('yaml', 'json', 'markdown', 'script')

REPORTS = {
    'redaction': {
        'corpora': {
            'ordinaryCode1MiB': {'chars': 1_048_788, 'redactMs': 300.0, 'tokenPassesShareOfRedact': 0.95},
            'indexingHeapSyntheticCorpus': {'chars': 3_643_630, 'redactMs': 800.0, 'tokenPassesShareOfRedact': 0.9},
            **{name: {'chars': MIB, 'redactMs': 300.0, 'seededValues': 40, 'maskedValues': 40} for name in FORMATS},
        },
        'hostilePatterns': [{'pattern': f'motif{index}=', 'singleMs': 1_000.0, 'doubleMs': 2_000.0}
                            for index in range(18)],
    },
    'heap': {'profile': 'ci', 'files': 2000, 'liveProbes': 60, 'peakLiveHeapBytes': 25 * MIB},
    'lucene': {'lexical': {'search': {'p95ImprovementRatio': 0.8}}, 'semantic': {'search': {'p95ImprovementRatio': 0.9}}},
    'git': {'latency': {'warmP95ImprovementRatio': 0.6}},
    'scanner': {
        'profile': 'ci', 'files': 2000, 'scanMs': 300,
        'mixedCorpus': {'scanMs': 300, 'filesByType': {name: {'generated': 500, 'retained': 500} for name in FORMATS}},
    },
}


class BenchmarkThresholdsTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.directory = Path(self.temporary.name)

    def run_main(self, bench, report):
        path = self.directory / 'report.json'
        if report is not None:
            path.write_text(json.dumps(report) if not isinstance(report, str) else report)
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = THRESHOLDS.main([bench, str(path)])
        return code, out.getvalue(), err.getvalue()

    def test_every_bench_accepts_a_measure_inside_its_threshold(self):
        for bench, report in REPORTS.items():
            with self.subTest(bench=bench):
                code, out, err = self.run_main(bench, report)
                self.assertEqual(0, code, err)
                self.assertIn('threshold', out)
                self.assertIn(f'benchmark-thresholds-{bench}=PASS', out)

    def test_redaction_fails_under_its_throughput_floor_and_names_corpus_measure_and_threshold(self):
        report = copy.deepcopy(REPORTS['redaction'])
        report['corpora']['indexingHeapSyntheticCorpus']['redactMs'] = 20_000.0
        code, _, err = self.run_main('redaction', report)
        self.assertEqual(1, code)
        self.assertIn('indexingHeapSyntheticCorpus', err)
        self.assertIn('MiB/s', err)
        self.assertIn('seuil 1.0', err)

    def test_redaction_fails_when_the_prefilter_gain_disappears(self):
        report = copy.deepcopy(REPORTS['redaction'])
        report['corpora']['ordinaryCode1MiB']['tokenPassesShareOfRedact'] = 0.45
        code, _, err = self.run_main('redaction', report)
        self.assertEqual(1, code)
        self.assertIn('ordinaryCode1MiB', err)
        self.assertIn('0.45', err)

    def test_heap_fails_above_its_peak_and_names_peak_files_and_threshold(self):
        report = dict(REPORTS['heap'], peakLiveHeapBytes=200 * MIB)
        code, _, err = self.run_main('heap', report)
        self.assertEqual(1, code)
        self.assertIn('200.0 MiB', err)
        self.assertIn('2000 fichiers', err)
        self.assertIn('48 MiB', err)

    def test_heap_rejects_an_unknown_profile(self):
        code, _, err = self.run_main('heap', dict(REPORTS['heap'], profile='huge'))
        self.assertEqual(1, code)
        self.assertIn('profil inconnu', err)

    def test_git_fails_under_its_floor_and_names_gain_and_floor(self):
        code, _, err = self.run_main('git', {'latency': {'warmP95ImprovementRatio': 0.05}})
        self.assertEqual(1, code)
        self.assertIn('0.050', err)
        self.assertIn('0.2', err)

    def test_lucene_fails_under_its_floor_and_names_the_domain(self):
        report = copy.deepcopy(REPORTS['lucene'])
        report['semantic']['search']['p95ImprovementRatio'] = 0.1
        code, _, err = self.run_main('lucene', report)
        self.assertEqual(1, code)
        self.assertIn('semantic', err)
        self.assertIn('0.100', err)
        self.assertIn('0.5', err)

    def test_scanner_fails_above_its_budget_and_shows_scan_ms_and_budget(self):
        code, _, err = self.run_main('scanner', dict(REPORTS['scanner'], scanMs=7_000))
        self.assertEqual(1, code)
        self.assertIn('scanMs=7000', err)
        self.assertIn('5000 ms', err)

    def test_scanner_budget_of_the_full_profile_is_looser(self):
        code, _, _ = self.run_main('scanner', dict(REPORTS['scanner'], profile='full', scanMs=7_000))
        self.assertEqual(0, code)

    def test_scanner_names_the_type_and_both_counts_when_a_mixed_file_is_not_retained(self):
        for name in FORMATS:
            for retained in (499, 501):
                with self.subTest(type=name, retained=retained):
                    report = copy.deepcopy(REPORTS['scanner'])
                    report['mixedCorpus']['filesByType'][name]['retained'] = retained
                    code, _, err = self.run_main('scanner', report)
                    self.assertEqual(1, code)
                    self.assertIn(f'type {name} : {retained} fichier(s) retenu(s) pour 500 généré(s)', err)

    def test_scanner_mixed_corpus_has_as_many_files_as_the_java_corpus(self):
        code, _, err = self.run_main('scanner', dict(REPORTS['scanner'], files=2_001))
        self.assertEqual(1, code)
        self.assertIn('2000 fichiers au lieu des 2001', err)

    def test_scanner_mixed_corpus_shares_the_scan_budget(self):
        for scan_ms, expected in ((5_000, 0), (5_001, 1)):
            with self.subTest(scanMs=scan_ms):
                report = copy.deepcopy(REPORTS['scanner'])
                report['mixedCorpus']['scanMs'] = scan_ms
                code, _, err = self.run_main('scanner', report)
                self.assertEqual(expected, code, err)

    def test_redaction_names_the_format_and_both_counts_when_a_fake_value_is_not_masked(self):
        for name in FORMATS:
            for masked in (39, 41):
                with self.subTest(corpus=name, masked=masked):
                    report = copy.deepcopy(REPORTS['redaction'])
                    report['corpora'][name]['maskedValues'] = masked
                    code, _, err = self.run_main('redaction', report)
                    self.assertEqual(1, code)
                    self.assertIn(f'corpus {name} : {masked} valeur(s) masquée(s) pour 40 semée(s)', err)

    def test_redaction_throughput_of_a_format_holds_at_its_floor_and_fails_just_under(self):
        for name, floor in THRESHOLDS.REDACTION_FORMAT_MIN_MIB_PER_SECOND.items():
            # Une fraction de microseconde absorbe l'arrondi de 1000 / 0,74.
            for redact_ms, expected in ((1_000.0 / floor - 1e-6, 0), (1_000.0 / floor + 0.001, 1)):
                with self.subTest(corpus=name, redactMs=redact_ms):
                    report = copy.deepcopy(REPORTS['redaction'])
                    report['corpora'][name]['redactMs'] = redact_ms
                    code, _, err = self.run_main('redaction', report)
                    self.assertEqual(expected, code, err)
                    self.assertEqual(expected == 1, name in err)

    def test_script_corpus_has_its_own_floor_of_the_lowest_measure_divided_by_the_margin(self):
        for throughput, expected in ((0.7400001, 0), (0.7399, 1)):
            with self.subTest(throughput=throughput):
                report = copy.deepcopy(REPORTS['redaction'])
                report['corpora']['script']['redactMs'] = 1_000.0 / throughput
                code, _, err = self.run_main('redaction', report)
                self.assertEqual(expected, code, err)
                if expected:
                    self.assertIn('corpus script', err)
                    self.assertIn('seuil 0.74', err)

    def test_redaction_refuses_a_hostile_pattern_measured_twice(self):
        report = copy.deepcopy(REPORTS['redaction'])
        report['hostilePatterns'][17]['pattern'] = 'motif3='
        code, _, err = self.run_main('redaction', report)
        self.assertEqual(1, code)
        self.assertIn('motif "motif3=" mesuré deux fois', err)

    def test_scanner_accepts_a_zero_duration_and_refuses_a_negative_one(self):
        for scan_ms, expected in ((0, 0), (-1, 1)):
            for mixed in (False, True):
                with self.subTest(scanMs=scan_ms, mixed=mixed):
                    report = copy.deepcopy(REPORTS['scanner'])
                    (report['mixedCorpus'] if mixed else report)['scanMs'] = scan_ms
                    code, _, err = self.run_main('scanner', report)
                    self.assertEqual(expected, code, err)
                    if expected:
                        self.assertIn('mixedCorpus.scanMs=-1' if mixed else 'durée négative : scanMs=-1', err)

    def test_redaction_double_size_is_refused_from_three_times_the_single_size_plus_the_tolerance(self):
        for double_ms, expected in ((2_000.0, 0), (3_199.0, 0), (3_200.0, 1), (4_000.0, 1)):
            with self.subTest(doubleMs=double_ms):
                report = copy.deepcopy(REPORTS['redaction'])
                report['hostilePatterns'][7]['doubleMs'] = double_ms
                code, _, err = self.run_main('redaction', report)
                self.assertEqual(expected, code, err)
                if expected:
                    self.assertIn('motif7=', err)
                    self.assertIn('1000.0 ms', err)
                    self.assertIn(f'{double_ms:.1f} ms', err)

    def test_redaction_refuses_a_missing_or_unmeasured_hostile_pattern(self):
        report = copy.deepcopy(REPORTS['redaction'])
        report['hostilePatterns'].pop()
        code, _, err = self.run_main('redaction', report)
        self.assertEqual(1, code)
        self.assertIn('17 mesuré(s) pour 18 attendu(s)', err)
        report = copy.deepcopy(REPORTS['redaction'])
        report['hostilePatterns'][0]['singleMs'] = 0
        code, _, err = self.run_main('redaction', report)
        self.assertEqual(1, code)
        self.assertIn('non exploitables', err)

    def test_missing_report_fails(self):
        code, _, err = self.run_main('scanner', None)
        self.assertEqual(1, code)
        self.assertIn('rapport absent', err)

    def test_incomplete_report_names_the_missing_field(self):
        for bench, report, missing in (
            ('redaction', {'corpora': {'ordinaryCode1MiB': {'chars': 1_048_788, 'redactMs': 300.0}}}, 'tokenPassesShareOfRedact'),
            ('heap', {'profile': 'ci', 'files': 2000}, 'peakLiveHeapBytes'),
            ('heap', {'profile': 'ci', 'files': 2000, 'peakLiveHeapBytes': 1}, 'liveProbes'),
            ('lucene', {'lexical': {'search': {}}}, 'lexical.search.p95ImprovementRatio'),
            ('git', {'latency': {}}, 'latency.warmP95ImprovementRatio'),
            ('scanner', {'profile': 'ci', 'files': 2000}, 'scanMs'),
            ('scanner', {'profile': 'ci', 'files': 2000, 'scanMs': 300}, 'mixedCorpus.filesByType.yaml.generated'),
            ('redaction', dict(REPORTS['redaction'], hostilePatterns=None), 'hostilePatterns'),
            ('redaction', {'corpora': {name: REPORTS['redaction']['corpora'][name]
                                       for name in ('ordinaryCode1MiB', 'indexingHeapSyntheticCorpus')}},
             'yaml.seededValues'),
        ):
            with self.subTest(bench=bench):
                code, _, err = self.run_main(bench, report)
                self.assertEqual(1, code)
                self.assertIn('champ absent', err)
                self.assertIn(missing, err)

    def test_unreadable_report_fails(self):
        code, _, err = self.run_main('git', 'not json')
        self.assertEqual(1, code)
        self.assertIn('rapport illisible', err)

    def test_heap_rejects_a_report_without_live_probe(self):
        for probes, peak in ((0, 0), (0, 25 * MIB), (5, 0)):
            with self.subTest(liveProbes=probes, peakLiveHeapBytes=peak):
                code, _, err = self.run_main('heap', dict(REPORTS['heap'], liveProbes=probes, peakLiveHeapBytes=peak))
                self.assertEqual(1, code)
                self.assertIn('aucune mesure de heap vivant', err)
                self.assertIn(f'liveProbes={probes}', err)

    def test_heap_accepts_a_single_probe(self):
        code, _, err = self.run_main('heap', dict(REPORTS['heap'], liveProbes=1))
        self.assertEqual(0, code, err)

    def test_non_finite_values_never_pass_a_floor_or_a_ceiling(self):
        for bench, template, path in (
            ('redaction', REPORTS['redaction'], ('corpora', 'ordinaryCode1MiB', 'tokenPassesShareOfRedact')),
            ('redaction', REPORTS['redaction'], ('corpora', 'ordinaryCode1MiB', 'redactMs')),
            ('heap', REPORTS['heap'], ('peakLiveHeapBytes',)),
            ('lucene', REPORTS['lucene'], ('lexical', 'search', 'p95ImprovementRatio')),
            ('git', REPORTS['git'], ('latency', 'warmP95ImprovementRatio')),
            ('scanner', REPORTS['scanner'], ('scanMs',)),
        ):
            for literal in ('NaN', 'Infinity', '-Infinity'):
                with self.subTest(bench=bench, field=path[-1], literal=literal):
                    report = copy.deepcopy(template)
                    target = report
                    for key in path[:-1]:
                        target = target[key]
                    target[path[-1]] = '@@'
                    text = json.dumps(report).replace('"@@"', literal)
                    code, _, err = self.run_main(bench, text)
                    self.assertEqual(1, code)
                    self.assertIn('champ non fini', err)
                    self.assertIn(path[-1], err)

    def test_floors_and_ceilings_hold_at_the_exact_bound_and_one_step_beyond(self):
        epsilon = 1e-6
        for bench, template, path, bound, floor in (
            ('redaction', REPORTS['redaction'], ('corpora', 'ordinaryCode1MiB', 'tokenPassesShareOfRedact'),
             THRESHOLDS.REDACTION_MIN_TOKEN_PASSES_SHARE, True),
            ('lucene', REPORTS['lucene'], ('lexical', 'search', 'p95ImprovementRatio'),
             THRESHOLDS.LUCENE_MIN_SEARCH_P95_IMPROVEMENT, True),
            ('lucene', REPORTS['lucene'], ('semantic', 'search', 'p95ImprovementRatio'),
             THRESHOLDS.LUCENE_MIN_SEARCH_P95_IMPROVEMENT, True),
            ('git', REPORTS['git'], ('latency', 'warmP95ImprovementRatio'),
             THRESHOLDS.GIT_MIN_WARM_P95_IMPROVEMENT, True),
            ('heap', REPORTS['heap'], ('peakLiveHeapBytes',), THRESHOLDS.HEAP_MAX_PEAK_LIVE_BYTES['ci'], False),
            ('scanner', REPORTS['scanner'], ('scanMs',), THRESHOLDS.SCANNER_MAX_SCAN_MS['ci'], False),
        ):
            outside = bound - epsilon if floor else bound + (1 if bench != 'redaction' else epsilon)
            for value, expected in ((bound, 0), (outside, 1)):
                with self.subTest(bench=bench, field='.'.join(path), value=value):
                    report = copy.deepcopy(template)
                    target = report
                    for key in path[:-1]:
                        target = target[key]
                    target[path[-1]] = value
                    code, _, err = self.run_main(bench, report)
                    self.assertEqual(expected, code, err)

    def test_redaction_throughput_holds_at_the_exact_floor_and_fails_just_under(self):
        floor = THRESHOLDS.REDACTION_MIN_MIB_PER_SECOND['ordinaryCode1MiB']
        chars = MIB
        for redact_ms, expected in ((chars / MIB / floor * 1000.0, 0), (chars / MIB / floor * 1000.0 + 0.001, 1)):
            with self.subTest(redactMs=redact_ms):
                report = copy.deepcopy(REPORTS['redaction'])
                report['corpora']['ordinaryCode1MiB'].update(chars=chars, redactMs=redact_ms)
                code, _, err = self.run_main('redaction', report)
                self.assertEqual(expected, code, err)

    def test_scanner_and_heap_ceilings_of_the_full_profile(self):
        code, _, _ = self.run_main('scanner', dict(REPORTS['scanner'], profile='full', scanMs=30_000))
        self.assertEqual(0, code)
        code, _, _ = self.run_main('scanner', dict(REPORTS['scanner'], profile='full', scanMs=30_001))
        self.assertEqual(1, code)
        code, _, _ = self.run_main('heap', dict(REPORTS['heap'], profile='full', peakLiveHeapBytes=256 * MIB))
        self.assertEqual(0, code)
        code, _, _ = self.run_main('heap', dict(REPORTS['heap'], profile='full', peakLiveHeapBytes=256 * MIB + 1))
        self.assertEqual(1, code)

    def test_unknown_bench_is_a_usage_error(self):
        code, _, _ = self.run_main('scale', REPORTS['git'])
        self.assertEqual(2, code)


if __name__ == '__main__':
    unittest.main()
