"""Compare the reviewed search policy with the official OpenAPI description."""

import argparse
from datetime import date
import difflib
import json
from pathlib import Path
import re
import sys
from urllib.error import HTTPError
from urllib.request import HTTPRedirectHandler, Request, build_opener


SOURCE = "https://nhentai.net/api/v2/openapi.json"
POLICY = Path(__file__).resolve().parents[1] / "app/src/main/assets/api-rate-policy.json"
MAX_SPEC_BYTES = 4 * 1024 * 1024
MAX_POLICY_BYTES = 8192


def unique_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError(f"Duplicate JSON key: {key}")
        result[key] = value
    return result


def parse_json(data, limit):
    if len(data) > limit:
        raise ValueError("JSON exceeds size limit")
    return json.loads(data.decode("utf-8"), object_pairs_hook=unique_object)


def validate_policy(policy):
    if not isinstance(policy, dict) or set(policy) != {
        "schema", "policy_version", "source", "openapi_version", "reviewed_at", "operation"
    }:
        raise ValueError("Unexpected policy fields")
    if type(policy["schema"]) is not int or policy["schema"] != 1:
        raise ValueError("Unsupported policy schema")
    if type(policy["policy_version"]) is not int or not 1 <= policy["policy_version"] <= 2147483647:
        raise ValueError("Invalid policy version")
    if policy["source"] != SOURCE:
        raise ValueError("Invalid source")
    if not isinstance(policy["openapi_version"], str) or not re.fullmatch(
        r"[0-9A-Za-z.+_-]{1,80}", policy["openapi_version"]
    ):
        raise ValueError("Invalid OpenAPI version")
    if not isinstance(policy["reviewed_at"], str):
        raise ValueError("Invalid review date")
    try:
        if date.fromisoformat(policy["reviewed_at"]).isoformat() != policy["reviewed_at"]:
            raise ValueError("Invalid review date")
    except ValueError as error:
        raise ValueError("Invalid review date") from error
    op = policy["operation"]
    if not isinstance(op, dict) or set(op) != {
        "method", "path", "scope", "window_seconds", "anonymous_limit", "authenticated_limit"
    }:
        raise ValueError("Unexpected operation fields")
    if (op["method"], op["path"], op["scope"]) != ("GET", "/api/v2/search", "ip"):
        raise ValueError("Unsupported operation")
    for key, maximum in (("window_seconds", 86400), ("anonymous_limit", 10000),
                         ("authenticated_limit", 10000)):
        if type(op[key]) is not int or not 1 <= op[key] <= maximum:
            raise ValueError(f"Invalid {key}")
    return policy


def extract_search(spec):
    if not isinstance(spec, dict) or not isinstance(spec.get("openapi"), str) or not re.fullmatch(
        r"3\.1\.\d+", spec["openapi"]
    ):
        raise ValueError("Missing or unsupported OpenAPI declaration")
    try:
        version = spec["info"]["version"]
        description = spec["paths"]["/api/v2/search"]["get"]["description"]
    except (KeyError, TypeError) as error:
        raise ValueError("Missing search operation or version") from error
    if not isinstance(version, str) or not re.fullmatch(r"[0-9A-Za-z.+_-]{1,80}", version):
        raise ValueError("Invalid OpenAPI version")
    if not isinstance(description, str) or description.count("**Rate limits:**") != 1:
        raise ValueError("Missing or ambiguous search rate limits")
    limits = description.split("**Rate limits:**", 1)[1]
    pattern = (
        r"\s*When\s+`auth=anon`:\s*-\s*(\d+)/(\d+)min\s+per\s+IP\s*"
        r"When\s+`auth=user\|key`:\s*-\s*(\d+)/(\d+)min\s+per\s+IP\s*"
    )
    match = re.fullmatch(pattern, limits)
    if match is None:
        raise ValueError("Unsupported search rate-limit description")
    anonymous, anon_minutes, authenticated, auth_minutes = map(int, match.groups())
    if anon_minutes != auth_minutes:
        raise ValueError("Search variants have different windows")
    candidate = {
        "method": "GET",
        "path": "/api/v2/search",
        "scope": "ip",
        "window_seconds": anon_minutes * 60,
        "anonymous_limit": anonymous,
        "authenticated_limit": authenticated,
    }
    return version, candidate, limits.strip()


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, msg, headers, newurl):
        raise HTTPError(request.full_url, code, "Redirects are not allowed", headers, fp)


def fetch_spec():
    request = Request(SOURCE, headers={"User-Agent": "NReader/api-policy-check"})
    with build_opener(NoRedirect()).open(request, timeout=30) as response:
        return response.read(MAX_SPEC_BYTES + 1)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--spec", type=Path, help="read an offline OpenAPI fixture instead of fetching")
    mode.add_argument("--validate-only", action="store_true", help="validate the reviewed policy without fetching")
    args = parser.parse_args()
    try:
        policy = validate_policy(parse_json(POLICY.read_bytes(), MAX_POLICY_BYTES))
        if args.validate_only:
            print("Reviewed API policy is valid.")
            return 0
        if args.spec:
            with args.spec.open("rb") as fixture:
                data = fixture.read(MAX_SPEC_BYTES + 1)
        else:
            data = fetch_spec()
        spec = parse_json(data, MAX_SPEC_BYTES)
        try:
            raw_description = spec["paths"]["/api/v2/search"]["get"]["description"]
        except (KeyError, TypeError):
            raw_description = None
        if isinstance(raw_description, str):
            print("Upstream search operation description:")
            print(raw_description[:8192])
            if len(raw_description) > 8192:
                print("[Description truncated after 8192 characters]")
            sys.stdout.flush()
        version, operation, _ = extract_search(spec)
        candidate = dict(policy, openapi_version=version, operation=operation)
        validate_policy(candidate)
        before = json.dumps(policy, ensure_ascii=False, indent=2).splitlines(keepends=True)
        after = json.dumps(candidate, ensure_ascii=False, indent=2).splitlines(keepends=True)
        difference = "".join(difflib.unified_diff(before, after, fromfile="reviewed", tofile="candidate"))
        if difference:
            print("\nReview required; candidate is not applied:\n" + difference)
            return 1
        print("\nReviewed policy matches the upstream description and version.")
        return 0
    except (OSError, ValueError, TypeError, json.JSONDecodeError) as error:
        print(f"API policy check failed: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
