"""Modules de contrat extraits de test-operational-doc-contracts.sh : chacun échoue sur un arbre qui viole un contrôle."""

from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

RELEASE = Path(__file__).resolve().parents[1] / 'release'

DOCKER_PAGE = 'docs/user/docker-installation.md'


def run(module: str, root: Path) -> subprocess.CompletedProcess:
    return subprocess.run([sys.executable, str(RELEASE / module)], cwd=root, capture_output=True, text=True, check=False)


def write(root: Path, relative: str, content: str):
    target = root / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(content, encoding='utf-8')


class LowerNameIndexContractTest(unittest.TestCase):
    NEEDLES = 'V024__index_symbols_by_lower_name.sql idx_symbols_lower_name idx_symbols_file_lower_name'

    def test_complete_page_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            write(Path(tmp), 'docs/developer/release-and-recovery.md', self.NEEDLES)
            result = run('lower_name_index_contracts.py', Path(tmp))
            self.assertEqual(0, result.returncode, result.stderr)
            self.assertIn('lower-name-index-contract=PASS', result.stdout)

    def test_missing_index_name_names_the_page_and_the_needle(self):
        with tempfile.TemporaryDirectory() as tmp:
            write(Path(tmp), 'docs/developer/release-and-recovery.md', 'V024__index_symbols_by_lower_name.sql idx_symbols_lower_name')
            result = run('lower_name_index_contracts.py', Path(tmp))
            self.assertNotEqual(0, result.returncode)
            self.assertIn("docs/developer/release-and-recovery.md must contain 'idx_symbols_file_lower_name'", result.stderr)


class GhcrPublicationContractTest(unittest.TestCase):
    def test_distribution_workflow_that_pushes_is_refused(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(root, '.github/workflows/docker-distribution.yml', 'steps:\n  - run: docker push ghcr.io/x/y\n')
            write(root, '.github/workflows/release.yml', 'permissions:\n  packages: write\n')
            result = run('ghcr_publication_contracts.py', root)
            self.assertNotEqual(0, result.returncode)
            self.assertIn("ghcr publication contract drift: .github/workflows/docker-distribution.yml must not publish to GHCR ('docker push')", result.stderr)

    def test_second_workflow_with_packages_write_is_refused(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(root, '.github/workflows/docker-distribution.yml', 'steps: []\n')
            write(root, '.github/workflows/release.yml', 'permissions:\n  packages: write\n')
            write(root, '.github/workflows/other.yml', 'permissions:\n  packages: write\n')
            result = run('ghcr_publication_contracts.py', root)
            self.assertNotEqual(0, result.returncode)
            self.assertIn('only .github/workflows/release.yml may declare packages: write', result.stderr)


class DockerContractTest(unittest.TestCase):
    def test_copy_chown_towards_the_image_code_is_refused(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(root, 'packaging/docker/Dockerfile', 'FROM scratch\nCOPY --chown=10001:10001 a.jar /opt/nexus/lib/a.jar\n')
            write(root, 'packaging/docker/Dockerfile.runtime', 'FROM scratch\n')
            result = run('docker_contracts.py', root)
            self.assertNotEqual(0, result.returncode)
            self.assertIn('docker contract drift:', result.stderr)
            self.assertIn('packaging/docker/Dockerfile', result.stderr)

    def test_missing_dockerfile_is_a_named_failure(self):
        with tempfile.TemporaryDirectory() as tmp:
            result = run('docker_contracts.py', Path(tmp))
            self.assertNotEqual(0, result.returncode)
            self.assertIn('docker contract drift: packaging/docker/Dockerfile is missing', result.stderr)


class FailClosedOnAnEmptyTreeTest(unittest.TestCase):
    """Each remaining module reads files of the repository: on an empty tree it must fail, never pass vacuously."""

    def test_every_module_fails_on_an_empty_tree(self):
        for module in ('operational_doc_contracts.py', 'benchmark_release_contracts.py', 'maven_doc_contracts.py',
                       'benchmark_threshold_contracts.py', 'ollama_timeout_contracts.py'):
            with self.subTest(module=module), tempfile.TemporaryDirectory() as tmp:
                result = run(module, Path(tmp))
                self.assertNotEqual(0, result.returncode, module)
                self.assertNotIn('=PASS', result.stdout)


class MavenDocContractTest(unittest.TestCase):
    def test_direct_maven_call_in_a_current_page_is_named_with_its_line(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(root, 'docs/developer/page.md', 'Intro\n```powershell\nmvn clean install\n```\n')
            result = run('maven_doc_contracts.py', root)
            self.assertNotEqual(0, result.returncode)
            self.assertIn('docs/developer/page.md:3: calls Maven directly', result.stderr)

    def test_exec_java_without_core_module_is_named(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(root, 'docs/developer/page.md', 'Lancer `./mvnw -q exec:java -Dexec.args=--help`.\n')
            result = run('maven_doc_contracts.py', root)
            self.assertNotEqual(0, result.returncode)
            self.assertIn('docs/developer/page.md:1: exec:java must select the core module', result.stderr)


if __name__ == '__main__':
    unittest.main()
