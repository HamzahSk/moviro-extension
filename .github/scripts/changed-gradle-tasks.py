#!/usr/bin/env python3
"""Select Gradle verification tasks for the changed providers/libraries only."""

from __future__ import annotations

import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PROJECT_DEPENDENCY = re.compile(r'project\(\s*["\'](:[A-Za-z0-9_-]+(?:\:[A-Za-z0-9_-]+)*)["\']\s*\)')
ROOT_BUILD_FILES = {
    "build.gradle.kts",
    "settings.gradle.kts",
    "gradle.properties",
}


def git(*args: str, check: bool = True) -> str:
    result = subprocess.run(
        ["git", *args], cwd=ROOT, text=True, stdout=subprocess.PIPE,
        stderr=subprocess.PIPE, check=False,
    )
    if check and result.returncode:
        raise RuntimeError(result.stderr.strip() or f"git {' '.join(args)} failed")
    return result.stdout.strip()


def resolve_base(requested: str) -> str:
    candidates = [requested, "origin/main"]
    for candidate in candidates:
        if candidate and git("rev-parse", "--verify", f"{candidate}^{{commit}}", check=False):
            return candidate
    # A shallow/initial branch still gets a useful last-commit comparison.
    if git("rev-parse", "--verify", "HEAD^", check=False):
        return "HEAD^"
    raise RuntimeError("Cannot determine a comparison base for changed-file detection")


def changed_files(requested_base: str) -> list[str]:
    base = resolve_base(requested_base)
    try:
        output = git("diff", "--name-only", "--no-renames", "--diff-filter=ACMRTD", f"{base}...HEAD")
    except RuntimeError as exc:
        if "no merge base" not in str(exc).lower():
            raise
        # Arena snapshots can graft history at the base commit; compare trees directly.
        print("::warning::No merge base in local history; comparing base and HEAD trees.")
        output = git("diff", "--name-only", "--no-renames", "--diff-filter=ACMRTD", f"{base}..HEAD")
    return [path for path in output.splitlines() if path]


def module_for_path(path: str) -> str | None:
    parts = Path(path).parts
    if len(parts) >= 3 and parts[0] == "src":
        return f":{parts[1]}:{parts[2]}"
    if len(parts) >= 2 and parts[0] == "lib":
        return f":lib:{parts[1]}"
    return None


def project_dependency_graph() -> tuple[dict[str, set[str]], set[str], set[str]]:
    graph: dict[str, set[str]] = {}
    providers: set[str] = set()
    libraries: set[str] = set()

    for build_file in ROOT.glob("src/*/*/build.gradle.kts"):
        if len(build_file.relative_to(ROOT).parts) != 4:
            continue
        module = module_for_path(str(build_file.relative_to(ROOT)))
        if module:
            providers.add(module)
            graph[module] = set(PROJECT_DEPENDENCY.findall(build_file.read_text(encoding="utf-8")))

    for build_file in ROOT.glob("lib/*/build.gradle.kts"):
        module = module_for_path(str(build_file.relative_to(ROOT)))
        if module:
            libraries.add(module)
            graph[module] = set(PROJECT_DEPENDENCY.findall(build_file.read_text(encoding="utf-8")))

    return graph, providers, libraries


def transitive_dependencies(module: str, graph: dict[str, set[str]]) -> set[str]:
    found: set[str] = set()
    pending = list(graph.get(module, set()))
    while pending:
        dependency = pending.pop()
        if dependency in found:
            continue
        found.add(dependency)
        pending.extend(graph.get(dependency, set()) - found)
    return found


def write_output(key: str, value: str) -> None:
    output_file = os.environ.get("GITHUB_OUTPUT")
    if output_file:
        with open(output_file, "a", encoding="utf-8") as output:
            output.write(f"{key}={value}\n")
    print(f"{key}={value}")


def main() -> int:
    requested_base = sys.argv[1] if len(sys.argv) > 1 else "origin/main"
    changed = changed_files(requested_base)
    graph, providers, libraries = project_dependency_graph()
    changed_modules = {module for path in changed if (module := module_for_path(path))}
    changed_libraries = changed_modules & libraries
    changed_providers = changed_modules & providers

    root_configuration_changed = any(
        path in ROOT_BUILD_FILES
        or path.startswith("gradle/")
        or path in {"gradlew", "gradlew.bat"}
        or (
            path.endswith("/build.gradle.kts")
            and (path.startswith("src/") or path.startswith("lib/"))
            and not (ROOT / path).is_file()
        )
        for path in changed
    )

    if root_configuration_changed:
        gradle_tasks = ["make", "makePluginsJson"]
        reason = "root Gradle configuration changed; run full build"
    else:
        affected_providers = set(changed_providers)
        for provider in providers:
            if transitive_dependencies(provider, graph) & changed_libraries:
                affected_providers.add(provider)

        gradle_tasks = sorted(f"{module}:testDebugUnitTest" for module in changed_libraries)
        gradle_tasks.extend(f"{module}:make" for module in sorted(affected_providers))
        gradle_tasks = sorted(set(gradle_tasks))
        reason = "only changed library tests and dependent/changed providers"

    run_js = any(
        path == "xvideos-toolkit.js"
        or path == "xhamster-toolkit.js"
        or (path.startswith("tests/") and path.endswith(".mjs"))
        for path in changed
    )

    write_output("gradle_tasks", " ".join(gradle_tasks))
    write_output("run_gradle", "true" if gradle_tasks else "false")
    write_output("run_js", "true" if run_js else "false")
    write_output("changed_files", str(len(changed)))
    print(f"Verification plan: {reason}; files changed: {len(changed)}")
    if gradle_tasks:
        print("Gradle tasks: " + " ".join(gradle_tasks))
    else:
        print("No Gradle modules changed; Gradle build skipped.")
    if run_js:
        print("Node parser tests enabled.")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:  # CI should show the reason rather than silently skip checks.
        print(f"::error::{exc}", file=sys.stderr)
        raise SystemExit(1)
