#!/usr/bin/env python3
"""Decides which modules CI builds and tests.

    ci_modules.py            in CI: reads GITHUB_EVENT_NAME and GITHUB_BASE_REF
    ci_modules.py FILE...    what a change to these files would run

Prints `modules=[...]` for $GITHUB_OUTPUT: the modules to run and the jobs each one has.
Modules and the dependencies between them come from the poms, ignoring versions.

A provider with a TCK suite also gets a tck job; it blocks with <module>/.tck-blocking.

- A pull request runs the modules it changes and the modules depending on them.
- A change outside the modules (root pom, workflows, this script, build config) runs all.
- A change to documentation or release metadata runs nothing.
- Every other event, and an empty diff, runs all.
- If git cannot compare with the base branch, discovery fails, and with it CI Gate.
"""

import json
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

POM = {"m": "http://maven.apache.org/POM/4.0.0"}

# paths no job builds or tests
IGNORED = re.compile(
    r"(?!.*/src/).*\.md"
    r"|samples/.*"
    r"|LICENSE|CODEOWNERS|\.github/component_owners\.yml"
    r"|renovate\.json|release-please-config\.json|\.release-please-manifest\.json"
)


def read_modules(root):
    """Returns {module directory: directories of the modules it depends on}."""
    reactor = ET.parse(root / "pom.xml").getroot()
    directories = [m.text.strip() for m in reactor.findall("m:modules/m:module", POM)]

    def artifact(element):
        return element.findtext("m:artifactId", "", POM).strip()

    poms = {directory: ET.parse(root / directory / "pom.xml").getroot() for directory in directories}
    modules = {}
    for directory, pom in poms.items():
        wanted = {artifact(d) for d in pom.iter("{%s}dependency" % POM["m"])}
        modules[directory] = {other for other in poms if other != directory and artifact(poms[other]) in wanted}
    # empty matrices would skip every job and leave the gate green
    if not modules:
        sys.exit("no modules found in the root pom")
    return modules


def closure(start, edges):
    """Returns the nodes in start and everything reachable from them."""
    seen, todo = set(), list(start)
    while todo:
        node = todo.pop()
        if node not in seen:
            seen.add(node)
            todo.extend(edges[node])
    return seen


def changed_files(root, event, base):
    """Returns the files a pull request changes, or None for any other event."""
    if event != "pull_request":
        return None
    # three dots: compare with the merge base, so only the pull request's own changes count
    command = ["git", "-C", str(root), "diff", "--name-only", "--no-renames", "-z", f"origin/{base}...HEAD"]
    output = subprocess.run(command, check=True, stdout=subprocess.PIPE, text=True).stdout
    return [path for path in output.split("\0") if path]


def plan(root, changed):
    """Returns the modules to run for the changed files; None or an empty list runs all."""
    modules = read_modules(root)

    run_all = not changed
    touched = set()
    for path in changed or []:
        if IGNORED.fullmatch(path):
            continue
        module = next((m for m in modules if path == m or path.startswith(m + "/")), None)
        if module is None:
            run_all = True
        else:
            touched.add(module)

    dependents = {m: {other for other in modules if m in modules[other]} for m in modules}
    affected = set(modules) if run_all else closure(touched, dependents)

    def has_tck(module):
        # the same classes the root pom's tck profile selects
        tests = root / module / "src/test/java"
        return module.startswith("providers/") and any(tests.glob("**/providers/*/tck/*.java"))

    def blocks(module):
        return (root / module / ".tck-blocking").exists()

    # a marker that gates nothing, e.g. because the suite moved, must not pass silently
    for marker in root.glob("*/*/.tck-blocking"):
        folder = marker.parent.relative_to(root).as_posix()
        if folder not in modules or not has_tck(folder):
            sys.exit(f"{folder} has .tck-blocking but no TCK suite")

    def jobs(module):
        return {
            "name": module.split("/")[-1],
            "dir": module,
            # what has to be installed before the module builds on its own
            "needs": ",".join(sorted(closure([module], modules) - {module})),
            "tck": has_tck(module),
            "tck-blocking": blocks(module),
        }

    return [jobs(m) for m in modules if m in affected]


def main(arguments):
    root = Path(__file__).resolve().parents[2]
    changed = arguments or changed_files(root, os.environ.get("GITHUB_EVENT_NAME"), os.environ.get("GITHUB_BASE_REF"))
    # repr, because a file name with a new line could start a workflow command
    names = "not a pull request" if changed is None else " ".join(map(repr, changed))
    print("changed files:", names, file=sys.stderr)
    print("modules=" + json.dumps(plan(root, changed), separators=(",", ":")))


if __name__ == "__main__":
    main(sys.argv[1:])
