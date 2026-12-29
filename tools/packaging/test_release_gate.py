"""Regression checks for the inline release gate, including immutable-tag retries."""
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import textwrap
import unittest


WORKFLOW = Path(__file__).resolve().parents[2] / ".github/workflows/release.yml"
# Exercise the exact embedded program: manual dispatch may check out an older
# release tag, which is why the gate deliberately lives in the workflow itself.
GATE = textwrap.dedent(re.search(
    r"(?ms)^          python - <<'PYTHON'\n(.*?)^          PYTHON$",
    WORKFLOW.read_text(encoding="utf-8"),
).group(1))
NAMESPACE = 'xmlns="http://maven.apache.org/POM/4.0.0"'


class ReleaseGateTest(unittest.TestCase):
    def git(self, directory, *args):
        subprocess.run(
            ["git", "-C", str(directory), *args], check=True,
            stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True,
        )

    def fixture(self, directory, root_version="2.4.0", parent_version="2.4.0",
                module_version=None, tag="v2.4.0"):
        self.git(directory, "init", "-q")
        self.git(directory, "config", "user.name", "Release Test")
        self.git(directory, "config", "user.email", "test@example.invalid")
        self.git(directory, "config", "commit.gpgsign", "false")
        self.git(directory, "config", "tag.gpgsign", "false")
        (directory / "pom.xml").write_text(
            f"<project {NAMESPACE}><version>{root_version}</version>"
            "<modules><module>core</module></modules></project>", encoding="utf-8"
        )
        (directory / "core").mkdir()
        own_version = f"<version>{module_version}</version>" if module_version else ""
        (directory / "core" / "pom.xml").write_text(
            f"<project {NAMESPACE}><parent><version>{parent_version}</version></parent>"
            f"{own_version}</project>", encoding="utf-8"
        )
        self.git(directory, "add", ".")
        self.git(directory, "commit", "-qm", "Release candidate")
        self.git(directory, "tag", "-a", tag, "-m", "Release")

    def run_gate(self, directory, tag="v2.4.0"):
        return subprocess.run(
            [sys.executable, "-c", GATE], cwd=directory,
            env={**os.environ, "RELEASE_TAG": tag},
            capture_output=True, text=True,
        )

    def test_matching_annotated_tag_and_module(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory = Path(tmp)
            self.fixture(directory)
            result = self.run_gate(directory)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertIn("Verified", result.stdout)

    def test_central_specific_immutable_tag(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory = Path(tmp)
            self.fixture(directory, tag="central-v2.4.0")
            result = self.run_gate(directory, tag="central-v2.4.0")
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertIn("POM: 2.4.0", result.stdout)

    def test_root_and_module_version_mismatch(self):
        for kwargs, expected in [
            ({"root_version": "2.4.1"}, "Root POM version"),
            ({"parent_version": "2.3.2"}, "expected 2.4.0"),
            ({"module_version": "2.4.1"}, "expected 2.4.0"),
        ]:
            with self.subTest(kwargs=kwargs), tempfile.TemporaryDirectory() as tmp:
                directory = Path(tmp)
                self.fixture(directory, **kwargs)
                result = self.run_gate(directory)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(expected, result.stderr)

    def test_checkout_must_match_tag_commit(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory = Path(tmp)
            self.fixture(directory)
            self.git(directory, "commit", "--allow-empty", "-qm", "Later main commit")
            result = self.run_gate(directory)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("does not match v2.4.0", result.stderr)

    def test_missing_or_invalid_tag(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory = Path(tmp)
            self.fixture(directory)
            for tag in ["v2.4.1", "main", "v2.4.0-SNAPSHOT", "v2.4.0; echo unsafe"]:
                with self.subTest(tag=tag):
                    self.assertNotEqual(self.run_gate(directory, tag).returncode, 0)


if __name__ == "__main__":
    unittest.main()
