"""Modules de contrat extraits de test-operational-doc-contracts.sh : chacun échoue sur un arbre qui viole un contrôle."""

from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

RELEASE = Path(__file__).resolve().parents[1] / 'release'
sys.path.insert(0, str(RELEASE))

from environment_variables import environment_variables  # noqa: E402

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


class DockerBaseImageContractTest(unittest.TestCase):
    """The Docker files of the repository, then the same tree with one rule broken."""

    READ = ('.dockerignore', '.github/dependabot.yml', '.github/workflows/docker-distribution.yml',
            'packaging/docker/Dockerfile', 'packaging/docker/Dockerfile.runtime',
            'packaging/docker/Dockerfile.runtime.dockerignore', 'packaging/docker/docker-compose.yml.template',
            'scripts/release/build-windows-distribution.ps1', 'scripts/release/build-windows-installer.ps1', DOCKER_PAGE)

    def check(self, relative=None, old='', new=''):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for name in self.READ:
                (root / name).parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(RELEASE.parents[1] / name, root / name)
            variables = environment_variables(RELEASE.parents[1])
            write(root, 'core/src/main/java/Variables.java', '\n'.join(f'"{name}"' for name in variables))
            if relative:
                source = (root / relative).read_text(encoding='utf-8')
                self.assertIn(old, source)
                write(root, relative, source.replace(old, new, 1))
            return run('docker_contracts.py', root)

    def refused(self, message, *change):
        result = self.check(*change)
        self.assertNotEqual(0, result.returncode)
        self.assertIn(message, result.stderr)

    def test_repository_files_pass(self):
        result = self.check()
        self.assertEqual(0, result.returncode, result.stderr)

    def test_image_from_a_variable_is_named_with_its_line(self):
        self.refused("packaging/docker/Dockerfile.runtime:1: base image '${RUNTIME_IMAGE}' comes from a variable",
                     'packaging/docker/Dockerfile.runtime', '#', 'FROM ${RUNTIME_IMAGE}\n#')

    def test_image_without_digest_is_named_with_its_line(self):
        self.refused("packaging/docker/Dockerfile.runtime:1: base image 'eclipse-temurin:21.0.13.1_2-jre-ubi10-minimal'"
                     ' must carry its tag and its sha256 digest',
                     'packaging/docker/Dockerfile.runtime', '#', 'FROM eclipse-temurin:21.0.13.1_2-jre-ubi10-minimal\n#')

    def test_copy_from_something_else_than_a_declared_stage_is_refused(self):
        for source in ('alpine:3.22', '0', '${TOOLS}', 'later'):
            with self.subTest(source=source):
                self.refused(f"packaging/docker/Dockerfile.runtime:23: COPY --from='{source}' names no stage declared above",
                             'packaging/docker/Dockerfile.runtime', 'COPY lib/nexus-cli.jar',
                             f'COPY --chown=0:0 \\\n    --from={source} /a /b\nCOPY lib/nexus-cli.jar')

    def test_run_mount_from_something_else_than_a_declared_stage_is_refused(self):
        self.refused("packaging/docker/Dockerfile.runtime:23: RUN --mount from='alpine:3.22' names no stage declared above",
                     'packaging/docker/Dockerfile.runtime', 'COPY lib/nexus-cli.jar',
                     'RUN --network=none --mount=type=cache,target=/c \\\n    --mount="type=bind,from=alpine:3.22,target=/t" true\n'
                     'COPY lib/nexus-cli.jar')

    def test_declared_stage_is_accepted_as_a_source(self):
        result = self.check('packaging/docker/Dockerfile', 'COPY --from=build /workspace/LICENSE',
                            'RUN --mount=type=bind,from=Build,target=/t true\nCOPY --from=build /workspace/LICENSE')
        self.assertEqual(0, result.returncode, result.stderr)

    def test_dependabot_without_the_major_exclusion_is_refused(self):
        self.refused('.github/dependabot.yml: the docker entry must ignore version-update:semver-major of eclipse-temurin',
                     '.github/dependabot.yml', '- dependency-name: "eclipse-temurin"', '- dependency-name: "maven"')

    def test_dependabot_without_the_maven_exclusion_is_refused(self):
        self.refused('.github/dependabot.yml: the docker entry must ignore every update of maven',
                     '.github/dependabot.yml', '- dependency-name: "maven"', '- dependency-name: "debian"')

    def test_a_builder_on_a_newer_java_is_refused(self):
        self.refused('packaging/docker/Dockerfile: the builder must be a maven image on eclipse-temurin 21',
                     'packaging/docker/Dockerfile', '-eclipse-temurin-21@', '-eclipse-temurin-27@')

    def test_dependabot_on_another_directory_is_refused(self):
        self.refused('.github/dependabot.yml must declare one docker entry on /packaging/docker',
                     '.github/dependabot.yml', 'directory: /packaging/docker', 'directory: /')

    def test_variable_missing_from_the_compose_is_refused(self):
        self.refused('docker-compose.yml.template neither transmits nor excludes NEXUS_MAX_INDEX_FILES, read by the code',
                     'packaging/docker/docker-compose.yml.template', '      NEXUS_MAX_INDEX_FILES: "${NEXUS_MAX_INDEX_FILES:-}"\n', '')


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
