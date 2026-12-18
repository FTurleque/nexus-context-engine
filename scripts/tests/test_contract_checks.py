"""Primitives des contrats documentaires : lecture, présence, absence et message d'échec."""

from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'release'))
from contract_checks import Checker  # noqa: E402


class CheckerTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)
        (self.root / 'page.md').write_text('alpha beta\n', encoding='utf-8')
        (self.root / 'empty.md').write_text('  \n', encoding='utf-8')

    def tearDown(self):
        self._tmp.cleanup()

    def test_require_accepts_a_present_needle(self):
        Checker(self.root).require('page.md', 'alpha')

    def test_require_names_the_file_and_the_missing_needle(self):
        with self.assertRaises(SystemExit) as raised:
            Checker(self.root).require('page.md', 'gamma')
        self.assertEqual("documentation contract drift: page.md must contain 'gamma'", str(raised.exception))

    def test_prefix_is_parameterized(self):
        with self.assertRaises(SystemExit) as raised:
            Checker(self.root, prefix='docker contract drift').require('page.md', 'gamma')
        self.assertTrue(str(raised.exception).startswith('docker contract drift: page.md'))

    def test_forbid_accepts_an_absent_needle_and_names_a_present_one(self):
        Checker(self.root).forbid('page.md', 'gamma')
        with self.assertRaises(SystemExit) as raised:
            Checker(self.root).forbid('page.md', 'beta')
        self.assertEqual("obsolete documentation contract: page.md still contains 'beta'", str(raised.exception))

    def test_missing_file_is_a_named_failure(self):
        with self.assertRaises(SystemExit) as raised:
            Checker(self.root).text('absent.md')
        self.assertEqual('documentation contract drift: absent.md is missing', str(raised.exception))

    def test_empty_file_is_rejected_unless_allowed(self):
        with self.assertRaises(SystemExit) as raised:
            Checker(self.root).text('empty.md')
        self.assertEqual('empty contract file: empty.md', str(raised.exception))
        self.assertEqual('  \n', Checker(self.root, reject_empty=False).text('empty.md'))

    def test_fail_raises_the_prefixed_message(self):
        with self.assertRaises(SystemExit) as raised:
            Checker(self.root, prefix='ghcr publication contract drift').fail('boom')
        self.assertEqual('ghcr publication contract drift: boom', str(raised.exception))


if __name__ == '__main__':
    unittest.main()
