"""Compare the existing Android CI Gradle calls with and without daemon reuse."""

import json
import os
import re
import shutil
import subprocess
import sys
import time
from pathlib import Path
from xml.etree import ElementTree


CATALOG_CLASS = "com.theskyc.nreader.TranslationFailureDialogTest"
CATALOG_TEST = "missingTagsWithCatalogSourceOffersAnUpdateCheck"


def run_gradle(source, init_script, daemon_flag, args):
    command = [
        sys.executable, "-u", "scripts/retry_gradle_maven_central.py",
        "./gradlew", daemon_flag, "--console", "plain",
        "--init-script", str(init_script), *args,
    ]
    started = time.monotonic()
    daemon_pids = []
    retries = 0
    with subprocess.Popen(
        command, cwd=source, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
        encoding="utf-8", errors="replace",
    ) as process:
        for line in process.stdout:
            print(line, end="", flush=True)
            pid = re.fullmatch(r"BENCHMARK_DAEMON_PID (\d+)\s*", line)
            if pid:
                daemon_pids.append(int(pid.group(1)))
            if line.startswith("Maven Central rate limited Gradle. Retrying"):
                retries += 1
        exit_code = process.wait()
    return {
        "seconds": round(time.monotonic() - started, 2),
        "exit_code": exit_code,
        "daemon_pids": daemon_pids,
        "maven_retries": retries,
    }


def read_tests(source, task, destination):
    destination.mkdir(parents=True, exist_ok=True)
    cases = []
    for report in sorted((source / "app/build/test-results" / task).glob("TEST-*.xml")):
        shutil.copyfile(report, destination / report.name)
        suite = ElementTree.parse(report).getroot()
        for case in suite.findall("testcase"):
            status = next(
                (tag for tag in ("error", "failure", "skipped") if case.find(tag) is not None),
                "passed",
            )
            cases.append((case.get("classname"), case.get("name"), status))
    return sorted(cases)


def read_lint(source):
    issues = []
    reports = sorted((source / "app/build/reports").glob("lint-results-*.xml"))
    for report in reports:
        for issue in ElementTree.parse(report).getroot().findall("issue"):
            locations = tuple(
                (location.get("file", "").removeprefix(f"{source}/"), location.get("line", ""))
                for location in issue.findall("location")
            )
            issues.append((issue.get("id"), issue.get("severity"), locations))
    return len(reports), sorted(issues)


def measure(root, mode, flavor, init_script):
    source = root / mode
    reports = root / "results" / mode
    task = f"test{flavor}DebugUnitTest"
    daemon_flag = "--daemon" if mode == "reuse" else "--no-daemon"
    full = run_gradle(source, init_script, daemon_flag, [
        "-PnreaderReuseUnitTestJvm=true", f":app:{task}",
    ])
    full_cases = read_tests(source, task, reports / "full")
    catalog = None
    catalog_cases = []
    if full["exit_code"] == 0:
        catalog = run_gradle(source, init_script, daemon_flag, [
            "-PnreaderTagCatalogManifestUrl=https://feed.example/tags/manifest-v2.json",
            f":app:{task}", "--tests", f"{CATALOG_CLASS}.{CATALOG_TEST}",
        ])
        catalog_cases = read_tests(source, task, reports / "catalog")
    lint = run_gradle(source, init_script, daemon_flag, [f":app:lint{flavor}Debug"])
    lint_reports, lint_issues = read_lint(source)
    phases = {"full": full, "catalog": catalog, "lint": lint}
    completed = [phase for phase in phases.values() if phase is not None]
    pids = [pid for phase in completed for pid in phase["daemon_pids"]]
    retries = sum(phase["maven_retries"] for phase in completed)
    expected_processes = 1 if mode == "reuse" else 3
    results = {
        "steps": phases,
        "gradle_seconds": round(sum(phase["seconds"] for phase in completed), 2),
        "maven_retries": retries,
        "process_reuse_verified": len(pids) == 3 and len(set(pids)) == expected_processes,
        "test_counts": {
            outcome: sum(case[2] == outcome for case in full_cases)
            for outcome in ("passed", "skipped", "failure", "error")
        },
        "catalog_verified": catalog_cases == [(CATALOG_CLASS, CATALOG_TEST, "passed")],
        "lint_reports": lint_reports,
        "lint_issues": len(lint_issues),
    }
    results["passed"] = (
        len(completed) == 3
        and all(phase["exit_code"] == 0 for phase in completed)
        and results["test_counts"]["passed"] > 0
        and results["test_counts"]["failure"] == 0
        and results["test_counts"]["error"] == 0
        and results["catalog_verified"]
        and lint_reports > 0
    )
    return results, full_cases, lint_issues


def main():
    root = Path(sys.argv[1]).resolve()
    flavor = os.environ["BENCHMARK_FLAVOR"]
    first = os.environ["BENCHMARK_FIRST"]
    order = (first, "reuse" if first == "baseline" else "baseline")
    init_script = root / "benchmark.init.gradle"
    init_script.write_text(
        'gradle.settingsEvaluated {\n'
        '    println("BENCHMARK_DAEMON_PID " + ProcessHandle.current().pid())\n'
        '}\n',
        encoding="utf-8",
    )

    measurements = {}
    full_cases = {}
    lint_issues = {}
    for mode in order:
        print(f"::group::{flavor} {mode}", flush=True)
        try:
            measurements[mode], full_cases[mode], lint_issues[mode] = measure(
                root, mode, flavor, init_script
            )
        finally:
            subprocess.run(["./gradlew", "--stop"], cwd=root / mode, check=True)
            print("::endgroup::", flush=True)

    baseline = measurements["baseline"]
    reuse = measurements["reuse"]
    result = {
        "flavor": flavor,
        "trial": int(os.environ["BENCHMARK_TRIAL"]),
        "order": order,
        "cpus": len(os.sched_getaffinity(0)),
        "runner_image": os.environ.get("ImageVersion"),
        "gradle_cache_hit": os.environ["GRADLE_CACHE_HIT"],
        "robolectric_cache_key": os.environ["ROBOLECTRIC_CACHE_KEY"],
        "baseline": baseline,
        "reuse": reuse,
        "same_full_test_outcomes": full_cases["baseline"] == full_cases["reuse"],
        "same_lint_findings": lint_issues["baseline"] == lint_issues["reuse"],
    }
    result["valid_pair"] = (
        baseline["passed"] and reuse["passed"]
        and baseline["process_reuse_verified"] and reuse["process_reuse_verified"]
        and result["same_full_test_outcomes"] and result["same_lint_findings"]
        and baseline["maven_retries"] == reuse["maven_retries"] == 0
    )
    result["seconds_saved"] = (
        round(baseline["gradle_seconds"] - reuse["gradle_seconds"], 2)
        if result["valid_pair"] else None
    )
    json_text = json.dumps(result, indent=2)
    (root / "results/metrics.json").write_text(json_text + "\n", encoding="utf-8")
    print(f"BENCHMARK_RESULT {json.dumps(result)}", flush=True)
    with Path(os.environ["GITHUB_STEP_SUMMARY"]).open("a", encoding="utf-8") as summary:
        summary.write(f"\n```json\n{json_text}\n```\n")
    if not (
        baseline["passed"] and reuse["passed"]
        and result["same_full_test_outcomes"] and result["same_lint_findings"]
    ):
        raise SystemExit("The two Gradle modes did not produce equivalent successful results")
    if not (baseline["process_reuse_verified"] and reuse["process_reuse_verified"]):
        raise SystemExit("The process IDs did not confirm the requested Gradle daemon modes")


if __name__ == "__main__":
    main()
