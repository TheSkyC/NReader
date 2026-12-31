import hashlib
import json
from pathlib import Path
import tempfile
import unittest

from scripts.build_tag_translation_contributions import build_candidate, read_current_pack, read_translations
from scripts.build_tag_translation_pack import parse_pack
from scripts.build_tag_translation_release import payload_name
from scripts.tag_catalog import TagInfo


class TagTranslationContributionsTest(unittest.TestCase):
    def setUp(self):
        self.catalog = {
            1: TagInfo(1, "manga", 10, 7),
            2: TagInfo(2, "manga", 5, 3),
            3: TagInfo(3, "sample", 5, 3),
            4: TagInfo(4, "sample", 5, 3),
            5: TagInfo(5, "name, variant", 5, 3),
        }

    def read_rows(self, rows):
        return read_translations(("tag,translation,id\n" + rows).encode(), self.catalog)

    def test_table_accepts_names_quoted_fields_and_ids(self):
        translations = self.read_rows(
            'category:manga,Manga,\ntag:sample,Sample,4\n"tag:name, variant","Name, variant"\n'
        )
        self.assertEqual(translations, {1: "Manga", 4: "Sample", 5: "Name, variant"})

    def test_invalid_rows_show_line_and_reason(self):
        cases = {
            "tag:sample,Sample,": "Ambiguous tag name",
            "tag:sample,Sample,2": "Tag ID does not match",
            "category:sample,Sample,3": "Tag type and original name are not in the catalog",
            "category:manga, ,": "Translation text length outside limits",
            "category:manga,Manga,\ncategory:manga,Comic,1": "Duplicate translation",
        }
        for rows, message in cases.items():
            with self.subTest(rows=rows), self.assertRaisesRegex(ValueError, f"CSV line [23]: {message}"):
                self.read_rows(rows)

    def test_candidate_adds_and_corrects_names_and_preserves_aliases(self):
        base = {
            "locale": "zh-Hans",
            "revision": 3,
            "entries": [
                {"id": 1, "name": "Old name", "aliases": ["Alias"]},
                {"id": 2, "name": "Keep name", "aliases": []},
                {"id": 6, "name": "Retired tag", "aliases": []},
            ],
        }
        translations = self.read_rows("category:manga,New name,\ntag:sample,Added name,4")
        pack = parse_pack(
            build_candidate(self.catalog, translations, "zh-Hans", revision=4, base=base),
            set(self.catalog),
        )
        self.assertEqual(pack["revision"], 4)
        self.assertEqual(pack["entries"], [
            {"id": 1, "name": "New name", "aliases": ["Alias"]},
            {"id": 2, "name": "Keep name", "aliases": []},
            {"id": 4, "name": "Added name", "aliases": []},
        ])
        restored = parse_pack(build_candidate(self.catalog, {}, "zh-Hans", base=base), set(self.catalog))
        self.assertEqual(restored["entries"], base["entries"][:2])
        with self.assertRaisesRegex(ValueError, "higher than base revision"):
            build_candidate(self.catalog, translations, "zh-Hans", revision=3, base=base)

    def test_new_locale_starts_at_revision_one(self):
        translations = self.read_rows("category:manga,Manga,")
        pack = parse_pack(build_candidate(self.catalog, translations, "fr"), set(self.catalog))
        self.assertEqual(pack["revision"], 1)
        self.assertEqual(pack["entries"], [{"id": 1, "name": "Manga", "aliases": []}])

    def test_unchanged_base_keeps_revision_and_correction_increments_it(self):
        base = {"locale": "zh-Hans", "revision": 3,
                "entries": [{"id": 1, "name": "Old name", "aliases": ["Alias"]}]}
        unchanged = parse_pack(build_candidate(self.catalog, {}, "zh-Hans", base=base), set(self.catalog))
        corrected = parse_pack(build_candidate(self.catalog, {1: "New name"}, "zh-Hans", base=base), set(self.catalog))
        self.assertEqual(3, unchanged["revision"])
        self.assertEqual(4, corrected["revision"])

    def test_removing_table_override_restores_source_base_and_advances_current_revision(self):
        base = {"locale": "zh-Hans", "revision": 3,
                "entries": [{"id": 1, "name": "Source name", "aliases": ["Alias"]}]}
        current = parse_pack(build_candidate(self.catalog, {1: "Community name"}, "zh-Hans", base=base),
                             set(self.catalog))
        restored = parse_pack(build_candidate(self.catalog, {}, "zh-Hans", base=base, current=current),
                              set(self.catalog))
        unchanged = parse_pack(build_candidate(self.catalog, {}, "zh-Hans", base=base, current=restored),
                               set(self.catalog))

        self.assertEqual(4, current["revision"])
        self.assertEqual(5, restored["revision"])
        self.assertEqual([{"id": 1, "name": "Source name", "aliases": ["Alias"]}], restored["entries"])
        self.assertEqual(restored, unchanged)

    def test_current_pack_uses_fixed_locale_path_and_checks_manifest_digest(self):
        pack_bytes = build_candidate(self.catalog, {1: "Manga"}, "fr")
        manifest = {
            "schemaVersion": 2,
            "source": "nreader-translations",
            "kind": "translations",
            "packs": [{
                "locale": "fr",
                "revision": 1,
                "sizeBytes": len(pack_bytes),
                "sha256": hashlib.sha256(pack_bytes).hexdigest(),
                "attribution": {
                    "copyrightHolder": "French contributors", "workTitle": "French tag translation",
                    "sourceName": "French source", "sourceUrl": "https://example.org/source",
                    "licenseId": "CC-BY-NC-SA-4.0", "licenseName": "CC BY-NC-SA 4.0",
                    "licenseUrl": "https://creativecommons.org/licenses/by-nc-sa/4.0/",
                    "changes": "Curated for testing.",
                },
            }],
        }
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary)
            (directory / "manifest.json").write_text(json.dumps(manifest), encoding="utf-8")
            payload = directory / payload_name("fr")
            payload.write_bytes(pack_bytes)
            current = read_current_pack(directory, "fr")
            self.assertEqual("fr", current["locale"])
            self.assertEqual(1, current["revision"])

            payload.write_bytes(b" " + pack_bytes[1:])
            with self.assertRaisesRegex(ValueError, "digest"):
                read_current_pack(directory, "fr")
