"""Update signed feed pointers using the publisher key from the environment."""

import argparse
import base64
import json
import os
from pathlib import Path

from cryptography.hazmat.primitives import serialization

from scripts import build_tag_catalog, build_tag_translation_release, sign_tag_feed
from scripts.tag_catalog import atomic_write, read_bounded, read_verified_payload

PUBLIC_KEY = (
    "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE8H2GwUYavL11UtqDdVk7iYNTP"
    "cespbX4UisBe+ezvxIP8LsRJlKXrrGOufcNx3c8lzkJYmRvKNCHhpq2rjPZlQ=="
)


def prepare(directory, kind, key, public_key):
    manifest = sign_tag_feed._read(directory / "manifest.json", sign_tag_feed.MANIFEST_LIMITS[kind])
    parser = (build_tag_catalog.parse_manifest if kind == "catalog"
              else build_tag_translation_release.parse_manifest)
    current = parser(manifest)
    pointer = directory / "manifest.json"
    previous_pointer = directory / "manifest-v2.json"
    unchanged = False
    if previous_pointer.exists():
        previous_bytes = sign_tag_feed.verify_manifest(
            public_key, kind, sign_tag_feed._read(previous_pointer, sign_tag_feed.ENVELOPE_LIMIT))
        previous = (build_tag_translation_release.parse_manifest(previous_bytes, allow_v1=True)
                    if kind == "translation" else parser(previous_bytes))
        if kind == "catalog":
            if (current["revision"] < previous["revision"] or
                    (current["revision"] == previous["revision"] and current != previous)):
                raise ValueError("Catalog revision cannot be lowered or reused")
        else:
            for locale, old in previous.items():
                new = current.get(locale)
                if (new is None or new["revision"] < old["revision"] or
                    (new["revision"] == old["revision"] and
                     (new["sizeBytes"], new["sha256"]) != (old["sizeBytes"], old["sha256"]))):
                    raise ValueError("Translation revision cannot be removed, lowered, or reused")
        if manifest == previous_bytes:
            envelope = sign_tag_feed._read(previous_pointer, sign_tag_feed.ENVELOPE_LIMIT)
            unchanged = True
        else:
            envelope = sign_tag_feed.sign_manifest(key, kind, manifest)
    else:
        envelope = sign_tag_feed.sign_manifest(key, kind, manifest)
    if sign_tag_feed.verify_manifest(public_key, kind, envelope) != manifest:
        raise ValueError("Signed manifest mismatch")
    return pointer, envelope, not unchanged


def stage(directory, kind, public_key):
    pointer = directory / "manifest.json"
    envelope = read_bounded(pointer, sign_tag_feed.ENVELOPE_LIMIT)
    try:
        decoded = sign_tag_feed.verify_manifest(public_key, kind, envelope)
    except ValueError:
        previous_pointer = directory / "manifest-v2.json"
        envelope = read_bounded(previous_pointer, sign_tag_feed.ENVELOPE_LIMIT)
        decoded = sign_tag_feed.verify_manifest(public_key, kind, envelope)

    parser = (build_tag_catalog.parse_manifest if kind == "catalog"
              else build_tag_translation_release.parse_manifest)
    manifest = (build_tag_translation_release.parse_manifest(decoded, allow_v1=True)
                if kind == "translation" else parser(decoded))
    if kind == "catalog":
        descriptor = manifest
        target = directory / build_tag_catalog.payload_name()
        source = target if target.exists() else directory / f"catalog-{descriptor['sha256']}.json"
        payload = read_verified_payload(source, descriptor["sizeBytes"], descriptor["sha256"])
        if source != target:
            atomic_write(target, payload)
    else:
        for locale, descriptor in manifest.items():
            target = directory / build_tag_translation_release.payload_name(locale)
            source = target if target.exists() else directory / f"translation-{descriptor['sha256']}.json"
            payload = read_verified_payload(source, descriptor["sizeBytes"], descriptor["sha256"])
            if source != target:
                atomic_write(target, payload)

    atomic_write(directory / "manifest-v2.json", envelope)
    atomic_write(pointer, decoded)


def publish(catalog, translations, private_key_pem):
    key = sign_tag_feed._key(private_key_pem, True)
    public_bytes = key.public_key().public_bytes(
        serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
    if public_bytes != base64.b64decode(PUBLIC_KEY):
        raise ValueError("Signing key does not match the app public key")
    public_key = key.public_key()
    outputs = [prepare(catalog, "catalog", key, public_key),
               prepare(translations, "translation", key, public_key)]
    for path, envelope, _ in outputs:
        atomic_write(path, envelope)
    for directory in (catalog, translations):
        for stale in directory.glob("catalog-*.json"):
            stale.unlink()
        for stale in directory.glob("translation-*.json"):
            stale.unlink()
        previous = directory / "manifest-v2.json"
        if previous.exists():
            previous.unlink()
    return sum(changed for _, _, changed in outputs)


def stage_public_feeds(catalog, translations):
    public_key = serialization.load_der_public_key(base64.b64decode(PUBLIC_KEY))
    stage(catalog, "catalog", public_key)
    stage(translations, "translation", public_key)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--catalog-feed", type=Path, required=True)
    parser.add_argument("--translation-feed", type=Path, required=True)
    parser.add_argument("--stage", action="store_true", help="Prepare published signed feeds for rebuilding")
    args = parser.parse_args()
    try:
        if args.stage:
            stage_public_feeds(args.catalog_feed, args.translation_feed)
            print("Signed tag feeds staged")
            return
        secret = os.environ.pop("NREADER_FEED_SIGNING_KEY", "").encode("utf-8")
        if not secret:
            raise ValueError("Missing NREADER_FEED_SIGNING_KEY")
        changed = publish(args.catalog_feed, args.translation_feed, secret)
    except (OSError, ValueError, TypeError) as error:
        parser.exit(1, f"Could not sign tag feeds: {error}\n")
    print(f"Signed pointers updated: {changed}")


if __name__ == "__main__":
    main()
