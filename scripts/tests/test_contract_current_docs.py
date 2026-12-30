"""Contrats de la documentation courante : vues d'architecture, valeurs recopiées, index et variables."""

from pathlib import Path
import shutil
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts' / 'release'))
import operational_doc_contracts as contracts  # noqa: E402


def page(path: str) -> str:
    return (ROOT / path).read_text(encoding='utf-8')


class ArchitectureViewsTest(unittest.TestCase):
    LUCENE = '    Index->>Lucene: commit des index dérivés\n'
    SQLITE = '    Index->>SQLite: publication canonique (faits et génération)\n'

    def test_repository_views_pass(self):
        self.assertEqual([], contracts.execution_view_errors(page(contracts.EXECUTION_VIEW)))
        self.assertEqual([], contracts.context_view_errors(page(contracts.CONTEXT_VIEW)))

    def test_sqlite_published_before_lucene_names_the_page(self):
        self.assertEqual([], contracts.execution_view_errors(self.LUCENE + self.SQLITE))
        found = contracts.execution_view_errors(self.SQLITE + self.LUCENE)
        self.assertEqual(1, len(found))
        self.assertIn('docs/architecture/arc42/06-vue-execution.md', found[0])

    def test_missing_publication_step_is_refused(self):
        for source in ('', self.LUCENE, self.SQLITE):
            self.assertEqual(1, len(contracts.execution_view_errors(source)), source)

    def test_optional_token_names_the_page(self):
        valid = page(contracts.CONTEXT_VIEW)
        for stale in ('Bearer token optionnel', 'token REST facultatif'):
            drifted = valid.replace('Bearer token exigé', stale)
            self.assertNotEqual(valid, drifted)
            self.assertEqual([f'{contracts.CONTEXT_VIEW} presents the REST token as optional'],
                             contracts.context_view_errors(drifted))

    def test_optional_service_beside_a_required_token_passes(self):
        for sentence in ('Le token est exigé ; Ollama reste optionnel.', 'Ollama est facultatif. Le token est exigé.'):
            self.assertEqual([], contracts.context_view_errors(page(contracts.CONTEXT_VIEW) + sentence), sentence)

    def test_silent_context_view_is_refused(self):
        found = contracts.context_view_errors('| REST API | HTTP | `127.0.0.1:8080` | Bearer token |\n')
        self.assertEqual(1, len(found))
        self.assertIn('docs/architecture/arc42/03-contexte-perimetre.md must say', found[0])


class DriftedRepositoryTest(unittest.TestCase):
    """Repository copied to a temporary directory, where one file drifts."""

    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        for name in ('pom.xml', 'README.md', contracts.OSV_WORKFLOW, contracts.PROFILE_SOURCE):
            self.write(name, page(name))
        for space in ('user', 'developer', 'architecture'):
            shutil.copytree(ROOT / 'docs' / space, self.root / 'docs' / space, ignore=shutil.ignore_patterns('adr'))

    def write(self, path, source):
        target = self.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(source, encoding='utf-8')

    def drift(self, path, old, new):
        source = (self.root / path).read_text(encoding='utf-8')
        self.assertIn(old, source)
        self.write(path, source.replace(old, new))


class CopiedValuesTest(DriftedRepositoryTest):
    SCENARIOS = 'docs/architecture/quality/scenarios.md'
    SUPPLY_CHAIN = 'docs/developer/ci-and-supply-chain.md'

    def errors(self):
        return contracts.copied_value_errors(self.root)

    def test_repository_pages_pass(self):
        self.assertEqual([], self.errors())

    def minimum(self, metric):
        return contracts.single_value(contracts.COVERAGE_MINIMUM[metric], page('pom.xml'), 'pom.xml')

    def percents(self):
        return tuple(round(float(self.minimum(metric)) * 100) for metric in ('ligne', 'branche'))

    def test_diverging_coverage_names_the_page_and_both_values(self):
        lines, branches = self.percents()
        for claim in (f'Les minima JaCoCo sont {lines + 5} % lignes / {branches} % branches.',
                      f'La suite couvre {lines + 5} % de lignes et {branches} % de branches.',
                      f'Le seuil est de {lines + 5} % de lignes.',
                      f'Le seuil est de {lines + 5}\u00a0% des lignes.',
                      f'JaCoCo exige **{lines + 5}\u202f%** des\nlignes.',
                      f'| QS-1 | JaCoCo | minimum | {lines + 5} % de lignes |'):
            with self.subTest(claim):
                self.write(self.SCENARIOS, claim + '\n')
                found = self.errors()
                self.assertEqual(1, len(found), found)
                self.assertIn(f'{self.SCENARIOS} gives {lines + 5} % of lignes, the common minimum of pom.xml is {lines} %',
                              found[0])

    def test_diverging_branch_threshold_alone_is_refused(self):
        _, branches = self.percents()
        self.write(self.SCENARIOS, f'Le plancher est de {branches + 5} % des branches.\n')
        self.assertEqual(1, len(self.errors()))

    def test_percentage_that_is_not_a_threshold_passes(self):
        lines, branches = self.percents()
        for claim in (f'Le seuil est de {lines} % de lignes.', f'{lines + 5} % des lignes viennent de tests.',
                      f'Le seuil est dans le pom. {branches + 5} % des branches Git sont fusionnées.'):
            with self.subTest(claim):
                self.write(self.SCENARIOS, claim + '\n')
                self.assertEqual([], self.errors())

    def test_page_left_behind_by_a_new_threshold_is_refused(self):
        current, (lines, _) = self.minimum('ligne'), self.percents()
        self.drift('pom.xml', f'<nexus.coverage.line.minimum>{current}<',
                   f'<nexus.coverage.line.minimum>{(lines + 1) / 100}<')
        found = self.errors()
        self.assertEqual(1, len(found), found)
        self.assertIn(f'docs/developer/adapter-coverage-gates.md gives {lines} % of lignes', found[0])

    def test_minimum_of_one_module_passes_in_the_coverage_page_only(self):
        lines, _ = self.percents()
        claim = f'\n\nLe plancher du paquet `mcp` est de {lines + 5} % des lignes.\n'
        gates = (self.root / contracts.COVERAGE_GATES).read_text(encoding='utf-8')
        self.write(contracts.COVERAGE_GATES, gates + claim)
        self.assertEqual([], self.errors())
        self.write(self.SCENARIOS, claim)
        self.assertEqual(1, len(self.errors()))

    def test_version_of_another_product_beside_osv_passes(self):
        original = (self.root / self.SUPPLY_CHAIN).read_text(encoding='utf-8')
        self.write(self.SUPPLY_CHAIN, original + '\nOSV scanne Quarkus v3.2.1.\n')
        self.assertEqual([], self.errors())

    def test_other_ways_to_write_the_osv_version_are_compared(self):
        for claim in ('OSV v1.0.0', 'OSV-Scanner `v1.0.0`', '`osv-scanner` est épinglé sur **v1.0.0**', 'osv-scanner-action en version v1.0.0'):
            with self.subTest(claim):
                self.write(self.SCENARIOS, claim + '\n')
                self.assertEqual(1, len(self.errors()), claim)

    def test_diverging_osv_version_names_the_page_and_both_versions(self):
        pinned = contracts.single_value(contracts.OSV_PIN, page(contracts.OSV_WORKFLOW), 'osv')
        self.drift(self.SUPPLY_CHAIN, f'`v{pinned}`', '`v1.0.0`')
        self.assertEqual([f'{self.SUPPLY_CHAIN} gives OSV v1.0.0, {contracts.OSV_WORKFLOW} pins v{pinned}'], self.errors())

    def test_two_osv_versions_in_the_workflow_are_refused(self):
        self.write(contracts.OSV_WORKFLOW, page(contracts.OSV_WORKFLOW)
                   + f'    uses: google/osv-scanner-action/x.yml@{"a" * 40} # v9.9.9\n')
        with self.assertRaisesRegex(SystemExit, '9.9.9'):
            self.errors()

    def profile(self):
        return int(contracts.single_value(contracts.PROFILE_VERSION, page(contracts.PROFILE_SOURCE), 'profile'))

    def test_profile_number_copied_elsewhere_asks_for_a_link(self):
        copied = f'content-v{self.profile()}'
        for path in ('README.md', self.SCENARIOS, 'docs/user/quickstart.md'):
            with self.subTest(path):
                original = (self.root / path).read_text(encoding='utf-8')
                self.write(path, original + f'\nProfil `{copied}`.\n')
                self.assertEqual([f'{path} copies {copied}: link to docs/developer/semantic-search.md instead'],
                                 self.errors())
                self.write(path, original)

    def test_page_left_behind_by_a_new_profile_is_refused(self):
        current = self.profile()
        self.drift(contracts.PROFILE_SOURCE, f'CONTENT_PROFILE_VERSION = {current};', f'CONTENT_PROFILE_VERSION = {current + 1};')
        found = self.errors()
        self.assertEqual(sorted(contracts.PROFILE_PAGES), sorted(error.split(' ')[0] for error in found))
        self.assertTrue(all(f'content-v{current},' in error and error.endswith(f'content-v{current + 1}') for error in found), found)


class EntryPagesTest(DriftedRepositoryTest):
    PAGES = ('README.md', 'docs/user/README.md', 'docs/user/quickstart.md', 'docs/developer/cli.md')

    def errors(self):
        return contracts.main_notice_errors(self.root)

    def test_repository_pages_pass(self):
        self.assertEqual([], self.errors())

    def test_page_without_the_notice_is_named(self):
        for path in self.PAGES:
            with self.subTest(path):
                original = (self.root / path).read_text(encoding='utf-8')
                self.drift(path, contracts.MAIN_NOTICE, '')
                self.assertEqual([f'{path} must say that it describes main: {contracts.MAIN_NOTICE}'], self.errors())
                self.write(path, original)

    def test_notice_without_the_tag_of_the_installed_version_is_refused(self):
        self.drift('docs/developer/cli.md', '/tree/vX.Y.Z', '')
        self.assertEqual(1, len(self.errors()))

    def test_notice_wrapped_in_a_quote_passes(self):
        self.drift('README.md', 'non encore publiées. Pour', 'non encore publiées.\n> Pour')
        self.assertEqual([], self.errors())


class ReleaseNotesTest(DriftedRepositoryTest):
    PAGE = 'docs/user/notes-de-version.md'

    def errors(self, version, *headings):
        self.write('pom.xml', '<project xmlns="http://maven.apache.org/POM/4.0.0"><parent><version>9.9.9</version></parent>'
                              f'<version>{version}</version></project>')
        self.write(self.PAGE, '# Notes de version\n\n' + '\n\nTexte.\n\n'.join(headings) + '\n')
        return contracts.release_notes_errors(self.root)

    def test_repository_notes_pass(self):
        self.assertEqual([], contracts.release_notes_errors(self.root))

    def test_final_version_without_a_section_names_the_page_and_the_version(self):
        expected = [f'{self.PAGE} has no section for version 0.4.0, declared by pom.xml']
        for heading in ('## 0.3.1', '### 0.4.0', '## 0.4.0-rc.1', '## 10.4.0 — non publiée'):
            with self.subTest(heading):
                self.assertEqual(expected, self.errors('0.4.0', heading))

    def test_missing_notes_are_refused(self):
        (self.root / self.PAGE).unlink()
        self.assertEqual([f'{self.PAGE} is missing'], contracts.release_notes_errors(self.root))

    def test_prerelease_uses_the_section_of_its_final_version(self):
        for heading in ('## 0.4.0', '## 0.4.0 — non publiée'):
            self.assertEqual([], self.errors('0.4.0-rc.1', heading), heading)
        self.assertEqual(1, len(self.errors('0.4.0-rc.1', '## 0.3.1')))

    def test_version_in_preparation_must_be_marked_unpublished(self):
        self.assertEqual([], self.errors('0.3.1', '## 0.4.0 — non publiée', '## 0.3.1'))
        for heading, version in (('## 0.4.0', '0.4.0'), ('## Version 0.4.0', '0.4.0'), ('## 0.10.0', '0.10.0')):
            with self.subTest(heading):
                self.assertEqual([f'{self.PAGE}: section {version} is above version 0.3.1 of pom.xml, '
                                  'its title must say « non publiée »'],
                                 self.errors('0.3.1', heading, '## 0.3.1'))

    def test_final_version_still_marked_unpublished_is_refused(self):
        self.assertEqual([f'{self.PAGE}: section 0.4.0 is the final version of pom.xml, '
                          'its title must not say « non publiée »'],
                         self.errors('0.4.0', '## 0.4.0 — non publiée', '## 0.3.1'))

    def test_older_sections_need_no_mark(self):
        self.assertEqual([], self.errors('0.10.0', '## 0.10.0', '## 0.4.0', '## 0.3.1'))


class DeveloperIndexTest(DriftedRepositoryTest):

    def test_repository_index_passes(self):
        self.assertEqual([], contracts.developer_index_errors(self.root))

    def test_page_without_a_link_is_named(self):
        self.write('docs/developer/new-page.md', '# Nouvelle page\n')
        self.assertEqual(['docs/developer/README.md does not link to new-page.md'],
                         contracts.developer_index_errors(self.root))

    def test_name_written_without_a_link_is_not_enough(self):
        self.drift('docs/developer/README.md', '(cli.md)', '')
        self.assertEqual(['docs/developer/README.md does not link to cli.md'],
                         contracts.developer_index_errors(self.root))


class VariablePageTest(DriftedRepositoryTest):
    PAGE = 'docs/user/environment-variables.md'
    LIMITS = 'core/src/main/java/com/nexus/index/scan/ProjectScanLimits.java'

    def setUp(self):
        super().setUp()
        for pattern in contracts.SOURCE_ROOTS:
            for directory in ROOT.glob(pattern):
                shutil.copytree(directory, self.root / directory.relative_to(ROOT), dirs_exist_ok=True)

    def errors(self):
        return contracts.variable_page_errors(self.root)

    def test_repository_page_passes(self):
        self.assertEqual([], self.errors())

    def test_variable_read_but_not_described_is_named(self):
        self.write('core/src/main/java/com/nexus/New.java', 'class New { static final String NAME = "NEXUS_FAKE_NEW"; }')
        self.assertEqual([f'{self.PAGE} does not describe NEXUS_FAKE_NEW'], self.errors())

    def test_variable_described_but_not_read_is_named(self):
        self.drift(self.PAGE, '| `NEXUS_HOME` |', '| `NEXUS_FAKE_OLD` | x | aucun | x | `NexusPaths` |\n| `NEXUS_HOME` |')
        self.assertEqual([f'{self.PAGE} describes NEXUS_FAKE_OLD, which the code no longer reads'], self.errors())

    def test_diverging_default_gives_both_values(self):
        self.drift(self.LIMITS, 'DEFAULT_MAX_FILES = 100_000;', 'DEFAULT_MAX_FILES = 200_000;')
        self.assertEqual([f'{self.PAGE}: NEXUS_MAX_INDEX_FILES defaults to 100000, '
                          'ProjectScanLimits#DEFAULT_MAX_FILES is 200000'], self.errors())

    def test_unreadable_or_missing_constant_is_not_skipped(self):
        for changed, message in (('DEFAULT_MAX_FILES = HARD_MAX_FILES / 10;', "cannot evaluate 'HARD_MAX_FILES / 10'"),
                                 ('RENAMED = 100_000;', 'no such constant')):
            with self.subTest(changed):
                original = page(self.LIMITS)
                self.write(self.LIMITS, original.replace('DEFAULT_MAX_FILES = 100_000;', changed))
                self.assertEqual([f'{self.PAGE}: NEXUS_MAX_INDEX_FILES: ProjectScanLimits#DEFAULT_MAX_FILES: {message}'],
                                 self.errors())

    def test_numeric_default_without_its_backticks_or_its_constant_is_refused(self):
        original = (self.root / self.PAGE).read_text(encoding='utf-8')
        row = '| `100000` | 1 à 1 000 000 | `ProjectScanLimits#DEFAULT_MAX_FILES` |'
        for changed in (row.replace('#DEFAULT_MAX_FILES', ''), row.replace('`100000`', '100000'),
                        '| 100000 | 1 à 1 000 000 | `ProjectScanLimits` |',
                        '| environ 100 000 | 1 à 1 000 000 | `ProjectScanLimits` |'):
            with self.subTest(changed):
                self.assertIn(row, original)
                self.write(self.PAGE, original.replace(row, changed))
                self.assertEqual([f'{self.PAGE}: NEXUS_MAX_INDEX_FILES needs both a numeric default between backticks '
                                  'and the constant that sets it'], self.errors())

    def test_products_and_durations_are_evaluated(self):
        for reference, expected in (('ProjectScanLimits#DEFAULT_MAX_TOTAL_BYTES', 2 * 1024 ** 3),
                                    ('FederationDeadlinePolicy#DEFAULT_DURATION', 60),
                                    ('SemanticSearchConfiguration#DEFAULT_SEMANTIC_RRF_WEIGHT', 8)):
            with self.subTest(reference):
                self.assertEqual(expected, contracts.java_number(self.root, reference))


if __name__ == '__main__':
    unittest.main()
