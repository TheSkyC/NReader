import copy
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import textwrap
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import check_api_rate_policy as policy


class ApiRatePolicyTest(unittest.TestCase):
    def setUp(self):
        self.reviewed = policy.validate_policy(policy.parse_json(policy.POLICY.read_bytes(), 8192))
        self.description = (
            "Search.\n\n**Rate limits:**\n"
            "When `auth=anon`:\n  - 10/1min per IP\n"
            "When `auth=user|key`:\n  - 20/1min per IP"
        )
        self.spec = {
            "openapi": "3.1.0",
            "info": {"version": self.reviewed["openapi_version"]},
            "paths": {
                "/api/v2/search": {"get": {"description": self.description}},
                "/api/v2/galleries/{gallery_id}": {"get": {"description": (
                    "Gallery.\n\n**Rate limits:**\n"
                    "When `auth=anon`:\n  - 20/1min per IP\n"
                    "When `auth=user|key`:\n  - 45/1min per IP")}},
                "/api/v2/galleries": {"get": {"description": (
                    "List.\n\n**Rate limits:**\n"
                    "When `auth=anon`:\n  - 15/1min per IP\n"
                    "When `auth=user|key`:\n  - 30/1min per IP")}},
                "/api/v2/galleries/random": {"get": {"description": (
                    "Random.\n\n**Rate limits:**\n"
                    "When `auth=anon`:\n  - 20/1min per IP\n"
                    "When `auth=user|key`:\n  - 30/1min per IP")}},
                "/api/v2/galleries/{gallery_id}/comments": {"get": {"description": (
                    "Comments.\n\n**Rate limits:**\n"
                    "When `auth=anon`:\n  - 30/1min per IP\n"
                    "When `auth=user|key`:\n  - 60/1min per IP")}},
                "/api/v2/galleries/{gallery_id}/download": {"post": {"description": (
                    "Download.\n\n**Rate limits:**\n"
                    "When `format=torrent`:\n  - 5/1min per IP\n  - 10/5min per user\n"
                    "  - 5/1min per API key owner\n"
                    "When `format=zip|cbz (default)`:\n  - 10/5min per IP\n"
                    "  - 7/5min per user\n  - 10/5min per API key owner")}},
                "/api/v2/tags/ids": {"get": {"description": (
                    "Tags.\n\n**Rate limits:**\n  - 15/1min per IP")}},
                "/api/v2/galleries/{gallery_id}/favorite": {"get": {"description": (
                    "Favorite.\n\n**Rate limits:**\n"
                    "- 15/1min per user\n- 15/1min per API key owner")}},
                "/api/v2/favorites": {"get": {"description": (
                    "Favorites.\n\n**Rate limits:**\n"
                    "- 15/1min per user\n- 15/1min per API key owner")}},
                "/api/v2/favorites/random": {"get": {"description": (
                    "Random favorite.\n\n**Rate limits:**\n"
                    "- 15/1min per user\n- 15/1min per API key owner")}},
                "/api/v2/blacklist": {"get": {"description": (
                    "Blacklist.\n\n**Rate limits:**\n"
                    "- 15/1min per user\n- 15/1min per API key owner")}},
                "/api/v2/blacklist/ids": {"get": {"description": (
                    "Blacklist IDs.\n\n**Rate limits:**\n- 45/1min per user")}},
                "/api/v2/user": {"get": {"description": (
                    "User profile.\n\n**Rate limits:**\n"
                    "- 45/1min per user\n- 45/1min per API key owner")}},
            },
        }

    def without_rate_limits(self):
        spec = copy.deepcopy(self.spec)
        for methods in spec["paths"].values():
            for operation in methods.values():
                operation["description"] = operation["description"].split(
                    "\n\n**Rate limits:**", 1
                )[0]
        return spec

    def test_extracts_operation_and_accepts_whitespace(self):
        version, operation, _ = policy.extract_search(self.spec)
        self.assertEqual(version, self.reviewed["openapi_version"])
        self.assertEqual(operation, self.reviewed["operation"])
        self.spec["paths"]["/api/v2/search"]["get"]["description"] = self.description.replace(
            "per IP", "per   IP"
        )
        self.assertEqual(policy.extract_search(self.spec)[1], operation)

    def test_changed_values_are_returned_for_review(self):
        self.spec["paths"]["/api/v2/search"]["get"]["description"] = self.description.replace(
            "10/1min", "8/1min"
        )
        self.assertEqual(policy.extract_search(self.spec)[1]["anonymous_limit"], 8)

    def test_unknown_scope_extra_rule_and_different_windows_fail(self):
        for description in (
            self.description.replace("per IP", "per user"),
            self.description + "\n  - 3/1min per user",
            self.description.replace("20/1min", "20/5min"),
            self.description.replace("auth=user|key", "auth=user"),
            self.description + "\n**Rate limits:**",
        ):
            self.spec["paths"]["/api/v2/search"]["get"]["description"] = description
            with self.subTest(description=description), self.assertRaises(ValueError):
                policy.extract_search(self.spec)

    def test_duplicate_keys_invalid_types_and_size_fail(self):
        with self.assertRaises(ValueError):
            policy.parse_json(b'{"schema": 1, "schema": 2}', 100)
        with self.assertRaises(ValueError):
            policy.parse_json(b" " * 101, 100)
        for key, value in (("anonymous_limit", True), ("window_seconds", 0),
                           ("scope", "user"), ("path", "/api/v2/other")):
            invalid = copy.deepcopy(self.reviewed)
            invalid["operation"][key] = value
            with self.subTest(key=key), self.assertRaises(ValueError):
                policy.validate_policy(invalid)
        for key, value in (("schema", 10), ("rate_limit_source_version", ""),
                           ("rate_limit_source_version", "bad version")):
            invalid = copy.deepcopy(self.reviewed)
            invalid[key] = value
            with self.subTest(key=key, value=value), self.assertRaises(ValueError):
                policy.validate_policy(invalid)
        missing = copy.deepcopy(self.reviewed)
        del missing["rate_limit_source_version"]
        with self.assertRaises(ValueError):
            policy.validate_policy(missing)

    def test_official_json_shape_is_required(self):
        for invalid in ({}, {"info": {"version": "1"}}, [],
                        dict(self.spec, openapi="2.0"), dict(self.spec, openapi=None)):
            with self.subTest(spec=invalid), self.assertRaises(ValueError):
                policy.extract_search(invalid)

    def test_unpublished_rate_limits_require_review(self):
        result = policy.compare_spec(self.reviewed, self.without_rate_limits())
        self.assertEqual(result["status"], "rates_unpublished")
        self.assertFalse(result["rate_limits_published"])
        self.assertEqual(result["candidate_version"], self.reviewed["openapi_version"])
        self.assertEqual(
            result["reviewed_rate_limit_source_version"],
            self.reviewed["rate_limit_source_version"],
        )
        self.assertNotIn("candidate_operation", result)
        self.assertEqual(result["description"], "Search.")

    def test_partial_or_empty_rate_limit_descriptions_are_errors(self):
        partial = copy.deepcopy(self.spec)
        partial["paths"]["/api/v2/search"]["get"]["description"] = "Search."
        result = policy.compare_spec(self.reviewed, partial)
        self.assertEqual(result["status"], "unrecognized_rules")
        self.assertIn("partially published", result["error"])
        self.assertNotIn("candidate_operation", result)

        empty = self.without_rate_limits()
        empty["paths"]["/api/v2/search"]["get"]["description"] = " "
        result = policy.compare_spec(self.reviewed, empty)
        self.assertEqual(result["status"], "invalid_spec")

    def test_structured_results_distinguish_changes_and_ambiguity(self):
        self.assertEqual(policy.compare_spec(self.reviewed, self.spec)["status"], "match")
        changed = copy.deepcopy(self.spec)
        changed["info"]["version"] = "next"
        self.assertEqual(policy.compare_spec(self.reviewed, changed)["status"], "version_changed")
        changed["paths"]["/api/v2/search"]["get"]["description"] = self.description.replace("10/1min", "8/1min")
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "rules_changed")
        self.assertEqual(result["candidate_operation"]["anonymous_limit"], 8)
        self.assertEqual(result["reviewed_operation"]["anonymous_limit"], 10)
        changed["paths"]["/api/v2/search"]["get"]["description"] = self.description + "\n- 3/1min per user"
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "unrecognized_rules")
        self.assertNotIn("candidate_operation", result)
        self.assertEqual(policy.compare_spec(self.reviewed, {})["status"], "invalid_spec")

    def test_detail_rule_changes_and_unrecognized_scope_require_review(self):
        path = "/api/v2/galleries/{gallery_id}"
        changed = copy.deepcopy(self.spec)
        description = changed["paths"][path]["get"]["description"]
        changed["paths"][path]["get"]["description"] = description.replace("45/1min", "40/1min")
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "rules_changed")
        self.assertEqual(result["candidate_detail_operation"]["authenticated_limit"], 40)
        changed["paths"][path]["get"]["description"] = description + "\n- 3/1min per user"
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "unrecognized_rules")
        self.assertNotIn("candidate_detail_operation", result)

    def test_list_rule_changes_and_unrecognized_scope_require_review(self):
        changed = copy.deepcopy(self.spec)
        path = "/api/v2/galleries"
        description = changed["paths"][path]["get"]["description"]
        changed["paths"][path]["get"]["description"] = description.replace("15/1min", "12/1min")
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "rules_changed")
        self.assertEqual(result["candidate_list_operation"]["anonymous_limit"], 12)
        changed["paths"][path]["get"]["description"] = description + "\n- 3/1min per user"
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "unrecognized_rules")
        self.assertNotIn("candidate_list_operation", result)

    def test_random_rule_changes_and_unrecognized_scope_require_review(self):
        changed = copy.deepcopy(self.spec)
        path = "/api/v2/galleries/random"
        description = changed["paths"][path]["get"]["description"]
        changed["paths"][path]["get"]["description"] = description.replace("20/1min", "16/1min")
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "rules_changed")
        self.assertEqual(result["candidate_random_operation"]["anonymous_limit"], 16)
        changed["paths"][path]["get"]["description"] = description + "\n- 3/1min per user"
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "unrecognized_rules")
        self.assertNotIn("candidate_random_operation", result)

    def test_comments_rule_changes_and_unrecognized_scope_require_review(self):
        changed = copy.deepcopy(self.spec)
        path = "/api/v2/galleries/{gallery_id}/comments"
        description = changed["paths"][path]["get"]["description"]
        changed["paths"][path]["get"]["description"] = description.replace("30/1min", "25/1min")
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "rules_changed")
        self.assertEqual(result["candidate_comments_operation"]["anonymous_limit"], 25)
        changed["paths"][path]["get"]["description"] = description + "\n- 3/1min per user"
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "unrecognized_rules")
        self.assertNotIn("candidate_comments_operation", result)

    def test_archive_rules_require_review_for_changes_or_ambiguous_scopes(self):
        changed = copy.deepcopy(self.spec)
        path = "/api/v2/galleries/{gallery_id}/download"
        description = changed["paths"][path]["post"]["description"]
        changed["paths"][path]["post"]["description"] = description.replace("7/5min per user", "6/5min per user")
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "rules_changed")
        self.assertEqual(result["candidate_archive_operation"]["user_limit"], 6)
        for invalid in (description + "\n- 2/1min per user",
                        description.replace("7/5min per user", "7/1min per user"),
                        description.replace("10/5min per API key owner", "10/5min per key")):
            changed["paths"][path]["post"]["description"] = invalid
            result = policy.compare_spec(self.reviewed, changed)
            self.assertEqual(result["status"], "unrecognized_rules")
            self.assertNotIn("candidate_archive_operation", result)

    def test_tag_id_rule_changes_and_unrecognized_scope_require_review(self):
        changed = copy.deepcopy(self.spec)
        path = "/api/v2/tags/ids"
        description = changed["paths"][path]["get"]["description"]
        changed["paths"][path]["get"]["description"] = description.replace("15/1min", "12/1min")
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "rules_changed")
        self.assertEqual(result["candidate_tag_ids_operation"]["limit"], 12)
        changed["paths"][path]["get"]["description"] = description.replace("per IP", "per user")
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "unrecognized_rules")
        self.assertNotIn("candidate_tag_ids_operation", result)

    def test_account_rule_changes_and_unrecognized_scope_require_review(self):
        changed = copy.deepcopy(self.spec)
        path = "/api/v2/favorites"
        description = changed["paths"][path]["get"]["description"]
        changed["paths"][path]["get"]["description"] = description.replace(
            "15/1min", "12/1min"
        )
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "rules_changed")
        self.assertEqual(result["candidate_account_read_operations"]["favorites_operation"]["limit"], 12)
        changed["paths"][path]["get"]["description"] = description.replace("per user", "per IP")
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "unrecognized_rules")
        self.assertNotIn("candidate_account_read_operations", result)

    def test_user_profile_rule_changes_and_unrecognized_scope_require_review(self):
        changed = copy.deepcopy(self.spec)
        path = "/api/v2/user"
        description = changed["paths"][path]["get"]["description"]
        changed["paths"][path]["get"]["description"] = description.replace("45/1min", "40/1min")
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "rules_changed")
        self.assertEqual(result["candidate_account_read_operations"]["user_profile_operation"]["limit"], 40)
        self.assertEqual(
            result["reviewed_account_read_operations"]["user_profile_operation"],
            self.reviewed["user_profile_operation"],
        )
        changed["paths"][path]["get"]["description"] = description.replace("per user", "per IP")
        result = policy.compare_spec(self.reviewed, changed)
        self.assertEqual(result["status"], "unrecognized_rules")
        self.assertNotIn("candidate_account_read_operations", result)

    def test_structured_result_bounds_unrecognized_description(self):
        self.spec["paths"]["/api/v2/search"]["get"]["description"] = self.description + "x" * 10000
        result = policy.compare_spec(self.reviewed, self.spec)
        self.assertEqual(result["status"], "unrecognized_rules")
        self.assertEqual(len(result["description"]), 8192)
        self.assertTrue(result["description_truncated"])

    def test_json_rejects_nonstandard_constants(self):
        for value in (b'NaN', b'Infinity', b'-Infinity'):
            with self.subTest(value=value), self.assertRaises(ValueError):
                policy.parse_json(value, 100)

    def test_cli_report_distinguishes_invalid_json_and_missing_file(self):
        with tempfile.TemporaryDirectory() as directory:
            fixture = Path(directory) / "openapi.json"
            report = Path(directory) / "report.json"
            fixture.write_text('{invalid', encoding="utf-8")
            command = [sys.executable, str(Path(policy.__file__)), "--spec", str(fixture), "--report", str(report)]
            result = subprocess.run(command, capture_output=True, text=True, encoding="utf-8", check=False)
            self.assertEqual(result.returncode, 2)
            self.assertEqual(json.loads(report.read_text(encoding="utf-8"))["status"], "invalid_spec")
            fixture.unlink()
            result = subprocess.run(command, capture_output=True, text=True, encoding="utf-8", check=False)
            self.assertEqual(result.returncode, 2)
            self.assertEqual(json.loads(report.read_text(encoding="utf-8"))["status"], "fetch_error")

    def test_cli_report_preserves_unrecognized_evidence_without_candidate(self):
        self.spec["paths"]["/api/v2/search"]["get"]["description"] = self.description.replace("per IP", "per user")
        with tempfile.TemporaryDirectory() as directory:
            fixture = Path(directory) / "openapi.json"
            report = Path(directory) / "report.json"
            fixture.write_text(json.dumps(self.spec), encoding="utf-8")
            result = subprocess.run(
                [sys.executable, str(Path(policy.__file__)), "--spec", str(fixture), "--report", str(report)],
                capture_output=True, text=True, encoding="utf-8", check=False,
            )
            self.assertEqual(result.returncode, 2)
            data = json.loads(report.read_text(encoding="utf-8"))
            self.assertEqual(data["status"], "unrecognized_rules")
            self.assertIn("per user", data["description"])
            self.assertNotIn("candidate_operation", data)

    def test_cli_reports_unpublished_rate_limits_for_review(self):
        with tempfile.TemporaryDirectory() as directory:
            fixture = Path(directory) / "openapi.json"
            report = Path(directory) / "report.json"
            fixture.write_text(json.dumps(self.without_rate_limits()), encoding="utf-8")
            result = subprocess.run(
                [sys.executable, str(Path(policy.__file__)), "--spec", str(fixture), "--report", str(report)],
                capture_output=True, text=True, encoding="utf-8", check=False,
            )
            self.assertEqual(result.returncode, 1)
            self.assertIn("Review required", result.stdout)
            data = json.loads(report.read_text(encoding="utf-8"))
            self.assertEqual(data["status"], "rates_unpublished")
            self.assertEqual(data["description"], "Search.")
            self.assertNotIn("candidate_operation", data)

    def test_cli_candidate_uses_current_version_for_published_rules(self):
        changed = copy.deepcopy(self.spec)
        changed["info"]["version"] = "next"
        with tempfile.TemporaryDirectory() as directory:
            fixture = Path(directory) / "openapi.json"
            report = Path(directory) / "report.json"
            fixture.write_text(json.dumps(changed), encoding="utf-8")
            result = subprocess.run(
                [sys.executable, str(Path(policy.__file__)), "--spec", str(fixture), "--report", str(report)],
                capture_output=True, text=True, encoding="utf-8", check=False,
            )
            self.assertEqual(result.returncode, 1)
            self.assertIn('"rate_limit_source_version": "next"', result.stdout)
            data = json.loads(report.read_text(encoding="utf-8"))
            self.assertEqual(data["status"], "version_changed")
            self.assertEqual(data["candidate_version"], "next")

    def test_workflow_classifies_results_without_modifying_policy(self):
        workflow = Path(policy.__file__).resolve().parents[1] / ".github/workflows/check_api_rate_policy.yml"
        contents = workflow.read_text(encoding="utf-8")
        script = textwrap.dedent(contents.split("python - <<'PY'\n", 1)[1].split("\n                    PY", 1)[0])
        for status in ("match", "version_changed", "rules_changed", "rates_unpublished", "unrecognized_rules",
                       "invalid_policy", "invalid_spec", "fetch_error", "unexpected"):
            with self.subTest(status=status), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                (root / "docs").mkdir()
                (root / "api-policy-report.json").write_text(json.dumps({"status": status}), encoding="utf-8")
                summary = root / "summary"
                exit_code = {
                    "match": "0",
                    "version_changed": "1",
                    "rules_changed": "1",
                    "rates_unpublished": "1",
                }.get(status, "2")
                environment = dict(os.environ, RUNNER_TEMP=directory,
                                   GITHUB_STEP_SUMMARY=str(summary), API_CHECK_EXIT=exit_code)
                result = subprocess.run([sys.executable, "-c", script], cwd=root, env=environment,
                                        capture_output=True, text=True, encoding="utf-8", check=False)
                changed = status in {
                    "version_changed",
                    "rules_changed",
                    "rates_unpublished",
                    "unrecognized_rules",
                }
                self.assertEqual(result.returncode == 0, changed or status == "match", result.stderr)
                self.assertEqual((root / "docs/api-policy-candidate.json").exists(), changed)
                self.assertEqual("::warning title=API rate policy review required::" in result.stdout, changed)
                reported = "invalid_result" if status == "unexpected" else status
                expected_summary = f"API policy check: {reported}\n"
                if changed:
                    expected_summary += (
                        "Candidate saved to docs/api-policy-candidate.json and uploaded as an artifact; "
                        "manual review is required.\n"
                    )
                self.assertEqual(summary.read_text(encoding="utf-8"), expected_summary)

    def test_workflow_summarizes_invalid_checker_reports(self):
        workflow = Path(policy.__file__).resolve().parents[1] / ".github/workflows/check_api_rate_policy.yml"
        contents = workflow.read_text(encoding="utf-8")
        script = textwrap.dedent(contents.split("python - <<'PY'\n", 1)[1].split("\n                    PY", 1)[0])
        for report in (None, '{invalid', '[]', '{"status":[]}', '{"status":"match"}'):
            with self.subTest(report=report), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                if report is not None:
                    (root / "api-policy-report.json").write_text(report, encoding="utf-8")
                summary = root / "summary"
                environment = dict(os.environ, RUNNER_TEMP=directory,
                                   GITHUB_STEP_SUMMARY=str(summary), API_CHECK_EXIT="1")
                result = subprocess.run([sys.executable, "-c", script], cwd=root, env=environment,
                                        capture_output=True, text=True, encoding="utf-8", check=False)
                self.assertNotEqual(result.returncode, 0)
                self.assertEqual(summary.read_text(encoding="utf-8"), "API policy check: invalid_result\n")
                self.assertFalse((root / "docs/api-policy-candidate.json").exists())

    def test_workflow_uploads_candidates_without_creating_branches(self):
        workflow = Path(policy.__file__).resolve().parents[1] / ".github/workflows/check_api_rate_policy.yml"
        contents = workflow.read_text(encoding="utf-8")
        self.assertNotIn("create-pull-request@", contents)
        self.assertIn("docs/api-policy-candidate.json", contents)
        self.assertIn("manual review is required", contents)

    def test_cli_reports_unrecognized_description_for_review(self):
        self.spec["paths"]["/api/v2/search"]["get"]["description"] = self.description.replace(
            "per IP", "per user"
        )
        with tempfile.TemporaryDirectory() as directory:
            fixture = Path(directory) / "openapi.json"
            fixture.write_text(json.dumps(self.spec), encoding="utf-8")
            result = subprocess.run(
                [sys.executable, str(Path(policy.__file__)), "--spec", str(fixture)],
                capture_output=True, text=True, encoding="utf-8", check=False,
            )
        self.assertEqual(result.returncode, 2)
        self.assertIn("per user", result.stdout)
        self.assertIn("Unsupported search rate-limit description", result.stderr)

    def test_cli_validates_policy_without_network(self):
        result = subprocess.run(
            [sys.executable, str(Path(policy.__file__)), "--validate-only"],
            capture_output=True, text=True, encoding="utf-8", check=False,
            timeout=10,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("Reviewed API policy is valid", result.stdout)
        with mock.patch.object(sys, "argv", ["check_api_rate_policy.py", "--validate-only"]), \
             mock.patch.object(policy, "fetch_spec", side_effect=AssertionError("unexpected network")):
            self.assertEqual(policy.main(), 0)

    def test_offline_validation_rejects_invalid_policy(self):
        with tempfile.TemporaryDirectory() as directory:
            invalid = Path(directory) / "policy.json"
            invalid.write_text('{"schema": 2}', encoding="utf-8")
            with mock.patch.object(policy, "POLICY", invalid), \
                 mock.patch.object(sys, "argv", ["check_api_rate_policy.py", "--validate-only"]), \
                 mock.patch.object(policy, "fetch_spec", side_effect=AssertionError("unexpected network")):
                self.assertEqual(policy.main(), 2)

    def test_cli_rejects_conflicting_modes(self):
        result = subprocess.run(
            [sys.executable, str(Path(policy.__file__)), "--validate-only", "--spec", "missing.json"],
            capture_output=True, text=True, encoding="utf-8", check=False,
            timeout=10,
        )
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("not allowed", result.stderr)


if __name__ == "__main__":
    unittest.main()
