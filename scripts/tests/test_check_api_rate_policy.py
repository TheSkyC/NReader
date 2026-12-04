import copy
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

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
            "paths": {"/api/v2/search": {"get": {"description": self.description}}},
        }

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

    def test_official_json_shape_is_required(self):
        for invalid in ({}, {"info": {"version": "1"}}, [],
                        dict(self.spec, openapi="2.0"), dict(self.spec, openapi=None)):
            with self.subTest(spec=invalid), self.assertRaises(ValueError):
                policy.extract_search(invalid)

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


if __name__ == "__main__":
    unittest.main()
