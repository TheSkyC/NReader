"""Verify local staged tag feed files without modifying them."""

import argparse
import base64
import json
from pathlib import Path

from cryptography.hazmat.primitives import serialization

from scripts import build_tag_catalog as catalog_release
from scripts import build_tag_translation_release as translation_release
from scripts import publish_signed_tag_feeds, sign_tag_feed
from scripts.tag_catalog import MAX_BYTES, feed_filename_index, parse_catalog, read_bounded


def require_filename(directory: Path, names: dict[str, set[str]], name: str) -> Path:
    if name not in names.get(name.casefold(), ()):
        raise ValueError(f"Missing file with exact name: {directory / name}")
    return directory / name


def manifest_data(data: bytes, kind: str, require_signed: bool, public_key) -> bytes:
    try:
        envelope = json.loads(data)
    except (UnicodeDecodeError, json.JSONDecodeError):
        envelope = None
    is_signed = (isinstance(envelope, dict) and envelope.get("schemaVersion") == 2
                 and "manifest" in envelope and "signature" in envelope)
    if require_signed or is_signed:
        return sign_tag_feed.verify_manifest(public_key, kind, data)
    return data


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    catalog = parser.add_mutually_exclusive_group(required=True)
    catalog.add_argument("--catalog-feed", type=Path, help="Staged catalog feed directory")
    catalog.add_argument("--catalog", type=Path, help="Canonical catalog snapshot for translation verification")
    parser.add_argument("--translation-feed", type=Path, help="Staged translation feed directory")
    parser.add_argument("--signed", action="store_true", help="Require and verify signed public manifests")
    args = parser.parse_args(argv)
    if args.catalog is not None and args.translation_feed is None:
        parser.error("--catalog requires --translation-feed")

    verified = []
    try:
        if args.catalog_feed is not None:
            names = feed_filename_index(args.catalog_feed)
            pointer = require_filename(args.catalog_feed, names, "manifest.json")
            data = read_bounded(pointer, sign_tag_feed.ENVELOPE_LIMIT if args.signed else catalog_release.MAX_MANIFEST_BYTES)
            public_key = serialization.load_der_public_key(
                base64.b64decode(publish_signed_tag_feeds.PUBLIC_KEY))
            data = manifest_data(data, "catalog", args.signed, public_key)
            manifest = catalog_release.parse_manifest(data)
            require_filename(args.catalog_feed, names, catalog_release.payload_name())
            tags = catalog_release.read_payload(args.catalog_feed, manifest, names)
            verified.append(f"Catalog revision {manifest['revision']}: {len(tags)} tags")
        else:
            tags = parse_catalog(read_bounded(args.catalog, MAX_BYTES))

        if args.translation_feed is not None:
            names = feed_filename_index(args.translation_feed)
            pointer = require_filename(args.translation_feed, names, "manifest.json")
            data = read_bounded(pointer, sign_tag_feed.ENVELOPE_LIMIT if args.signed
                                else translation_release.MAX_MANIFEST_BYTES)
            public_key = serialization.load_der_public_key(
                base64.b64decode(publish_signed_tag_feeds.PUBLIC_KEY))
            data = manifest_data(data, "translation", args.signed, public_key)
            packs = translation_release.parse_manifest(data)
            for locale, descriptor in sorted(packs.items()):
                try:
                    require_filename(args.translation_feed, names, translation_release.payload_name(locale))
                    translation_release.verify_payload(args.translation_feed, descriptor, tags, names)
                except (OSError, ValueError) as error:
                    raise ValueError(f"Cannot verify translation payload for {locale}: {error}") from error
                verified.append(f"Translation {locale}: revision {descriptor['revision']}")
    except (OSError, ValueError) as error:
        parser.exit(1, f"Tag feed verification failed: {error}\n")
    print("\n".join(verified))


if __name__ == "__main__":
    main()
