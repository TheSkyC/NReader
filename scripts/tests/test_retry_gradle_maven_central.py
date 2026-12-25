import contextlib
import io
import sys
import unittest
from unittest.mock import call, patch

from scripts import retry_gradle_maven_central as retry


class GradleMavenCentralRetryTest(unittest.TestCase):
    def test_detects_maven_central_429_and_streams_output(self):
        for method in ("GET", "HEAD"):
            with self.subTest(method=method):
                detail = (
                    f"  > Could not {method} "
                    "'https://repo.maven.apache.org/maven2/junit/junit/4.13.2/junit-4.13.2.pom'.\n"
                    "    > Received status code 429 from server: Too Many Requests\n"
                )
                output = io.StringIO()
                with contextlib.redirect_stdout(output):
                    result = retry.run_gradle(self.command_with_stderr(detail))
                self.assertEqual((1, True), result)
                self.assertEqual(detail, output.getvalue())

    def test_ignores_other_gradle_failures(self):
        rate_limit = "    > Received status code 429 from server: Too Many Requests\n"
        central_request = "  > Could not GET 'https://repo.maven.apache.org/maven2/a.pom'.\n"
        for detail in (
            "ExampleTest > assertion FAILED\n",
            "  > Could not GET 'https://dl.google.com/dl/android/maven2/a.pom'.\n" + rate_limit,
            central_request + "    > Received status code 503 from server: Service Unavailable\n",
            central_request + "Another error\n" + rate_limit,
        ):
            with self.subTest(detail=detail), contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual((1, False), retry.run_gradle(self.command_with_stderr(detail)))

    def test_waits_and_retries_until_success(self):
        self.assert_retries([(1, True), (1, True), (0, False)], 0, [30, 60])

    def test_stops_after_the_retry_budget(self):
        self.assert_retries([(1, True), (1, True), (2, True)], 2, [30, 60])

    def test_stops_immediately_without_a_rate_limit(self):
        self.assert_retries([(1, False)], 1, [])

    def test_stops_if_a_retry_fails_for_another_reason(self):
        self.assert_retries([(1, True), (2, False)], 2, [30])

    def test_stops_when_gradle_succeeds(self):
        self.assert_retries([(0, True)], 0, [])

    def assert_retries(self, results, exit_code, delays):
        command = ["./gradlew", "test"]
        with patch.object(retry, "run_gradle", side_effect=results) as run_gradle, \
                patch.object(retry.time, "sleep") as sleep, \
                contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(exit_code, retry.run_with_retry(command))
        self.assertEqual([call(command)] * len(results), run_gradle.call_args_list)
        self.assertEqual([call(delay) for delay in delays], sleep.call_args_list)

    @staticmethod
    def command_with_stderr(detail):
        return [sys.executable, "-c", f"import sys; sys.stderr.write({detail!r}); sys.exit(1)"]
