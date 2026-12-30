"""Variables d'environnement du code de production et table d'exclusions du Compose."""

from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'release'))

from docker_contracts import COMPOSE_ASSIGNED, COMPOSE_EXCLUSIONS, compose_environment_errors  # noqa: E402
from environment_variables import environment_variables  # noqa: E402

COMPOSE = 'services:\n  nexus:\n    environment:\n      # commentaire\n      NEXUS_A: "${NEXUS_A:-}"\n    ports:\n      - "1:1"\n'


class EnvironmentVariablesTest(unittest.TestCase):
    def write(self, root: Path, relative: str, content: str):
        target = root / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding='utf-8')

    def test_literals_of_production_sources_are_sorted_and_unique(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.write(root, 'core/src/main/java/A.java', 'String b = "NEXUS_B"; String a = "NEXUS_A"; // NEXUS_COMMENT\n')
            self.write(root, 'adapters/rest/src/main/java/B.java', 'env("NEXUS_B"); env("NEXUS_C_1"); prefix("NEXUS_"); env("OTHER_D");\n')
            self.assertEqual(['NEXUS_A', 'NEXUS_B', 'NEXUS_C_1'], environment_variables(root))

    def test_test_sources_and_other_files_are_left_out(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.write(root, 'core/src/test/java/A.java', '"NEXUS_TEST_ONLY"')
            self.write(root, 'adapters/rest/src/test/java/A.java', '"NEXUS_TEST_ONLY"')
            self.write(root, 'core/src/main/resources/a.txt', '"NEXUS_RESOURCE"')
            self.assertEqual([], environment_variables(root))


class ComposeEnvironmentTest(unittest.TestCase):
    def test_transmitted_or_excluded_variables_pass(self):
        self.assertEqual([], compose_environment_errors(COMPOSE, ['NEXUS_A', 'NEXUS_B'], {'NEXUS_B': 'raison'}, {}))

    def test_forgotten_variable_is_named(self):
        self.assertEqual(['docker-compose.yml.template neither transmits nor excludes NEXUS_B, read by the code'],
                         compose_environment_errors(COMPOSE, ['NEXUS_A', 'NEXUS_B'], {}, {}))

    def test_exclusion_no_longer_read_is_named(self):
        self.assertEqual(['COMPOSE_EXCLUSIONS keeps NEXUS_OLD, which the code no longer reads'],
                         compose_environment_errors(COMPOSE, ['NEXUS_A'], {'NEXUS_OLD': 'raison'}, {}))

    def test_exclusion_that_is_transmitted_is_named(self):
        self.assertEqual(['COMPOSE_EXCLUSIONS keeps NEXUS_A, which docker-compose.yml.template transmits'],
                         compose_environment_errors(COMPOSE, ['NEXUS_A'], {'NEXUS_A': 'raison'}, {}))

    def test_code_without_any_variable_is_refused(self):
        self.assertIn('no NEXUS_* variable found in the production sources',
                      compose_environment_errors(COMPOSE, [], {}, {}))

    def refused(self, value, assigned=None):
        """Error of NEXUS_A written with `value`, on the expected value of its table entry or of the default form."""
        expected = assigned['NEXUS_A'][0] if assigned else '"${NEXUS_A:-}"'
        self.assertEqual([f'docker-compose.yml.template must set NEXUS_A to {expected}'],
                         compose_environment_errors(COMPOSE.replace('"${NEXUS_A:-}"', value), ['NEXUS_A'], {}, assigned or {}))

    def test_value_read_from_another_name_is_refused(self):
        self.refused('"${NEXUS_B:-}"')

    def test_literal_value_is_refused(self):
        self.refused('"200000"')

    def test_default_value_is_refused(self):
        self.refused('"${NEXUS_A:-1}"')

    def test_http_exception_given_by_default_is_refused(self):
        compose = COMPOSE.replace('NEXUS_A: "${NEXUS_A:-}"', 'NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA: "true"')
        self.assertEqual(['docker-compose.yml.template must set NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA to '
                          '"${NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA:-}"'],
                         compose_environment_errors(compose, ['NEXUS_ALLOW_INSECURE_REMOTE_OLLAMA'], {}, {}))

    def test_assigned_value_must_be_the_one_of_the_table(self):
        assigned = {'NEXUS_A': ('"${NEXUS_A:-2}"', 'raison')}
        self.assertEqual([], compose_environment_errors(COMPOSE.replace(':-}', ':-2}'), ['NEXUS_A'], {}, assigned))
        self.refused('"${NEXUS_A:-3}"', assigned)

    def test_message_of_a_required_variable_is_not_compared(self):
        compose = COMPOSE.replace('${NEXUS_A:-}', '${NEXUS_A:?NEXUS_A is required}')
        self.assertEqual([], compose_environment_errors(compose, ['NEXUS_A'], {}, {'NEXUS_A': ('"${NEXUS_A:?}"', 'raison')}))

    def test_useless_assigned_entry_is_named(self):
        self.assertEqual(['COMPOSE_ASSIGNED keeps NEXUS_OLD, which the code no longer reads or the template no longer transmits'],
                         compose_environment_errors(COMPOSE, ['NEXUS_A'], {}, {'NEXUS_OLD': ('1', 'raison')}))

    def test_every_exclusion_and_assigned_value_has_a_reason(self):
        reasons = [*COMPOSE_EXCLUSIONS.values(), *(reason for _, reason in COMPOSE_ASSIGNED.values())]
        self.assertTrue(all(reason.strip() for reason in reasons))


if __name__ == '__main__':
    unittest.main()
