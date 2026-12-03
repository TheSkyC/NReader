import unittest

from scripts.build_tag_translation_contributions import build_candidate, read_translations
from scripts.build_tag_translation_pack import parse_pack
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
