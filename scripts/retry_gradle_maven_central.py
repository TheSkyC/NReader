"""Retry a Gradle command when Maven Central rate-limits dependency resolution."""

import re
import subprocess
import sys
import time


CENTRAL_REQUEST = re.compile(
    r"> Could not (?:GET|HEAD) 'https://repo\.maven\.apache\.org/maven2/[^']+'\."
)
RATE_LIMIT = "> Received status code 429 from server: Too Many Requests"
RETRY_DELAYS = (30, 60)


def run_gradle(command):
    central_request = False
    rate_limited = False
    with subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                          encoding="utf-8", errors="replace") as process:
        for line in process.stdout:
            print(line, end="", flush=True)
            detail = line.strip()
            if central_request and detail == RATE_LIMIT:
                rate_limited = True
            central_request = CENTRAL_REQUEST.fullmatch(detail) is not None
        return process.wait(), rate_limited


def run_with_retry(command):
    exit_code, rate_limited = run_gradle(command)
    for delay in RETRY_DELAYS:
        if exit_code == 0 or not rate_limited:
            break
        print(f"Maven Central rate limited Gradle. Retrying in {delay} seconds.", flush=True)
        time.sleep(delay)
        exit_code, rate_limited = run_gradle(command)
    return exit_code


if __name__ == "__main__":
    if len(sys.argv) < 2:
        raise SystemExit("Usage: retry_gradle_maven_central.py <gradle command> [args ...]")
    sys.exit(run_with_retry(sys.argv[1:]))
