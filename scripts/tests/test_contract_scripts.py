"""Contrat d'hygiène des scripts : mode strict, fonctions partagées, Python embarqué, helpers de contrat."""

from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

RELEASE = Path(__file__).resolve().parents[1] / 'release'
sys.path.insert(0, str(RELEASE))
import script_hygiene_contracts as hygiene  # noqa: E402

STRICT = 'Set-StrictMode -Version Latest\n$ErrorActionPreference = "Stop"\n'


class PowerShellViolationsTest(unittest.TestCase):
    def test_script_with_strict_mode_is_accepted(self):
        self.assertEqual([], hygiene.powershell_violations('scripts/tool.ps1', STRICT))

    def test_script_without_strict_mode_is_refused_with_its_path(self):
        found = hygiene.powershell_violations('scripts/tool.ps1', '$ErrorActionPreference = "Stop"\n')
        self.assertEqual(['scripts/tool.ps1: Set-StrictMode -Version Latest is missing'], found)

    def test_strict_mode_with_another_version_is_refused(self):
        self.assertEqual(1, len(hygiene.powershell_violations('scripts/tool.ps1', 'Set-StrictMode -Version 2.0\n')))

    def test_archived_script_is_not_checked(self):
        self.assertEqual([], hygiene.powershell_violations('scripts/archive/old.ps1', 'Get-Date\nfunction Measure-Quality {}\n'))

    def test_redefinition_of_a_shared_function_outside_the_module_is_refused(self):
        for name in hygiene.SHARED_FUNCTIONS:
            found = hygiene.powershell_violations('scripts/tool.ps1', STRICT + f'function {name} {{\n}}\n')
            self.assertEqual(1, len(found), name)
            self.assertIn(f'scripts/tool.ps1:3: redefines {name}', found[0])

    def test_shared_module_may_define_its_functions(self):
        source = STRICT + 'function Measure-Quality {\n}\nfunction Get-JavaVersionText {\n}\n'
        self.assertEqual([], hygiene.powershell_violations('scripts/lib/NexusScript.psm1', source))

    def test_mcp_protocol_exception_holds_only_while_it_declares_strict_mode_off(self):
        path = 'scripts/release/test-mcp-protocol.ps1'
        self.assertEqual([], hygiene.powershell_violations(path, 'Set-StrictMode -Off\n'))
        self.assertEqual(1, len(hygiene.powershell_violations(path, STRICT)))


class EmbeddedPythonTest(unittest.TestCase):
    CONTRACT = 'scripts/release/test-operational-doc-contracts.sh'

    def test_heredoc_in_the_operational_contract_is_refused(self):
        found = hygiene.embedded_python_violations(self.CONTRACT, "set -e\npython3 - <<'PY'\nprint(1)\nPY\n")
        self.assertEqual(1, len(found))
        self.assertIn(f'{self.CONTRACT}:2:', found[0])

    def test_module_call_is_accepted(self):
        self.assertEqual([], hygiene.embedded_python_violations(self.CONTRACT, 'python3 scripts/release/x.py\n'))

    def test_other_scripts_are_out_of_scope(self):
        self.assertEqual([], hygiene.embedded_python_violations('scripts/release/other.sh', "python3 - <<'PY'\nPY\n"))


class ContractHelperTest(unittest.TestCase):
    def test_local_require_and_forbid_are_refused(self):
        source = 'def require(path, needle):\n    pass\n\n\ndef forbid(path, needle):\n    pass\n'
        found = hygiene.contract_helper_violations('scripts/release/x_contracts.py', source)
        self.assertEqual(2, len(found))
        self.assertIn('scripts/release/x_contracts.py:1: defines require', found[0])

    def test_the_shared_module_defines_its_own_helpers(self):
        self.assertEqual([], hygiene.contract_helper_violations('scripts/release/contract_checks.py', 'def require(a, b):\n    pass\n'))

    def test_nested_definition_with_indentation_is_refused(self):
        self.assertEqual(1, len(hygiene.contract_helper_violations('scripts/release/y.py', 'def main():\n    def require(a):\n        pass\n')))


class RepositoryTreeTest(unittest.TestCase):
    def run_module(self, root: Path) -> subprocess.CompletedProcess:
        return subprocess.run(
            [sys.executable, str(RELEASE / 'script_hygiene_contracts.py')],
            cwd=root, capture_output=True, text=True, check=False)

    def write(self, root: Path, relative: str, content: str):
        target = root / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding='utf-8')

    def test_clean_tree_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.write(root, 'scripts/tool.ps1', STRICT)
            self.write(root, 'scripts/archive/old.ps1', 'Get-Date\n')
            self.write(root, 'scripts/lib/NexusScript.psm1', STRICT + 'function Measure-Quality {\n}\n')
            result = self.run_module(root)
            self.assertEqual(0, result.returncode, result.stderr)
            self.assertIn('script-hygiene-contracts=PASS', result.stdout)

    def test_tree_with_violations_fails_and_names_each_file(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.write(root, 'scripts/loose.ps1', 'Get-Date\n')
            self.write(root, 'scripts/copy.ps1', STRICT + 'function Get-JavaMajorVersion {\n}\n')
            self.write(root, 'scripts/release/test-operational-doc-contracts.sh', "python3 - <<'PY'\nPY\n")
            self.write(root, 'scripts/release/bad_contracts.py', 'def forbid(a, b):\n    pass\n')
            result = self.run_module(root)
            self.assertNotEqual(0, result.returncode)
            for expected in ('scripts/loose.ps1: Set-StrictMode', 'scripts/copy.ps1:3: redefines Get-JavaMajorVersion',
                             'test-operational-doc-contracts.sh:1: embeds a python3 heredoc',
                             'scripts/release/bad_contracts.py:1: defines forbid'):
                self.assertIn(expected, result.stderr)


class RepositoryContractTest(unittest.TestCase):
    def test_the_repository_itself_is_clean(self):
        root = Path(__file__).resolve().parents[2]
        self.assertEqual([], hygiene.repository_violations(root))


if __name__ == '__main__':
    unittest.main()
