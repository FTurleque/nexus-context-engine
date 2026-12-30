"""Contrats du gate CI : bruit isolé, régressions et absence de baseline."""

import contextlib
import copy
import importlib.util
import io
import json
from pathlib import Path
import tempfile
import unittest

SPEC = importlib.util.spec_from_file_location(
    'scale_budgets', Path(__file__).resolve().parents[1] / 'verify-scale-budgets.py')
GATES = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(GATES)

STRUCTURAL = 'structural-graph-work-benchmark'
SEGMENTS = 'semantic-segment-benchmark'


class ScaleBudgetsTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.directory = Path(self.temporary.name)
        tier = {
            'populationMs': 289, 'populationSamplesMs': [280, 289, 290], 'databaseBytes': 1_000,
            **{name: {'p95Ms': 1} for name in (
                'symbolExact', 'symbolContains', 'symbolMissingWorstCase', 'symbolShort', 'relationContains',
                'relationShort', 'relationShortMissing', 'targeted100Files')},
        }
        self.report = {
            'profile': 'full', 'protocol': {'version': 5}, 'populationWarmupSamplesMs': [990, 350],
            'sqliteTiers': [dict(copy.deepcopy(tier), symbols=count,
                                 populationSamplesMs=[280, 289, 290] if count == 10_000 else [289])
                            for count in (10_000, 100_000, 500_000, 1_000_000)],
            'portfolio': {
                'maximumProjects': 100, 'totalFullIndexMs': 1,
                'tiers': [{'projects': projects, 'search': {'p95Ms': 1}, 'context': {'p95Ms': 1},
                           'representativeResults': 1, 'projectsRepresented': 1}
                          for projects in (10, 25, 50, 100)],
            },
            'semanticRecovery': {'documents': 1, 'initialRebuildMs': 1,
                                 'incompatibleRecoveryRebuildMs': 1, 'semanticIndexBytes': 1},
            'concurrentReadWrite': {mode: {'reader': {'failures': 0}} for mode in ('delete', 'wal')},
            'usedHeapDeltaBytes': 1, 'totalDurationMs': 1,
        }
        self.write('graph-scale-benchmark', {
            'profile': 'full', 'symbols': 1_000_000, 'relations': 1_000_000, 'graphCandidates': 1,
            'p95Ms': 1, 'heapDeltaBytes': 1, 'databaseBytes': 1,
        })
        self.write('federated-budget-scale-benchmark', {
            'projects': 100, 'globalBudget': 200_000, 'candidateBudgetTotal': 600_000,
            'candidateBudgetMultiplier': 3, 'maxPerProjectCandidateBudget': 6_000,
            'selectedTokens': 200_000, 'deterministic': True, 'durationMs': 1,
        })
        self.write('native-discovery-scale-benchmark', {
            'skills': 1_000, 'visitedEntries': 2_001, 'candidateResources': 1_000,
            'cumulativeBytes': 1, 'deterministic': True, 'durationMs': 1, 'maxDurationMs': 10_000,
        })
        self.structural = {
            'profile': 'full', 'implementations': 800, 'calls': 8_000, **GATES.STRUCTURAL_GRAPH_MAX_STEPS,
        }
        self.segments = {
            'profile': 'full', 'maxSegmentsPerFile': 32, 'expectedSegments': 402, 'sentSegments': 402,
            'limitFileSegments': 32, 'beyondLimitFileSegments': 32, 'truncatedFiles': ['au-dela.txt'],
            'providerCalls': GATES.SEMANTIC_SEGMENT_MAX_PROVIDER_CALLS,
            'expectedReindexedSegments': 19, 'reindexedSegments': 19, 'reindexedModifiedFileSegments': 19,
        }

    def write(self, name, report):
        (self.directory / (name + '.json')).write_text(json.dumps(report), encoding='utf-8')

    def baseline(self):
        self.write('scale-benchmark-base', self.report)
        (self.directory / 'scale-benchmark-base-population-comparable').touch()

    def verify(self, require_base=False):
        self.write('scale-benchmark', self.report)
        for name, report in ((STRUCTURAL, self.structural), (SEGMENTS, self.segments)):
            if report is not None:
                self.write(name, report)
        with contextlib.redirect_stdout(io.StringIO()):
            GATES.verify_reports(self.directory, require_base)

    def test_manual_full_run_needs_no_pr_baseline(self):
        self.verify()

    def test_pr_requires_base(self):
        with self.assertRaisesRegex(AssertionError, 'must measure the base'):
            self.verify(require_base=True)

    def test_isolated_population_outlier_does_not_replace_median(self):
        self.baseline()
        self.report['sqliteTiers'][0].update(populationMs=290, populationSamplesMs=[289, 990, 290])
        self.verify(require_base=True)

    def test_reported_population_regression_still_fails(self):
        self.baseline()
        self.report['sqliteTiers'][0].update(populationMs=990, populationSamplesMs=[990, 995, 989])
        with self.assertRaisesRegex(AssertionError, 'population-relative.*990.*289.*489'):
            self.verify(require_base=True)

    def test_reported_search_regression_still_fails(self):
        self.report['portfolio']['tiers'][1]['search']['p95Ms'] = 168.577
        with self.assertRaisesRegex(AssertionError, '25.*search.*168.577.*160'):
            self.verify()

    def test_short_query_over_budget_names_the_tier_the_measure_and_its_value(self):
        self.verify()
        self.report['sqliteTiers'][1]['symbolShort']['p95Ms'] = 60.5
        with self.assertRaisesRegex(AssertionError, r'100000.*short.*60\.5'):
            self.verify()
        self.report['sqliteTiers'][1]['symbolShort']['p95Ms'] = 60
        self.verify()

    def test_short_query_without_measure_fails(self):
        del self.report['sqliteTiers'][2]['symbolShort']
        with self.assertRaisesRegex(AssertionError, '500000.*short-missing'):
            self.verify()

    def test_short_usage_query_over_budget_names_the_tier_and_its_value(self):
        budgets = {'relationShort': (10, 10, 10, 15), 'relationShortMissing': (8, 8, 8, 12)}
        for measure, limits in budgets.items():
            for tier, limit in zip(self.report['sqliteTiers'], limits):
                with self.subTest(measure=measure, symbols=tier['symbols']):
                    tier[measure]['p95Ms'] = limit
                    self.verify()
                    tier[measure]['p95Ms'] = limit + 0.5
                    with self.assertRaisesRegex(AssertionError, rf"{tier['symbols']}, '{measure}', {limit}\.5"):
                        self.verify()
                    tier[measure]['p95Ms'] = 1

    def test_short_usage_query_without_measure_fails(self):
        for measure in ('relationShort', 'relationShortMissing'):
            with self.subTest(measure=measure):
                removed = self.report['sqliteTiers'][2].pop(measure)
                with self.assertRaisesRegex(AssertionError, f"500000, '{measure}', 'missing'"):
                    self.verify()
                self.report['sqliteTiers'][2][measure] = removed

    def test_full_profile_total_duration_budget(self):
        self.report['totalDurationMs'] = 240_000
        self.verify()
        self.report['totalDurationMs'] = 240_001
        with self.assertRaisesRegex(AssertionError, 'full-total-duration.*240001'):
            self.verify()

    def test_incorrect_median_fails(self):
        self.report['sqliteTiers'][0]['populationMs'] = 1
        with self.assertRaisesRegex(AssertionError, 'population-median'):
            self.verify()

    def test_reported_cold_start_does_not_fail_measured_population(self):
        self.baseline()
        self.report['populationWarmupSamplesMs'] = [1_547, 259]
        self.verify(require_base=True)

    def test_measured_population_safety_ceiling_still_applies(self):
        self.report['populationWarmupSamplesMs'] = [1_547, 259]
        self.report['sqliteTiers'][0].update(populationMs=1_401, populationSamplesMs=[1_401, 1_402, 1_400])
        with self.assertRaisesRegex(AssertionError, 'population-safety.*1401.*1400'):
            self.verify()

    def test_warmup_samples_must_still_be_complete_finite_and_nonnegative(self):
        for warmups in ([1_547], [float('nan'), 259], [float('inf'), 259], [-1, 259]):
            with self.subTest(warmups=warmups):
                self.report['populationWarmupSamplesMs'] = warmups
                with self.assertRaises(AssertionError):
                    self.verify()

    def test_incomplete_comparable_base_fails(self):
        self.baseline()
        incomplete = copy.deepcopy(self.report)
        incomplete['sqliteTiers'].pop(0)
        self.write('scale-benchmark-base', incomplete)
        with self.assertRaisesRegex(AssertionError, 'every base tier'):
            self.verify(require_base=True)

    def test_storage_regression_still_fails(self):
        self.baseline()
        self.report['sqliteTiers'][-1]['databaseBytes'] = 1_201
        with self.assertRaisesRegex(AssertionError, 'database-storage-relative'):
            self.verify(require_base=True)

    def test_mismatched_protocol_cannot_be_marked_comparable(self):
        self.baseline()
        self.report['protocol']['version'] = 4
        with self.assertRaisesRegex(AssertionError, 'Population protocols differ'):
            self.verify(require_base=True)

    def repeated_curve(self):
        self.report['protocol'] = {'version': 6, 'population': {'largeTierSamples': 3}}
        self.report['sqliteOnly'] = True
        for tier in self.report['sqliteTiers']:
            tier['populationSamplesMs'] = [tier['populationMs']] * 3

    def test_isolated_million_symbol_outlier_preserves_absolute_and_relative_gates(self):
        self.repeated_curve()
        self.report['sqliteTiers'][-1].update(populationMs=38_789, populationSamplesMs=[38_789] * 3)
        self.baseline()
        self.report['sqliteTiers'][-1].update(populationMs=38_999, populationSamplesMs=[38_789, 45_880, 38_999])
        self.verify(require_base=True)

    def test_repeated_million_symbol_slowdown_still_fails_absolute_gate(self):
        self.repeated_curve()
        self.report['sqliteTiers'][-1].update(populationMs=45_880, populationSamplesMs=[45_000, 45_880, 46_000])
        with self.assertRaisesRegex(AssertionError, 'population-safety.*45880.*40000'):
            self.verify()

    def test_isolated_million_symbol_outlier_above_ceiling_is_tolerated_by_median(self):
        self.repeated_curve()
        self.report['sqliteTiers'][-1].update(populationMs=31_200, populationSamplesMs=[31_000, 45_880, 31_200])
        self.verify()

    def million_symbol_population(self, population_500k, population_1m):
        self.report['sqliteTiers'][2].update(populationMs=population_500k, populationSamplesMs=[population_500k])
        self.report['sqliteTiers'][3].update(populationMs=population_1m, populationSamplesMs=[population_1m])

    def test_million_symbol_relative_ceiling_admits_the_measured_cost_of_the_lower_name_indexes(self):
        # Run CI de la PR 431 : 33 278 ms pour la base, 40 773 ms avec les deux index de V024 (+22,5 %).
        self.million_symbol_population(14_580, 33_278)
        self.baseline()
        self.million_symbol_population(16_990, 40_773)
        self.verify(require_base=True)

    def test_million_symbol_relative_ceiling_still_refuses_a_slowdown_beyond_the_index_cost(self):
        self.million_symbol_population(15_000, 33_278)
        self.baseline()
        self.million_symbol_population(17_300, 44_926)
        with self.assertRaisesRegex(AssertionError, 'population-relative.*44926.*33278.*44925'):
            self.verify(require_base=True)

    def test_other_tiers_keep_the_relative_factor_of_one_point_two(self):
        self.report['sqliteTiers'][2].update(populationMs=14_580, populationSamplesMs=[14_580])
        self.baseline()
        self.report['sqliteTiers'][2].update(populationMs=17_497, populationSamplesMs=[17_497])
        with self.assertRaisesRegex(AssertionError, 'population-relative.*17497.*14580.*17496'):
            self.verify(require_base=True)

    def test_slow_runner_million_symbol_population_follows_same_report_scaling(self):
        # Rapport général v0.2.0 du 2026-11-11 : runner lent à tous les paliers, rapport 1M/500k de 2,42.
        self.million_symbol_population(16_810, 40_755)
        self.verify()

    def test_super_linear_million_symbol_slowdown_still_fails(self):
        self.million_symbol_population(16_810, 43_707)
        with self.assertRaisesRegex(AssertionError, 'population-safety.*43707.*43706'):
            self.verify()

    def test_fast_runner_keeps_absolute_million_symbol_ceiling(self):
        self.million_symbol_population(12_652, 40_001)
        with self.assertRaisesRegex(AssertionError, 'population-safety.*40001.*40000'):
            self.verify()

    def test_uniform_slowdown_still_fails_on_500k_ceiling(self):
        self.million_symbol_population(20_001, 48_500)
        with self.assertRaisesRegex(AssertionError, '500000.*population-safety.*20001.*20000'):
            self.verify()

    def test_uniform_slowdown_fails_on_million_symbol_hard_ceiling(self):
        # Palier 500k à son plafond : le plafond proportionnel atteindrait 52 000 ms.
        self.million_symbol_population(20_000, 52_000)
        with self.assertRaisesRegex(
                AssertionError,
                r"1000000, 'population-safety', 52000, 48906, 'proportional=', 52000, 'hard=', 48906"):
            self.verify()

    def test_uniform_slowdown_on_repeated_curve_fails_on_million_symbol_hard_ceiling(self):
        self.repeated_curve()
        self.report['sqliteTiers'][2].update(populationMs=20_000, populationSamplesMs=[20_000] * 3)
        self.report['sqliteTiers'][3].update(populationMs=52_000, populationSamplesMs=[51_900, 52_000, 52_100])
        with self.assertRaisesRegex(AssertionError, 'population-safety.*52000.*48906.*hard=.*48906'):
            self.verify()

    def test_million_symbol_hard_ceiling_is_inclusive(self):
        self.million_symbol_population(20_000, 48_906)
        self.verify()
        self.million_symbol_population(20_000, 48_907)
        with self.assertRaisesRegex(AssertionError, 'population-safety.*48907.*48906'):
            self.verify()

    def test_million_symbol_hard_ceiling_also_bounds_comparable_base_runs(self):
        self.million_symbol_population(20_000, 48_000)
        self.baseline()
        self.million_symbol_population(20_000, 50_000)
        with self.assertRaisesRegex(AssertionError, 'population-safety.*50000.*48906'):
            self.verify(require_base=True)

    def test_repeated_million_symbol_slowdown_on_slow_runner_still_fails(self):
        self.repeated_curve()
        self.report['sqliteTiers'][2].update(populationMs=16_244, populationSamplesMs=[16_185, 16_244, 16_244])
        self.report['sqliteTiers'][3].update(populationMs=45_000, populationSamplesMs=[44_900, 45_000, 45_200])
        with self.assertRaisesRegex(AssertionError, 'population-safety.*45000.*42234'):
            self.verify()

    def test_dedicated_curve_requires_three_samples_at_every_tier(self):
        self.repeated_curve()
        self.report['sqliteTiers'][-1]['populationSamplesMs'] = [289]
        with self.assertRaisesRegex(AssertionError, 'population-samples'):
            self.verify()

    def ci_profile(self):
        self.report['profile'] = 'ci'
        self.report['sqliteTiers'] = self.report['sqliteTiers'][:2]
        self.report['portfolio']['tiers'] = self.report['portfolio']['tiers'][:2]
        self.write('graph-scale-benchmark', {
            'profile': 'ci', 'symbols': 100_000, 'relations': 100_000, 'graphCandidates': 1,
            'p95Ms': 1, 'heapDeltaBytes': 1, 'databaseBytes': 1,
        })
        for report in (self.structural, self.segments):
            report['profile'] = 'ci'

    def test_ci_profile_accepts_the_same_work_counters(self):
        self.ci_profile()
        self.verify()

    def test_graph_work_is_accepted_at_its_ceiling_and_refused_one_step_above(self):
        self.verify()
        for hop, ceiling in GATES.STRUCTURAL_GRAPH_MAX_STEPS.items():
            with self.subTest(hop=hop):
                self.structural[hop] = ceiling + 1
                with self.assertRaisesRegex(AssertionError, f'{hop}.*{ceiling + 1}.*{ceiling}'):
                    self.verify()
                self.structural[hop] = ceiling

    def test_quadratic_incoming_query_fails_on_the_second_hop(self):
        # Compte du même graphe avec l'exclusion NOT IN, relevé du 29/12/2026.
        self.structural['secondHopSteps'] = 386_791_290
        with self.assertRaisesRegex(AssertionError, 'secondHopSteps.*386791290'):
            self.verify()

    def test_missing_work_report_fails_and_is_named_in_both_profiles(self):
        for profile in ('full', 'ci'):
            if profile == 'ci':
                self.ci_profile()
            for name, attribute in ((STRUCTURAL, 'structural'), (SEGMENTS, 'segments')):
                with self.subTest(profile=profile, report=name):
                    kept = getattr(self, attribute)
                    (self.directory / (name + '.json')).unlink(missing_ok=True)
                    setattr(self, attribute, None)
                    with self.assertRaisesRegex(AssertionError, f'missing report: {name}'):
                        self.verify()
                    setattr(self, attribute, kept)

    def test_missing_or_empty_work_counter_fails_and_is_named(self):
        for attribute, fields in (
                ('structural', ('implementations', 'calls', 'firstHopSteps', 'secondHopSteps')),
                ('segments', ('expectedSegments', 'sentSegments', 'maxSegmentsPerFile', 'limitFileSegments',
                              'beyondLimitFileSegments', 'providerCalls', 'expectedReindexedSegments',
                              'reindexedSegments', 'reindexedModifiedFileSegments'))):
            complete = getattr(self, attribute)
            for field in fields:
                for value in (None, 0):
                    with self.subTest(field=field, value=value):
                        setattr(self, attribute, dict(complete, **{field: value}))
                        with self.assertRaisesRegex(AssertionError, f'missing or empty counter.*{field}'):
                            self.verify()
            setattr(self, attribute, complete)

    def test_work_report_of_another_profile_fails(self):
        self.structural['profile'] = 'ci'
        with self.assertRaisesRegex(AssertionError, f'{STRUCTURAL}.*profile.*ci.*full'):
            self.verify()

    def test_segment_counts_must_match_the_corpus_exactly(self):
        for field in ('sentSegments', 'limitFileSegments', 'beyondLimitFileSegments', 'reindexedSegments',
                      'reindexedModifiedFileSegments'):
            exact = self.segments[field]
            for value in (exact - 1, exact + 1):
                with self.subTest(field=field, value=value):
                    self.segments[field] = value
                    with self.assertRaisesRegex(AssertionError, f'{field}.*{value}.*{exact}'):
                        self.verify()
            self.segments[field] = exact
        self.verify()

    def test_segment_corpus_shape_is_fixed_even_when_the_report_is_consistent(self):
        for expected_field, sent_fields in (
                ('expectedSegments', ('sentSegments',)),
                ('maxSegmentsPerFile', ('limitFileSegments', 'beyondLimitFileSegments')),
                ('expectedReindexedSegments', ('reindexedSegments', 'reindexedModifiedFileSegments'))):
            exact = self.segments[expected_field]
            for value in (exact - 1, exact + 1):
                with self.subTest(field=expected_field, value=value):
                    self.segments.update({field: value for field in (expected_field, *sent_fields)})
                    with self.assertRaisesRegex(AssertionError, f'{expected_field}.*{value}.*{exact}'):
                        self.verify()
            self.segments.update({field: exact for field in (expected_field, *sent_fields)})
        self.verify()

    def test_only_the_file_beyond_the_segment_limit_is_reported_truncated(self):
        for truncated in ([], ['borne.txt'], ['au-dela.txt', 'borne.txt'], 'au-dela.txt', None):
            with self.subTest(truncated=truncated):
                self.segments['truncatedFiles'] = truncated
                with self.assertRaisesRegex(AssertionError, 'truncatedFiles'):
                    self.verify()

    def test_provider_calls_are_accepted_at_their_ceiling_and_refused_one_above(self):
        ceiling = GATES.SEMANTIC_SEGMENT_MAX_PROVIDER_CALLS
        self.verify()
        self.segments['providerCalls'] = ceiling + 1
        with self.assertRaisesRegex(AssertionError, f'providerCalls.*{ceiling + 1}.*{ceiling}'):
            self.verify()


if __name__ == '__main__':
    unittest.main()
