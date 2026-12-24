"""Compare reviewed API policies with the official OpenAPI descriptions."""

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
RATE_LIMITS_MARKER = "**Rate limits:**"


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
    def reject_constant(value):
        raise ValueError(f"Invalid JSON constant: {value}")
    return json.loads(data.decode("utf-8"), object_pairs_hook=unique_object,
                      parse_constant=reject_constant)


def validate_policy(policy):
    if not isinstance(policy, dict) or set(policy) != {
        "schema", "policy_version", "source", "openapi_version", "rate_limit_source_version",
        "reviewed_at", "mutation_429_fallback_seconds", "operation", "detail_operation",
        "list_operation", "random_operation", "comments_operation", "archive_operation", "tag_ids_operation",
        "favorite_check_operation", "favorites_operation", "favorites_random_operation",
        "blacklist_operation", "blacklist_ids_operation", "user_profile_operation"
    }:
        raise ValueError("Unexpected policy fields")
    if type(policy["schema"]) is not int or policy["schema"] != 11:
        raise ValueError("Unsupported policy schema")
    if type(policy["mutation_429_fallback_seconds"]) is not int or not 1 <= policy["mutation_429_fallback_seconds"] <= 86400:
        raise ValueError("Invalid mutation 429 fallback")
    if type(policy["policy_version"]) is not int or not 1 <= policy["policy_version"] <= 2147483647:
        raise ValueError("Invalid policy version")
    if policy["source"] != SOURCE:
        raise ValueError("Invalid source")
    for key in ("openapi_version", "rate_limit_source_version"):
        if not isinstance(policy[key], str) or not re.fullmatch(
            r"[0-9A-Za-z.+_-]{1,80}", policy[key]
        ):
            raise ValueError("Invalid OpenAPI version")
    if not isinstance(policy["reviewed_at"], str):
        raise ValueError("Invalid review date")
    try:
        if date.fromisoformat(policy["reviewed_at"]).isoformat() != policy["reviewed_at"]:
            raise ValueError("Invalid review date")
    except ValueError as error:
        raise ValueError("Invalid review date") from error
    validate_operation(policy["operation"], "/api/v2/search")
    validate_operation(policy["detail_operation"], "/api/v2/galleries/{gallery_id}")
    validate_operation(policy["list_operation"], "/api/v2/galleries")
    validate_operation(policy["random_operation"], "/api/v2/galleries/random")
    validate_operation(policy["comments_operation"], "/api/v2/galleries/{gallery_id}/comments")
    validate_archive(policy["archive_operation"])
    validate_tag_ids(policy["tag_ids_operation"])
    for key, path in (
        ("favorite_check_operation", "/api/v2/galleries/{gallery_id}/favorite"),
        ("favorites_operation", "/api/v2/favorites"),
        ("favorites_random_operation", "/api/v2/favorites/random"),
        ("blacklist_operation", "/api/v2/blacklist"),
    ):
        validate_account_operation(policy[key], path, "user|key_owner")
    validate_account_operation(policy["blacklist_ids_operation"], "/api/v2/blacklist/ids", "user")
    validate_account_operation(policy["user_profile_operation"], "/api/v2/user", "user|key_owner")
    return policy


def validate_operation(op, path):
    if not isinstance(op, dict) or set(op) != {
        "method", "path", "scope", "window_seconds", "anonymous_limit", "authenticated_limit"
    }:
        raise ValueError("Unexpected operation fields")
    if (op["method"], op["path"], op["scope"]) != ("GET", path, "ip"):
        raise ValueError("Unsupported operation")
    for key, maximum in (("window_seconds", 86400), ("anonymous_limit", 10000),
                         ("authenticated_limit", 10000)):
        if type(op[key]) is not int or not 1 <= op[key] <= maximum:
            raise ValueError(f"Invalid {key}")


def validate_archive(op):
    if not isinstance(op, dict) or set(op) != {
        "method", "path", "format", "window_seconds", "ip_limit", "user_limit", "key_owner_limit"
    }:
        raise ValueError("Unexpected archive operation fields")
    if (op["method"], op["path"], op["format"]) != (
        "POST", "/api/v2/galleries/{gallery_id}/download", "zip|cbz"
    ):
        raise ValueError("Unsupported archive operation")
    for key, maximum in (("window_seconds", 86400), ("ip_limit", 10000),
                         ("user_limit", 10000), ("key_owner_limit", 10000)):
        if type(op[key]) is not int or not 1 <= op[key] <= maximum:
            raise ValueError(f"Invalid archive {key}")


def extract_archive(spec):
    description = spec["paths"]["/api/v2/galleries/{gallery_id}/download"]["post"]["description"]
    limits = split_rate_limits(description, "archive")
    if limits is None:
        return None
    pattern = (
        r"\s*When\s+`format=torrent`:\s*-\s*\d+/\d+min\s+per\s+IP\s*"
        r"-\s*\d+/\d+min\s+per\s+user\s*-\s*\d+/\d+min\s+per\s+API\s+key\s+owner\s*"
        r"When\s+`format=zip\|cbz\s+\(default\)`:\s*-\s*(\d+)/(\d+)min\s+per\s+IP\s*"
        r"-\s*(\d+)/(\d+)min\s+per\s+user\s*-\s*(\d+)/(\d+)min\s+per\s+API\s+key\s+owner\s*"
    )
    match = re.fullmatch(pattern, limits)
    if match is None:
        raise ValueError("Unsupported archive rate-limit description")
    ip, ip_minutes, user, user_minutes, key, key_minutes = map(int, match.groups())
    if ip_minutes != user_minutes or ip_minutes != key_minutes:
        raise ValueError("Archive scopes have different windows")
    candidate = {"method": "POST", "path": "/api/v2/galleries/{gallery_id}/download", "format": "zip|cbz",
                 "window_seconds": ip_minutes * 60, "ip_limit": ip, "user_limit": user, "key_owner_limit": key}
    validate_archive(candidate)
    return candidate


def validate_tag_ids(op):
    if not isinstance(op, dict) or set(op) != {"method", "path", "scope", "window_seconds", "limit"}:
        raise ValueError("Unexpected tag ID operation fields")
    if (op["method"], op["path"], op["scope"]) != ("GET", "/api/v2/tags/ids", "ip"):
        raise ValueError("Unsupported tag ID operation")
    for key, maximum in (("window_seconds", 86400), ("limit", 10000)):
        if type(op[key]) is not int or not 1 <= op[key] <= maximum:
            raise ValueError(f"Invalid tag ID {key}")


def validate_account_operation(op, path, scope):
    if not isinstance(op, dict) or set(op) != {"method", "path", "scope", "window_seconds", "limit"}:
        raise ValueError("Unexpected account operation fields")
    if (op["method"], op["path"], op["scope"]) != ("GET", path, scope):
        raise ValueError("Unsupported account operation")
    for key, maximum in (("window_seconds", 86400), ("limit", 10000)):
        if type(op[key]) is not int or not 1 <= op[key] <= maximum:
            raise ValueError(f"Invalid account {key}")


def split_rate_limits(description, label):
    if not isinstance(description, str):
        raise ValueError(f"Missing {label} rate limits")
    count = description.count(RATE_LIMITS_MARKER)
    if count == 0:
        return None
    if count != 1:
        raise ValueError(f"Ambiguous {label} rate limits")
    return description.split(RATE_LIMITS_MARKER, 1)[1]


def extract_account_operation(spec, path, scope):
    description = spec["paths"][path]["get"]["description"]
    limits = split_rate_limits(description, "account")
    if limits is None:
        return None
    if scope == "user|key_owner":
        match = re.fullmatch(
            r"\s*-\s*(\d+)/(\d+)min\s+per\s+user\s*"
            r"-\s*(\d+)/(\d+)min\s+per\s+API\s+key\s+owner\s*", limits
        )
        if match is None:
            raise ValueError("Unsupported account rate-limit description")
        user_limit, user_minutes, owner_limit, owner_minutes = map(int, match.groups())
        if user_minutes != owner_minutes or user_limit != owner_limit:
            raise ValueError("Account scopes have different limits")
        limit, minutes = user_limit, user_minutes
    else:
        match = re.fullmatch(r"\s*-\s*(\d+)/(\d+)min\s+per\s+user\s*", limits)
        if match is None:
            raise ValueError("Unsupported account rate-limit description")
        limit, minutes = map(int, match.groups())
    candidate = {"method": "GET", "path": path, "scope": scope,
                 "window_seconds": minutes * 60, "limit": limit}
    validate_account_operation(candidate, path, scope)
    return candidate


def extract_tag_ids(spec):
    description = spec["paths"]["/api/v2/tags/ids"]["get"]["description"]
    limits = split_rate_limits(description, "tag ID")
    if limits is None:
        return None
    match = re.fullmatch(r"\s*-\s*(\d+)/(\d+)min\s+per\s+IP\s*", limits)
    if match is None:
        raise ValueError("Unsupported tag ID rate-limit description")
    limit, minutes = map(int, match.groups())
    candidate = {"method": "GET", "path": "/api/v2/tags/ids", "scope": "ip",
                 "window_seconds": minutes * 60, "limit": limit}
    validate_tag_ids(candidate)
    return candidate


def extract_search(spec):
    return extract_operation(spec, "/api/v2/search")


def extract_operation(spec, path):
    if not isinstance(spec, dict) or not isinstance(spec.get("openapi"), str) or not re.fullmatch(
        r"3\.1\.\d+", spec["openapi"]
    ):
        raise ValueError("Missing or unsupported OpenAPI declaration")
    try:
        version = spec["info"]["version"]
        description = spec["paths"][path]["get"]["description"]
    except (KeyError, TypeError) as error:
        raise ValueError("Missing search operation or version") from error
    if not isinstance(version, str) or not re.fullmatch(r"[0-9A-Za-z.+_-]{1,80}", version):
        raise ValueError("Invalid OpenAPI version")
    label = {
        "/api/v2/search": "search",
        "/api/v2/galleries": "gallery list",
        "/api/v2/galleries/random": "random gallery",
        "/api/v2/galleries/{gallery_id}": "gallery detail",
        "/api/v2/galleries/{gallery_id}/comments": "gallery comments",
    }.get(path, "search")
    limits = split_rate_limits(description, label)
    if limits is None:
        return version, None, None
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
        "path": path,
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


def compare_spec(policy, spec):
    result = {
        "source": SOURCE,
        "reviewed_version": policy["openapi_version"],
        "reviewed_rate_limit_source_version": policy.get("rate_limit_source_version"),
        "reviewed_operation": policy["operation"],
        "reviewed_detail_operation": policy["detail_operation"],
        "reviewed_list_operation": policy["list_operation"],
        "reviewed_random_operation": policy["random_operation"],
        "reviewed_comments_operation": policy["comments_operation"],
        "reviewed_archive_operation": policy["archive_operation"],
        "reviewed_tag_ids_operation": policy["tag_ids_operation"],
        "reviewed_favorite_check_operation": policy["favorite_check_operation"],
        "reviewed_favorites_operation": policy["favorites_operation"],
        "reviewed_favorites_random_operation": policy["favorites_random_operation"],
        "reviewed_blacklist_operation": policy["blacklist_operation"],
        "reviewed_blacklist_ids_operation": policy["blacklist_ids_operation"],
        "reviewed_account_read_operations": {
            key: policy[key] for key in (
                "favorite_check_operation", "favorites_operation", "favorites_random_operation",
                "blacklist_operation", "blacklist_ids_operation", "user_profile_operation",
            )
        },
    }
    if not isinstance(spec, dict) or not isinstance(spec.get("openapi"), str) or not re.fullmatch(
        r"3\.1\.\d+", spec["openapi"]
    ):
        return dict(result, status="invalid_spec", error="Missing or unsupported OpenAPI declaration")
    try:
        version = spec["info"]["version"]
        description = spec["paths"]["/api/v2/search"]["get"]["description"]
        detail_description = spec["paths"]["/api/v2/galleries/{gallery_id}"]["get"]["description"]
        list_description = spec["paths"]["/api/v2/galleries"]["get"]["description"]
        random_description = spec["paths"]["/api/v2/galleries/random"]["get"]["description"]
        comments_description = spec["paths"]["/api/v2/galleries/{gallery_id}/comments"]["get"]["description"]
        archive_description = spec["paths"]["/api/v2/galleries/{gallery_id}/download"]["post"]["description"]
        tag_ids_description = spec["paths"]["/api/v2/tags/ids"]["get"]["description"]
        account_descriptions = {
            key: spec["paths"][path]["get"]["description"]
            for key, path in (
                ("favorite_check_operation", "/api/v2/galleries/{gallery_id}/favorite"),
                ("favorites_operation", "/api/v2/favorites"),
                ("favorites_random_operation", "/api/v2/favorites/random"),
                ("blacklist_operation", "/api/v2/blacklist"),
                ("blacklist_ids_operation", "/api/v2/blacklist/ids"),
                ("user_profile_operation", "/api/v2/user"),
            )
        }
    except (KeyError, TypeError):
        return dict(result, status="invalid_spec", error="Missing search operation or version")
    if not isinstance(version, str) or not re.fullmatch(r"[0-9A-Za-z.+_-]{1,80}", version):
        return dict(result, status="invalid_spec", error="Invalid OpenAPI version")
    if not all(isinstance(value, str) and value.strip() for value in
               (description, detail_description, list_description, random_description, comments_description,
                archive_description, tag_ids_description, *account_descriptions.values())):
        return dict(result, status="invalid_spec", error="Missing operation description")
    result.update(candidate_version=version, description=description[:8192],
                  description_truncated=len(description) > 8192,
                  detail_description=detail_description[:8192],
                  detail_description_truncated=len(detail_description) > 8192,
                  list_description=list_description[:8192],
                  list_description_truncated=len(list_description) > 8192,
                  random_description=random_description[:8192],
                  random_description_truncated=len(random_description) > 8192,
                  comments_description=comments_description[:8192],
                  comments_description_truncated=len(comments_description) > 8192,
                  archive_description=archive_description[:8192],
                  archive_description_truncated=len(archive_description) > 8192,
                  tag_ids_description=tag_ids_description[:8192],
                  tag_ids_description_truncated=len(tag_ids_description) > 8192,
                  account_descriptions={key: value[:8192] for key, value in account_descriptions.items()},
                  account_descriptions_truncated={key: len(value) > 8192
                                                  for key, value in account_descriptions.items()})
    try:
        _, operation, _ = extract_search(spec)
        _, detail, _ = extract_operation(spec, "/api/v2/galleries/{gallery_id}")
        _, listing, _ = extract_operation(spec, "/api/v2/galleries")
        _, random, _ = extract_operation(spec, "/api/v2/galleries/random")
        _, comments, _ = extract_operation(spec, "/api/v2/galleries/{gallery_id}/comments")
        archive = extract_archive(spec)
        tag_ids = extract_tag_ids(spec)
        account_operations = {}
        for key, path, scope in (
            ("favorite_check_operation", "/api/v2/galleries/{gallery_id}/favorite", "user|key_owner"),
            ("favorites_operation", "/api/v2/favorites", "user|key_owner"),
            ("favorites_random_operation", "/api/v2/favorites/random", "user|key_owner"),
            ("blacklist_operation", "/api/v2/blacklist", "user|key_owner"),
            ("blacklist_ids_operation", "/api/v2/blacklist/ids", "user"),
            ("user_profile_operation", "/api/v2/user", "user|key_owner"),
        ):
            account_operations[key] = extract_account_operation(spec, path, scope)
        candidates = (operation, detail, listing, random, comments, archive, tag_ids,
                      *account_operations.values())
        if any(candidate is None for candidate in candidates):
            if not all(candidate is None for candidate in candidates):
                raise ValueError("Rate-limit documentation is partially published")
            result.update(rate_limits_published=False, status="rates_unpublished")
            return result
        validate_policy(dict(policy, openapi_version=version, operation=operation, detail_operation=detail,
                             list_operation=listing, random_operation=random, comments_operation=comments,
                             archive_operation=archive, tag_ids_operation=tag_ids,
                             **account_operations))
    except (ValueError, TypeError, KeyError) as error:
        return dict(result, status="unrecognized_rules", error=str(error))
    result["candidate_operation"] = operation
    result["candidate_detail_operation"] = detail
    result["candidate_list_operation"] = listing
    result["candidate_random_operation"] = random
    result["candidate_comments_operation"] = comments
    result["candidate_archive_operation"] = archive
    result["candidate_tag_ids_operation"] = tag_ids
    result["candidate_account_read_operations"] = account_operations
    result["rate_limits_published"] = True
    result["status"] = ("rules_changed" if operation != policy["operation"] or detail != policy["detail_operation"]
                        or listing != policy["list_operation"] or random != policy["random_operation"]
                        or comments != policy["comments_operation"] or archive != policy["archive_operation"]
                        or tag_ids != policy["tag_ids_operation"]
                        or any(account_operations[key] != policy[key] for key in account_operations) else
                        "version_changed" if version != policy["openapi_version"] else "match")
    return result


def write_report(path, result):
    if path is not None:
        path.write_text(json.dumps(result, ensure_ascii=True, indent=2) + "\n", encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--spec", type=Path, help="read an offline OpenAPI fixture instead of fetching")
    mode.add_argument("--validate-only", action="store_true", help="validate the reviewed policy without fetching")
    parser.add_argument("--report", type=Path, help="write a structured comparison result to this path")
    args = parser.parse_args()
    try:
        policy = validate_policy(parse_json(POLICY.read_bytes(), MAX_POLICY_BYTES))
    except (OSError, ValueError, TypeError) as error:
        write_report(args.report, {"status": "invalid_policy", "error": str(error)})
        print(f"API policy check failed: {error}", file=sys.stderr)
        return 2
    if args.validate_only:
        write_report(args.report, {"status": "valid_policy"})
        print("Reviewed API policy is valid.")
        return 0
    try:
        if args.spec:
            with args.spec.open("rb") as fixture:
                data = fixture.read(MAX_SPEC_BYTES + 1)
        else:
            data = fetch_spec()
    except OSError as error:
        write_report(args.report, {"status": "fetch_error", "error": type(error).__name__})
        print(f"API policy check failed: {type(error).__name__}", file=sys.stderr)
        return 2
    try:
        spec = parse_json(data, MAX_SPEC_BYTES)
    except (ValueError, TypeError) as error:
        write_report(args.report, {"status": "invalid_spec", "error": str(error)})
        print(f"API policy check failed: {error}", file=sys.stderr)
        return 2
    result = compare_spec(policy, spec)
    write_report(args.report, result)
    if "description" in result:
        print("Upstream search operation description:")
        print(result["description"])
        if result["description_truncated"]:
            print("[Description truncated after 8192 characters]")
        sys.stdout.flush()
    if "detail_description" in result:
        print("Upstream gallery detail operation description:")
        print(result["detail_description"])
        if result["detail_description_truncated"]:
            print("[Description truncated after 8192 characters]")
    if "list_description" in result:
        print("Upstream gallery list operation description:")
        print(result["list_description"])
        if result["list_description_truncated"]:
            print("[Description truncated after 8192 characters]")
    if "random_description" in result:
        print("Upstream random gallery operation description:")
        print(result["random_description"])
        if result["random_description_truncated"]:
            print("[Description truncated after 8192 characters]")
    if "comments_description" in result:
        print("Upstream gallery comments operation description:")
        print(result["comments_description"])
        if result["comments_description_truncated"]:
            print("[Description truncated after 8192 characters]")
    if "archive_description" in result:
        print("Upstream archive download operation description:")
        print(result["archive_description"])
        if result["archive_description_truncated"]:
            print("[Description truncated after 8192 characters]")
    if "tag_ids_description" in result:
        print("Upstream tag ID operation description:")
        print(result["tag_ids_description"])
        if result["tag_ids_description_truncated"]:
            print("[Description truncated after 8192 characters]")
    for key, description in result.get("account_descriptions", {}).items():
        print(f"Upstream {key.replace('_operation', '')} operation description:")
        print(description)
        if result["account_descriptions_truncated"][key]:
            print("[Description truncated after 8192 characters]")
    if result["status"] == "rates_unpublished":
        print("\nReview required: upstream rate-limit documentation is unpublished. "
              "The packaged policy and its limits were not changed.")
        return 1
    if result["status"] in ("invalid_spec", "unrecognized_rules"):
        print(f"API policy check failed: {result['error']}", file=sys.stderr)
        return 2
    if result["status"] != "match":
        version, operation = result["candidate_version"], result["candidate_operation"]
        candidate = dict(policy, openapi_version=version, operation=operation,
                         rate_limit_source_version=version,
                         detail_operation=result["candidate_detail_operation"],
                         list_operation=result["candidate_list_operation"],
                         random_operation=result["candidate_random_operation"],
                         comments_operation=result["candidate_comments_operation"],
                         archive_operation=result["candidate_archive_operation"],
                         tag_ids_operation=result["candidate_tag_ids_operation"],
                         **result["candidate_account_read_operations"])
        before = json.dumps(policy, ensure_ascii=False, indent=2).splitlines(keepends=True)
        after = json.dumps(candidate, ensure_ascii=False, indent=2).splitlines(keepends=True)
        difference = "".join(difflib.unified_diff(before, after, fromfile="reviewed", tofile="candidate"))
        print("\nReview required; candidate is not applied:\n" + difference)
        return 1
    print("\nReviewed policy matches the upstream description and version.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
