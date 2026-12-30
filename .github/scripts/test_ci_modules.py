"""Tests for ci_modules.py on a small made-up repository: python3 -m unittest discover -s .github/scripts"""

import subprocess
import tempfile
import unittest
from pathlib import Path

from ci_modules import changed_files, plan

# module directory -> artifactIds it depends on
MODULES = {
    "tools/api": [],
    "tools/core": ["api"],
    "tools/tck": [],
    "providers/flagd": ["core", "tck"],
    "providers/other": ["tck"],
    "providers/plain": [],
    "hooks/hook": [],
}
ALL = {"api", "core", "tck", "flagd", "other", "plain", "hook"}


def write(path, text=""):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text)


def pom(artifact, dependencies, extra=""):
    deps = "".join(f"<dependency><groupId>g</groupId><artifactId>{d}</artifactId></dependency>" for d in dependencies)
    return (
        '<project xmlns="http://maven.apache.org/POM/4.0.0">'
        f"<groupId>g</groupId><artifactId>{artifact}</artifactId><dependencies>{deps}</dependencies>{extra}</project>"
    )


class PlanTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        listed = "".join(f"<module>{m}</module>" for m in MODULES)
        write(self.root / "pom.xml", pom("parent", [], f"<modules>{listed}</modules>"))
        for module, dependencies in MODULES.items():
            write(self.root / module / "pom.xml", pom(module.split("/")[1], dependencies))
        for provider in ("flagd", "other"):
            write(self.root / f"providers/{provider}/src/test/java/x/providers/{provider}/tck/ATest.java")
        write(self.root / "providers/flagd/.tck-blocking")

    def assert_runs(self, changed, build, blocking=(), informing=(), flagd=False):
        result = plan(self.root, changed)
        names = lambda key: {entry["name"] for entry in result[key]}
        self.assertEqual(names("build"), set(build))
        self.assertEqual(names("tck-blocking"), set(blocking))
        self.assertEqual(names("tck-informing"), set(informing))
        self.assertEqual(result["flagd"], flagd)

    def assert_runs_all(self, changed):
        self.assert_runs(changed, ALL, blocking={"flagd"}, informing={"other"}, flagd=True)

    def test_one_provider(self):
        self.assert_runs(["providers/other/src/main/java/A.java"], {"other"}, informing={"other"})
        self.assert_runs(["providers/plain/pom.xml"], {"plain"})

    def test_tool_with_dependents(self):
        self.assert_runs(["tools/api/src/main/java/A.java"], {"api", "core", "flagd"}, blocking={"flagd"}, flagd=True)

    def test_needs_are_transitive(self):
        entry = plan(self.root, ["providers/flagd/pom.xml"])["build"][0]
        self.assertEqual(entry["needs"], "tools/api,tools/core,tools/tck")

    def test_shared_files(self):
        for path in ["pom.xml", ".github/workflows/ci.yml", ".github/scripts/ci_modules.py", "checkstyle.xml", ".gitmodules"]:
            with self.subTest(path):
                self.assert_runs_all([path, "providers/plain/pom.xml"])

    def test_documentation_only(self):
        self.assert_runs(["README.md", "providers/flagd/README.md", "providers/flagd/CHANGELOG.md", "LICENSE"], set())

    def test_markdown_among_sources_is_not_documentation(self):
        self.assert_runs(["providers/plain/src/test/resources/a.md"], {"plain"})

    def test_deleted_module(self):
        self.assert_runs_all(["providers/gone/pom.xml", "providers/gone/src/main/java/A.java"])

    def test_no_modules_is_an_error(self):
        write(self.root / "pom.xml", "<project/>")
        with self.assertRaisesRegex(SystemExit, "no modules"):
            plan(self.root, None)

    def test_marker_without_a_suite_is_an_error(self):
        write(self.root / "providers/plain/.tck-blocking")
        with self.assertRaisesRegex(SystemExit, "providers/plain"):
            plan(self.root, ["README.md"])

    def git(self, *arguments):
        identity = ["-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false"]
        subprocess.run(["git", "-C", self.root, *identity, *arguments], check=True, capture_output=True)

    def commit(self, path):
        write(self.root / path, path)
        self.git("add", "--all")
        self.git("commit", "-m", path)

    def test_compares_with_the_merge_base_of_the_base_branch(self):
        self.git("init")
        self.commit("first")
        self.git("checkout", "-b", "stack")
        self.commit("providers/other/below")
        self.git("update-ref", "refs/remotes/origin/stack", "HEAD")
        self.git("checkout", "-b", "change")
        self.commit("providers/plain/mine")
        self.git("checkout", "stack")
        self.commit("providers/flagd/later-on-base")
        self.git("update-ref", "refs/remotes/origin/stack", "HEAD")
        self.git("checkout", "change")
        self.assertEqual(changed_files(self.root, "pull_request", "stack"), ["providers/plain/mine"])

    def test_unknown_base_runs_all(self):
        self.git("init")
        self.commit("first")
        self.assertIsNone(changed_files(self.root, "pull_request", "nowhere"))
        self.assert_runs_all(None)

    def test_push_runs_all(self):
        self.assertIsNone(changed_files(self.root, "push", ""))
        self.assert_runs_all(None)

    def test_empty_diff_runs_all(self):
        self.assert_runs_all([])


if __name__ == "__main__":
    unittest.main()
