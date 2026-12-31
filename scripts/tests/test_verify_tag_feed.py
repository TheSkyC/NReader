import hashlib
import io
import json
import os
import shutil
import tempfile
import unittest
import base64
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from unittest.mock import patch

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec

from scripts import (build_tag_catalog, build_tag_translation_pack, build_tag_translation_release,
                     publish_signed_tag_feeds, sign_tag_feed, verify_tag_feed)
from scripts.build_tag_translation_pack import encode_pack
from scripts.tag_catalog import MIN_ROWS, TYPE_IDS


class VerifyTagFeedTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        types = sorted(TYPE_IDS)
        cls.catalog_data = json.dumps([
            [index + 1, "Canonical", 100, types[index % len(types)]] for index in range(MIN_ROWS)
        ]).encode("utf-8")

    def setUp(self):
        workspace = tempfile.TemporaryDirectory()
        self.addCleanup(workspace.cleanup)
        self.root = Path(workspace.name)
        self.catalog = self.root / "canonical.json"
        self.catalog.write_bytes(self.catalog_data)
        self.catalog_feed = self.root / "catalog"
        self.translation_feed = self.root / "translations"
        self.metadata_dir = self.root / "metadata"
        self.metadata_dir.mkdir()

    def prepare_translation(self, candidate, catalog_ids, output):
        pack = json.loads(candidate.read_bytes())
        locale = pack["locale"]
        attribution = {
            "copyrightHolder": f"{locale} contributors", "workTitle": f"{locale} translation",
            "sourceName": f"{locale} source", "sourceUrl": "https://example.org/source",
            "licenseId": "CC-BY-NC-SA-4.0", "licenseName": "CC BY-NC-SA 4.0",
            "licenseUrl": "https://creativecommons.org/licenses/by-nc-sa/4.0/",
            "changes": "Curated for testing.",
        }
        metadata_path = self.metadata_dir / f"{locale}.meta.json"
        encoded = json.dumps(attribution)
        if not metadata_path.exists() or metadata_path.read_text(encoding="utf-8") != encoded:
            metadata_path.write_text(encoded, encoding="utf-8")
        return build_tag_translation_release.prepare_release(candidate, catalog_ids, output, self.metadata_dir)

    def publish_translation(self, locale, revision, tag_id=1):
        data = encode_pack([{"id": tag_id, "name": "Translation"}], locale, revision, {1, tag_id})
        candidate = self.root / "pack.json"
        candidate.write_bytes(data)
        self.prepare_translation(candidate, {1, tag_id}, self.translation_feed)

    def failed_verification(self, error, *args):
        stdout, stderr = io.StringIO(), io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr), self.assertRaises(SystemExit) as failure:
            verify_tag_feed.main(args)
        self.assertEqual(1, failure.exception.code)
        self.assertRegex(stderr.getvalue(), error)
        self.assertEqual("", stdout.getvalue())

    def test_copied_feeds_can_be_verified_without_writing_files(self):
        build_tag_catalog.prepare_release(self.catalog, 7, self.catalog_feed)
        self.publish_translation("ja", 3)
        self.publish_translation("zh-Hans", 1)
        stage = self.root / "staged"
        catalog_feed = stage / "catalog"
        translation_feed = stage / "translations"
        shutil.copytree(self.catalog_feed, catalog_feed)
        shutil.copytree(self.translation_feed, translation_feed)
        before = self.capture_files(stage)

        stdout = io.StringIO()
        with redirect_stdout(stdout):
            verify_tag_feed.main([
                "--catalog-feed", str(catalog_feed), "--translation-feed", str(translation_feed),
            ])
        self.assertEqual([
            f"Catalog revision 7: {MIN_ROWS} tags",
            "Translation ja: revision 3",
            "Translation zh-Hans: revision 1",
        ], stdout.getvalue().splitlines())
        self.assertEqual(before, self.capture_files(stage))

    def test_signed_public_feeds_verify_and_reject_invalid_signature(self):
        build_tag_catalog.prepare_release(self.catalog, 7, self.catalog_feed)
        self.publish_translation("ja", 3)
        key = ec.generate_private_key(ec.SECP256R1())
        public_der = key.public_key().public_bytes(
            serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
        private_pem = key.private_bytes(
            serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption())
        with patch.object(publish_signed_tag_feeds, "PUBLIC_KEY", base64.b64encode(public_der).decode()):
            publish_signed_tag_feeds.publish(self.catalog_feed, self.translation_feed, private_pem)
            with redirect_stdout(io.StringIO()) as stdout:
                verify_tag_feed.main([
                    "--signed", "--catalog-feed", str(self.catalog_feed),
                    "--translation-feed", str(self.translation_feed),
                ])
            self.assertIn("Catalog revision 7", stdout.getvalue())

            pointer = self.catalog_feed / "manifest.json"
            envelope = json.loads(pointer.read_bytes())
            envelope["signature"] = base64.b64encode(b"x" * 64).decode()
            pointer.write_text(json.dumps(envelope), encoding="utf-8")
            self.failed_verification("Invalid manifest signature", "--signed", "--catalog-feed", str(self.catalog_feed))

    def test_unsupported_unicode_runtime_rejects_translation_but_not_catalog_verification(self):
        build_tag_catalog.prepare_release(self.catalog, 7, self.catalog_feed)
        self.publish_translation("ja", 3)
        before = self.capture_files(self.root)
        candidate = self.root / "pack.json"
        with patch.object(build_tag_translation_pack.unicodedata, "unidata_version", "15.0.0"):
            with redirect_stdout(io.StringIO()) as stdout:
                verify_tag_feed.main(["--catalog-feed", str(self.catalog_feed)])
            self.assertIn("Catalog revision 7", stdout.getvalue())
            self.failed_verification("CPython 3.14 with Unicode 16.0",
                                     "--catalog-feed", str(self.catalog_feed),
                                     "--translation-feed", str(self.translation_feed))
            with self.assertRaisesRegex(ValueError, "CPython 3.14 with Unicode 16.0"):
                self.prepare_translation(candidate, {1}, self.translation_feed)
        self.assertEqual(before, self.capture_files(self.root))

    def test_legacy_unicode_collision_preserves_existing_development_feed(self):
        build_tag_catalog.prepare_release(self.catalog, 7, self.catalog_feed)
        legacy = ('{"schemaVersion":2,"locale":"ja","revision":1,"entries":'
                  '[{"id":1,"name":"name","aliases":["\u1c89","\u1c8a"]}]}\n').encode("utf-8")
        digest = hashlib.sha256(legacy).hexdigest()
        self.translation_feed.mkdir()
        (self.translation_feed / "ja.json").write_bytes(legacy)
        attribution = {
            "copyrightHolder": "ja contributors", "workTitle": "ja translation", "sourceName": "ja source",
            "sourceUrl": "https://example.org/source", "licenseId": "CC-BY-NC-SA-4.0",
            "licenseName": "CC BY-NC-SA 4.0", "licenseUrl": "https://creativecommons.org/licenses/by-nc-sa/4.0/",
            "changes": "Curated for testing.",
        }
        (self.metadata_dir / "ja.meta.json").write_text(json.dumps(attribution), encoding="utf-8")
        manifest = {"schemaVersion": 2, "source": "nreader-translations", "kind": "translations",
                    "packs": [{"locale": "ja", "revision": 1, "sizeBytes": len(legacy), "sha256": digest,
                               "attribution": attribution}]}
        (self.translation_feed / "manifest.json").write_text(json.dumps(manifest), encoding="utf-8")
        candidate = self.root / "candidate.json"
        candidate.write_bytes(encode_pack([{"id": 1, "name": "name", "aliases": ["\u1c89"]}], "ja", 2, {1}))
        before = self.capture_files(self.root)
        self.failed_verification("Duplicate normalized translation alias", "--catalog-feed", str(self.catalog_feed),
                                 "--translation-feed", str(self.translation_feed))
        with self.assertRaisesRegex(ValueError, "Duplicate normalized translation alias"):
            self.prepare_translation(candidate, {1}, self.translation_feed)
        self.assertEqual(before, self.capture_files(self.root))

        fresh_feed = self.root / "corrected-development-feed"
        self.prepare_translation(candidate, {1}, fresh_feed)
        with redirect_stdout(io.StringIO()):
            verify_tag_feed.main(["--catalog-feed", str(self.catalog_feed), "--translation-feed", str(fresh_feed)])

    def test_version_one_development_feed_is_rejected_without_mutation(self):
        build_tag_catalog.prepare_release(self.catalog, 7, self.catalog_feed)
        self.publish_translation("ja", 1)
        pointer = self.translation_feed / "manifest.json"
        manifest = json.loads(pointer.read_bytes())
        descriptor = manifest["packs"][0]
        old_payload = self.translation_feed / build_tag_translation_release.payload_name(descriptor["locale"])
        legacy = old_payload.read_bytes().replace(b'"schemaVersion":2', b'"schemaVersion":1')
        digest = hashlib.sha256(legacy).hexdigest()
        descriptor.update(sizeBytes=len(legacy), sha256=digest)
        old_payload.write_bytes(legacy)
        pointer.write_text(json.dumps(manifest), encoding="utf-8")
        candidate = self.root / "candidate.json"
        candidate.write_bytes(encode_pack([{"id": 1, "name": "new"}], "ja", 2, {1}))
        before = self.capture_files(self.root)
        self.failed_verification("Invalid translation pack envelope", "--catalog-feed", str(self.catalog_feed),
                                 "--translation-feed", str(self.translation_feed))
        with self.assertRaisesRegex(ValueError, "Invalid translation pack envelope"):
            self.prepare_translation(candidate, {1}, self.translation_feed)
        self.assertEqual(before, self.capture_files(self.root))

    def test_translation_release_and_verifier_scan_each_feed_directory_once(self):
        build_tag_catalog.prepare_release(self.catalog, 7, self.catalog_feed)
        for locale in ("ja", "de", "fr"):
            self.publish_translation(locale, 1)
        candidate = self.root / "new-pack.json"
        candidate.write_bytes(encode_pack([{"id": 1, "name": "New"}], "ja", 2, {1}))
        original_iterdir = Path.iterdir
        scans = []

        def record_scan(path):
            if path in (self.catalog_feed, self.translation_feed):
                scans.append(path)
            return original_iterdir(path)

        with patch.object(Path, "iterdir", record_scan):
            self.prepare_translation(candidate, {1}, self.translation_feed)
            self.assertEqual([self.translation_feed], scans)
            scans.clear()
            with redirect_stdout(io.StringIO()):
                verify_tag_feed.main([
                    "--catalog-feed", str(self.catalog_feed), "--translation-feed", str(self.translation_feed),
                ])
            self.assertEqual([self.catalog_feed, self.translation_feed], scans)

    @staticmethod
    def capture_files(directory):
        return {(relative.as_posix().casefold() if os.name == "nt" else relative):
                (path.read_bytes(), path.stat().st_mtime_ns)
                for path in directory.rglob("*") if path.is_file()
                for relative in (path.relative_to(directory),)}

    def test_catalog_rejects_missing_truncated_or_corrupt_payload(self):
        build_tag_catalog.prepare_release(self.catalog, 7, self.catalog_feed)
        payload = self.catalog_feed / "catalog.json"
        args = ("--catalog-feed", str(self.catalog_feed))
        payload.unlink()
        self.failed_verification("catalog[.]json", *args)
        self.assertFalse(payload.exists())

        for damaged in (self.catalog_data[:-1], self.catalog_data.replace(b"Canonical", b"Different", 1)):
            with self.subTest(len=len(damaged)):
                payload.write_bytes(damaged)
                self.failed_verification("Payload size or digest does not match manifest", *args)
                self.assertEqual(damaged, payload.read_bytes())

    def test_verifier_rejects_translation_exceeding_android_wire_limit(self):
        build_tag_catalog.prepare_release(self.catalog, 7, self.catalog_feed)
        self.publish_translation("ja", 3)
        pointer = self.translation_feed / "manifest.json"
        manifest = json.loads(pointer.read_bytes())
        payload = ('{"schemaVersion":2,"locale":"ja","revision":3,"entries":'
                   '[{"id":1,"name":"x' + ' ' * 3072 + '"}]}').encode()
        digest = hashlib.sha256(payload).hexdigest()
        descriptor = manifest["packs"][0]
        descriptor.update(sizeBytes=len(payload), sha256=digest)
        (self.translation_feed / "ja.json").write_bytes(payload)
        pointer.write_text(json.dumps(manifest), encoding="utf-8")
        before = self.capture_files(self.root)

        self.failed_verification("JSON string exceeds limit", "--catalog-feed", str(self.catalog_feed),
                                 "--translation-feed", str(self.translation_feed))
        self.assertEqual(before, self.capture_files(self.root))

    def test_feed_filenames_must_match_exactly(self):
        build_tag_catalog.prepare_release(self.catalog, 7, self.catalog_feed)
        self.publish_translation("ja", 3)
        args = ("--catalog-feed", str(self.catalog_feed), "--translation-feed", str(self.translation_feed))
        paths = (
            self.catalog_feed / "manifest.json",
            self.catalog_feed / "catalog.json",
            self.translation_feed / "manifest.json",
            self.translation_feed / "ja.json",
        )
        for path in paths:
            with self.subTest(path=path):
                intermediate = path.with_suffix(".renaming")
                wrong_case = path.with_name(path.name.upper())
                path.rename(intermediate)
                intermediate.rename(wrong_case)
                self.failed_verification("Missing file with exact name: .*" + path.name, *args)
                wrong_case.rename(intermediate)
                intermediate.rename(path)

    def test_publishers_reject_wrong_case_existing_files_without_changing_release(self):
        build_tag_catalog.prepare_release(self.catalog, 7, self.catalog_feed)
        self.publish_translation("ja", 3)
        catalog_pointer = self.catalog_feed / "manifest.json"
        translation_pointer = self.translation_feed / "manifest.json"
        candidate = self.root / "pack.json"
        paths = (
            catalog_pointer,
            self.catalog_feed / "catalog.json",
            translation_pointer,
            self.translation_feed / "ja.json",
        )
        for path in paths:
            with self.subTest(path=path):
                intermediate = path.with_suffix(".renaming")
                wrong_case = path.with_name(path.name.upper())
                path.rename(intermediate)
                intermediate.rename(wrong_case)
                before = self.capture_files(self.root)
                with self.assertRaisesRegex(ValueError, "Conflicting filename casing"):
                    if path.parent == self.catalog_feed:
                        build_tag_catalog.prepare_release(self.catalog, 7, self.catalog_feed)
                    else:
                        self.prepare_translation(candidate, {1}, self.translation_feed)
                self.assertEqual(before, self.capture_files(self.root))
                wrong_case.rename(intermediate)
                intermediate.rename(path)

    def test_publishers_reject_wrong_case_new_payload_before_switching_manifest(self):
        if os.name == "nt":
            self.skipTest("Windows cannot retain two filenames that differ only by case")
        build_tag_catalog.prepare_release(self.catalog, 7, self.catalog_feed)
        self.publish_translation("ja", 3)
        catalog_pointer = self.catalog_feed / "manifest.json"
        translation_pointer = self.translation_feed / "manifest.json"
        catalog_before = catalog_pointer.read_bytes()
        translation_before = translation_pointer.read_bytes()

        updated_catalog = self.catalog_data
        self.catalog.write_bytes(updated_catalog)
        catalog_name = build_tag_catalog.payload_name()
        (self.catalog_feed / catalog_name.upper()).write_bytes(updated_catalog)
        with self.assertRaisesRegex(ValueError, "Conflicting filename casing"):
            build_tag_catalog.prepare_release(self.catalog, 8, self.catalog_feed)
        self.assertEqual(catalog_before, catalog_pointer.read_bytes())

        candidate = self.root / "new-pack.json"
        data = (self.translation_feed / "ja.json").read_bytes()
        candidate.write_bytes(data)
        translation_name = build_tag_translation_release.payload_name("ja")
        (self.translation_feed / translation_name.upper()).write_bytes(data)
        with self.assertRaisesRegex(ValueError, "Conflicting filename casing"):
            self.prepare_translation(candidate, {1}, self.translation_feed)
        self.assertEqual(translation_before, translation_pointer.read_bytes())

    def test_publishers_reject_wrong_case_previous_payload_before_new_release(self):
        build_tag_catalog.prepare_release(self.catalog, 7, self.catalog_feed)
        self.publish_translation("ja", 3)
        catalog_pointer = self.catalog_feed / "manifest.json"
        translation_pointer = self.translation_feed / "manifest.json"
        catalog_before = catalog_pointer.read_bytes()
        translation_before = translation_pointer.read_bytes()
        for feed, name in ((self.catalog_feed, "catalog.json"),
                           (self.translation_feed, "ja.json")):
            path = feed / name
            intermediate = path.with_suffix(".renaming")
            path.rename(intermediate)
            intermediate.rename(path.with_name(path.name.upper()))

        self.catalog.write_bytes(self.catalog_data + b"\n")
        with self.assertRaisesRegex(ValueError, "Conflicting filename casing"):
            build_tag_catalog.prepare_release(self.catalog, 8, self.catalog_feed)
        self.assertEqual(catalog_before, catalog_pointer.read_bytes())

        candidate = self.root / "new-pack.json"
        candidate.write_bytes(encode_pack([{"id": 1, "name": "New translation"}], "ja", 4, {1}))
        with self.assertRaisesRegex(ValueError, "Conflicting filename casing"):
            self.prepare_translation(candidate, {1}, self.translation_feed)
        self.assertEqual(translation_before, translation_pointer.read_bytes())

    def test_client_manifest_limit_counts_the_opening_quote_and_escape_spelling(self):
        build_tag_catalog.prepare_release(self.catalog, 7, self.catalog_feed)
        self.publish_translation("ja", 3)
        args = ("--catalog-feed", str(self.catalog_feed), "--translation-feed", str(self.translation_feed))
        for feed in (self.catalog_feed, self.translation_feed):
            with self.subTest(feed=feed):
                pointer = feed / "manifest.json"
                original = pointer.read_bytes()
                manifest = json.loads(original)
                digest = manifest.get("packs", [manifest])[0]["sha256"]
                escaped_digest = "".join(f"\\u{ord(char):04x}" for char in digest)
                pointer.write_bytes(original.replace(digest.encode("ascii"), escaped_digest.encode("ascii")))
                self.failed_verification("JSON string exceeds limit", *args)
                pointer.write_bytes(original)

    def test_digest_does_not_make_an_invalid_catalog_valid(self):
        malformed = b"[]"
        digest = hashlib.sha256(malformed).hexdigest()
        self.catalog_feed.mkdir()
        (self.catalog_feed / "catalog.json").write_bytes(malformed)
        manifest = dict(build_tag_catalog.IDENTITY, revision=1, sizeBytes=len(malformed), sha256=digest)
        (self.catalog_feed / "manifest.json").write_text(json.dumps(manifest), encoding="utf-8")
        self.failed_verification("Catalog row count outside limits", "--catalog-feed", str(self.catalog_feed))

    def test_translation_must_match_the_descriptor_and_target_catalog(self):
        self.publish_translation("ja", 3, MIN_ROWS + 1)
        args = ("--catalog", str(self.catalog), "--translation-feed", str(self.translation_feed))
        self.failed_verification("translation payload for ja: .*unknown tag ID", *args)

        self.catalog.write_bytes(self.catalog_data[:-1] + f', [{MIN_ROWS + 1}, "Known", 100, 1]]'.encode("ascii"))
        pointer = self.translation_feed / "manifest.json"
        manifest = json.loads(pointer.read_bytes())
        manifest["packs"][0]["revision"] = 4
        pointer.write_text(json.dumps(manifest), encoding="utf-8")
        self.failed_verification("Payload locale or revision does not match manifest", *args)

        manifest["packs"][0]["revision"] = 3
        pointer.write_text(json.dumps(manifest), encoding="utf-8")
        stdout = io.StringIO()
        with redirect_stdout(stdout):
            verify_tag_feed.main(args)
        self.assertEqual("Translation ja: revision 3\n", stdout.getvalue())


if __name__ == "__main__":
    unittest.main()
