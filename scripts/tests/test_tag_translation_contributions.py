import hashlib
import json
from pathlib import Path
import tempfile
import unittest

from scripts.build_tag_translation_contributions import (
    build_candidate, read_aliases, read_current_pack, read_translations, translation_csv, validate_alias_tables,
)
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
        return read_translations(("id,type,original,translation\n" + rows).encode(), self.catalog)

    def test_table_accepts_names_quoted_fields_and_ids(self):
        translations = self.read_rows(
            '1,category,manga,Manga\n4,tag,sample,Sample\n5,tag,"name, variant","Name, variant"\n'
        )
        self.assertEqual(translations, {1: "Manga", 4: "Sample", 5: "Name, variant"})
        self.assertEqual(translations, read_translations(translation_csv(self.catalog, translations), self.catalog))

    def test_invalid_rows_show_line_and_reason(self):
        cases = {
            ",tag,sample,Sample": "Expected a positive decimal tag ID",
            "99,tag,sample,Sample": "Tag ID 99 is not in the catalog",
            "2,tag,sample,Sample": "Type or original name does not match",
            "3,category,sample,Sample": "Type or original name does not match",
            "1,category,manga, ": "Translation text length outside limits",
            "1,category,manga,Manga\n1,category,manga,Comic": "Duplicate translation",
            "1,category,manga": "Expected 4 columns",
        }
        for rows, message in cases.items():
            with self.subTest(rows=rows), self.assertRaisesRegex(ValueError, f"CSV line [23]: {message}"):
                self.read_rows(rows)

    def test_candidate_uses_only_table_entries(self):
        current = {
            "locale": "zh-Hans",
            "revision": 3,
            "entries": [
                {"id": 1, "name": "Old name", "aliases": ["Alias"]},
                {"id": 2, "name": "Keep name", "aliases": []},
                {"id": 6, "name": "Retired tag", "aliases": []},
            ],
        }
        translations = self.read_rows("1,category,manga,New name\n4,tag,sample,Added name")
        aliases = read_aliases(b"id,alias\n1,Alias\n", translations)
        pack = parse_pack(
            build_candidate(self.catalog, translations, "zh-Hans", aliases=aliases, current=current),
            set(self.catalog),
        )
        self.assertEqual(pack["revision"], 4)
        self.assertEqual(pack["entries"], [
            {"id": 1, "name": "New name", "aliases": ["Alias"]},
            {"id": 4, "name": "Added name", "aliases": []},
        ])
        with self.assertRaisesRegex(ValueError, "higher than current revision"):
            build_candidate(self.catalog, translations, "zh-Hans", revision=3, current=current)

    def test_new_locale_starts_at_revision_one(self):
        translations = self.read_rows("1,category,manga,Manga")
        pack = parse_pack(build_candidate(self.catalog, translations, "fr"), set(self.catalog))
        self.assertEqual(pack["revision"], 1)
        self.assertEqual(pack["entries"], [{"id": 1, "name": "Manga", "aliases": []}])

    def test_unchanged_content_keeps_bytes_and_alias_change_advances_revision(self):
        names = {1: "Manga"}
        original = build_candidate(self.catalog, names, "zh-Hans", revision=3, aliases={1: ["Alias"]})
        current = parse_pack(original, self.catalog)
        unchanged = build_candidate(self.catalog, names, "zh-Hans", aliases={1: ["Alias"]}, current=current)
        corrected = build_candidate(self.catalog, names, "zh-Hans", aliases={1: ["New alias"]}, current=current)
        self.assertEqual(original, unchanged)
        self.assertEqual(4, parse_pack(corrected, self.catalog)["revision"])

    def test_aliases_require_translations_and_keep_source_order(self):
        names = {1: "Manga"}
        self.assertEqual({1: ["Second", "First"]}, read_aliases(b"id,alias\n1,Second\n1,First\n", names))
        with self.assertRaisesRegex(ValueError, "CSV line 2: Alias for tag ID 2 has no translation"):
            read_aliases(b"id,alias\n2,Alias\n", names)
        with self.assertRaisesRegex(ValueError, "CSV line 3: Duplicate normalized alias"):
            read_aliases(b"id,alias\n1,Alias\n1,alias\n", names)

    def test_alias_files_must_match_locale_table_names(self):
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary)
            aliases = directory / "aliases"
            aliases.mkdir()
            (aliases / "ZH-HANS.csv").touch()
            with self.assertRaisesRegex(ValueError, "no matching locale table: ZH-HANS.csv"):
                validate_alias_tables(directory, [directory / "zh-Hans.csv"])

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
