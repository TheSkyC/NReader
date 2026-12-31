"""Stage translation packs and update the local feed manifest."""

import argparse
import hashlib
import json
import re
from pathlib import Path

from scripts.build_tag_translation_pack import (
    encode_normalized_pack, parse_pack, validate_locale, validate_revision,
)
from scripts.tag_translation_attribution import parse_attribution, read_attribution
from scripts.tag_catalog import (
    MAX_BYTES, MAX_MANIFEST_STRING_UNITS, atomic_write, check_feed_filename, decode_json, feed_filename_index,
    parse_catalog,
    read_bounded, read_verified_payload,
)

MAX_MANIFEST_BYTES = 32 * 1024
MAX_LOCALES = 128
IDENTITY = {"schemaVersion": 2, "source": "nreader-translations", "kind": "translations"}
PAYLOAD_FIELDS = {"locale", "revision", "sizeBytes", "sha256"}
DEFAULT_METADATA_DIR = Path(__file__).resolve().parents[1] / "translations" / "tags"


def parse_manifest(data: bytes, *, allow_v1=False) -> dict:
    if len(data) > MAX_MANIFEST_BYTES:
        raise ValueError("Translation manifest exceeds size limit")
    manifest = decode_json(data, max_wire_string_units=MAX_MANIFEST_STRING_UNITS)
    if (not isinstance(manifest, dict) or manifest.keys() != {*IDENTITY, "packs"}
            or type(manifest["schemaVersion"]) is not int
            or manifest["source"] != IDENTITY["source"] or manifest["kind"] != IDENTITY["kind"]):
        raise ValueError("Invalid translation manifest")
    legacy = allow_v1 and manifest["schemaVersion"] == 1
    if not legacy and manifest["schemaVersion"] != IDENTITY["schemaVersion"]:
        raise ValueError("Unsupported translation manifest version")
    expected_fields = PAYLOAD_FIELDS if legacy else {*PAYLOAD_FIELDS, "attribution"}
    rows = manifest["packs"]
    if not isinstance(rows, list) or not 1 <= len(rows) <= MAX_LOCALES:
        raise ValueError("Translation manifest locale count outside limits")

    packs = {}
    for row in rows:
        if (not isinstance(row, dict) or row.keys() != expected_fields
                or type(row["sizeBytes"]) is not int or not 1 <= row["sizeBytes"] <= MAX_BYTES
                or not isinstance(row["sha256"], str) or not re.fullmatch("[0-9a-f]{64}", row["sha256"])):
            raise ValueError("Invalid translation descriptor")
        locale = validate_locale(row["locale"])
        validate_revision(row["revision"])
        if locale in packs:
            raise ValueError("Duplicate translation manifest locale")
        if not legacy:
            row["attribution"] = parse_attribution(row["attribution"])
        packs[locale] = row
    return packs


def encode_manifest(packs):
    manifest = {**IDENTITY, "packs": [packs[key] for key in sorted(packs)]}
    data = (json.dumps(manifest, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8")
    parse_manifest(data)
    return data


def reuses_or_lowers_revision(old, new):
    return (new["revision"] < old["revision"] or (new["revision"] == old["revision"]
            and any(new[key] != old[key] for key in ("sizeBytes", "sha256"))))


def read_locale_attribution(directory, locale):
    return read_attribution(directory / f"{validate_locale(locale)}.meta.json")


def parse_release_pack(data: bytes, catalog_ids) -> dict:
    pack = parse_pack(data, catalog_ids)
    # Publish canonical builder output within the Android stream parser's bounds.
    normalized = {key: pack[key] for key in ("schemaVersion", "locale", "revision", "entries")}
    if data != encode_normalized_pack(normalized):
        raise ValueError("Release input must be the exact pack produced by the builder")
    return normalized


def payload_name(locale: str) -> str:
    return f"{validate_locale(locale)}.json"


def verify_payload(directory: Path, descriptor: dict, catalog_ids, names=None) -> dict:
    digest = descriptor["sha256"]
    payload = directory / payload_name(descriptor["locale"])
    check_feed_filename(payload, names)
    data = read_verified_payload(payload, descriptor["sizeBytes"], digest)
    pack = parse_pack(data, catalog_ids)
    if pack["locale"] != descriptor["locale"] or pack["revision"] != descriptor["revision"]:
        raise ValueError("Payload locale or revision does not match manifest")
    return pack


def prepare_release(pack_path: Path, catalog_ids, output: Path, metadata_dir: Path = DEFAULT_METADATA_DIR) -> Path:
    return prepare_releases([pack_path], catalog_ids, output, metadata_dir)


def prepare_releases(pack_paths, catalog_ids, output: Path, metadata_dir: Path = DEFAULT_METADATA_DIR) -> Path:
    candidates = {}
    for pack_path in pack_paths:
        data = read_bounded(pack_path, MAX_BYTES)
        pack = parse_release_pack(data, catalog_ids)
        locale = pack["locale"]
        if locale in candidates:
            raise ValueError(f"Duplicate candidate locale: {locale}")
        if len(candidates) >= MAX_LOCALES:
            raise ValueError("Translation manifest locale count outside limits")
        digest = hashlib.sha256(data).hexdigest()
        attribution = read_locale_attribution(metadata_dir, locale)
        descriptor = {"locale": locale, "revision": pack["revision"], "sizeBytes": len(data),
                      "sha256": digest, "attribution": attribution}
        candidates[locale] = (pack_path, descriptor)
    if not candidates:
        raise ValueError("At least one translation pack is required")

    pointer = output / "manifest.json"
    names = feed_filename_index(output)
    check_feed_filename(pointer, names)
    packs = parse_manifest(read_bounded(pointer, MAX_MANIFEST_BYTES), allow_v1=True) if pointer.exists() else {}
    prior_packs = {locale: dict(descriptor) for locale, descriptor in packs.items()}
    if len(packs.keys() | candidates.keys()) > MAX_LOCALES:
        raise ValueError("Translation manifest locale count outside limits")
    for locale, (_, descriptor) in candidates.items():
        prior = packs.get(locale)
        if prior is not None and reuses_or_lowers_revision(prior, descriptor):
            raise ValueError("A locale revision cannot be lowered or reused for different bytes")

    for retained_locale, retained in packs.items():
        replacement = candidates.get(retained_locale)
        if replacement is not None and retained == replacement[1]:
            continue
        try:
            # A superseded pack may refer to IDs removed from the new catalog.
            replaces_payload = replacement is not None and replacement[1]["revision"] != retained["revision"]
            verify_payload(output, retained, None if replaces_payload else catalog_ids, names)
        except (OSError, ValueError) as error:
            raise ValueError(f"Cannot verify retained translation payload for {retained_locale}: {error}") from error

    for locale, retained in packs.items():
        if locale in candidates:
            continue
        try:
            retained["attribution"] = read_locale_attribution(metadata_dir, locale)
        except (OSError, ValueError) as error:
            raise ValueError(f"Cannot load attribution metadata for retained translation {locale}: {error}") from error

    manifest_data = None
    packs.update({locale: descriptor for locale, (_, descriptor) in candidates.items()})
    if packs != prior_packs:
        manifest_data = encode_manifest(packs)

    output.mkdir(parents=True, exist_ok=True)
    original_payloads = {}
    for locale in candidates:
        payload = output / payload_name(locale)
        check_feed_filename(payload, names)
        original_payloads[locale] = read_bounded(payload, MAX_BYTES) if payload.exists() else None
    try:
        for pack_path, descriptor in candidates.values():
            data = read_verified_payload(pack_path, descriptor["sizeBytes"], descriptor["sha256"])
            payload = output / payload_name(descriptor["locale"])
            check_feed_filename(payload, names)
            if not payload.exists() or read_bounded(payload, MAX_BYTES) != data:
                atomic_write(payload, data)

        if manifest_data is not None:
            atomic_write(pointer, manifest_data)
    except (OSError, ValueError):
        for locale, data in original_payloads.items():
            payload = output / payload_name(locale)
            if data is None:
                if payload.exists():
                    payload.unlink()
            else:
                atomic_write(payload, data)
        raise
    for stale in output.glob("translation-*.json"):
        stale.unlink()
    return pointer


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pack", type=Path, nargs="+")
    parser.add_argument("--catalog", type=Path, default=Path(__file__).resolve().parents[1] / "data" / "tags.json")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--metadata-dir", type=Path, default=DEFAULT_METADATA_DIR,
                        help="Directory containing <locale>.meta.json attribution inputs")
    args = parser.parse_args()
    try:
        catalog = parse_catalog(read_bounded(args.catalog, MAX_BYTES))
        print(prepare_releases(args.pack, catalog, args.output, args.metadata_dir))
    except (OSError, ValueError) as error:
        parser.exit(1, f"Could not prepare translation release: {error}\n")


if __name__ == "__main__":
    main()
