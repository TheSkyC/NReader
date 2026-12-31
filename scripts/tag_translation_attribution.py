"""Validation for translation-pack attribution metadata."""

import re

from scripts.tag_catalog import MAX_MANIFEST_STRING_UNITS, decode_json, read_bounded

MAX_METADATA_BYTES = 8 * 1024
MAX_TEXT_LENGTH = 256
LICENSE_ID_PATTERN = re.compile(r"[A-Z0-9][A-Z0-9.-]{1,63}\Z")
HOST_LABEL = r"[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?"
HTTPS_URL = re.compile(
    rf"https://((?:{HOST_LABEL}\.)+[A-Za-z](?:[A-Za-z0-9-]{{0,61}}[A-Za-z0-9])?)"
    r"(?::([1-9][0-9]{0,4}))?(?:[/?#](?:[A-Za-z0-9._~!$&'()*+,;=:@/?#-]|%[0-9A-Fa-f]{2})*)?"
)
UNSAFE_TEXT = re.compile(r"[\x00-\x1f\x7f-\x9f\u061c\u200e\u200f\u2028-\u202e\u2066-\u2069\ud800-\udfff]")
ATTRIBUTION_FIELDS = {
    "copyrightHolder", "workTitle", "sourceName", "sourceUrl", "licenseId",
    "licenseName", "licenseUrl",
}


def _text(value, field):
    if (not isinstance(value, str) or not value or value != value.strip(" ")
            or UNSAFE_TEXT.search(value) or len(value.encode("utf-16-le")) // 2 > MAX_TEXT_LENGTH):
        raise ValueError(f"Invalid attribution {field}")
    return value


def _https_url(value, field):
    match = (HTTPS_URL.fullmatch(value)
             if isinstance(value, str) and len(value) < MAX_MANIFEST_STRING_UNITS else None)
    if not match or len(match[1]) > 253 or (match[2] is not None and int(match[2]) > 65535):
        raise ValueError(f"Invalid attribution {field}")
    return value


def parse_attribution(value):
    if (not isinstance(value, dict) or not ATTRIBUTION_FIELDS <= value.keys()
            or value.keys() - ATTRIBUTION_FIELDS - {"changes"}):
        raise ValueError("Invalid translation attribution fields")
    if not isinstance(value["licenseId"], str) or not LICENSE_ID_PATTERN.fullmatch(value["licenseId"]):
        raise ValueError("Invalid attribution licenseId")
    attribution = {
        "copyrightHolder": _text(value["copyrightHolder"], "copyrightHolder"),
        "workTitle": _text(value["workTitle"], "workTitle"),
        "sourceName": _text(value["sourceName"], "sourceName"),
        "sourceUrl": _https_url(value["sourceUrl"], "sourceUrl"),
        "licenseId": value["licenseId"],
        "licenseName": _text(value["licenseName"], "licenseName"),
        "licenseUrl": _https_url(value["licenseUrl"], "licenseUrl"),
    }
    if "changes" in value:
        attribution["changes"] = _text(value["changes"], "changes")
    return attribution


def read_attribution(path):
    return parse_attribution(decode_json(read_bounded(path, MAX_METADATA_BYTES),
                                         max_wire_string_units=MAX_MANIFEST_STRING_UNITS))
