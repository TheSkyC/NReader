import io
import json
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from unittest.mock import patch

from scripts import maintain_tag_translations as maintenance
from scripts.build_tag_translation_contributions import encode_csv, translation_csv
from scripts.tag_catalog import TAG_TYPES, parse_catalog


class MaintainTagTranslationsTest(unittest.TestCase):
    def setUp(self):
        rows = [[kind, f"name-{kind}", 1, kind] for _, kind in TAG_TYPES]
        rows.extend([[8, "=formula", 1, 3], [9, "added", 1, 3], [10, "removable", 1, 3]])
        self.catalog_data = json.dumps(rows).encode()
        self.catalog = parse_catalog(self.catalog_data, minimum_rows=len(TAG_TYPES))
        self.names = {3: "Current", 8: "+Current", 10: "Remove me"}
        self.aliases = {3: ["Search synonym"]}

    def proposal(self, *rows):
        return encode_csv(maintenance.PROPOSAL_HEADER, rows)

    def test_export_filters_by_name_or_alias_and_escapes_spreadsheet_values(self):
        def exported(**kwargs):
            options = {"ids": set(), "type_name": None, "query": None, "untranslated": False}
            return list(maintenance.export_rows("ja", self.catalog, self.names, self.aliases, **(options | kwargs)))

        self.assertEqual([3], [row[1] for row in exported(query="SYNONYM")])
        self.assertEqual([9], [row[1] for row in exported(ids={8, 9}, type_name="tag", untranslated=True)])
        self.assertEqual([("ja", 8, "tag", "\\=formula", "\\+Current", "", "")], exported(ids={8}))
        for text in ("\\literal", "=formula", "+Current", "-Current", "@name", "  =formula", "plain"):
            self.assertEqual(text, maintenance.read_sheet_text(maintenance.sheet_text(text)))
        with self.assertRaisesRegex(ValueError, "Tag ID 99 is not in the catalog"):
            exported(ids={99})

    def test_review_adds_updates_and_only_deletes_explicitly(self):
        proposal = self.proposal(
            ("ja", 3, "tag", "name-3", "Current", "", ""),
            ("ja", 8, "tag", "\\=formula", "\\+Current", "set", "\\-Updated"),
            ("ja", 9, "tag", "added", "", "", " New "),
            ("ja", 10, "tag", "removable", "Remove me", "delete", ""),
        )
        changes = maintenance.review(proposal, "ja", self.catalog, self.names, self.aliases)
        self.assertEqual(["update", "add", "delete"], [change.action for change in changes])
        self.assertEqual({3: "Current", 8: "-Updated", 9: "New"}, maintenance.apply_changes(self.names, changes))
        self.assertEqual("Remove me", self.names[10])

    def test_review_rejects_conflicts_wrong_locale_and_implicit_alias_loss(self):
        row = ("ja", 3, "tag", "name-3", "Current", "", "Revised")
        cases = [
            (("ja", 3, "tag", "name-3", "Stale", "", "Revised"), "has changed"),
            (("zh-Hans", *row[1:]), "Expected proposal locale ja"),
            (("ja", 3, "tag", "old-name", "Current", "", "Revised"), "does not match catalog"),
            (("ja", 3, "tag", "name-3", "Current", "delete", ""), "has search aliases"),
            (("ja", 10, "tag", "removable", "Remove me", "delete", "Filled"), "empty replacement"),
        ]
        for bad, reason in cases:
            with self.subTest(bad=bad), self.assertRaisesRegex(ValueError, reason):
                maintenance.review(self.proposal(bad), "ja", self.catalog, self.names, self.aliases)
        with self.assertRaisesRegex(ValueError, "Duplicate proposal"):
            maintenance.review(self.proposal(row, row), "ja", self.catalog, self.names, self.aliases)

    def test_cli_previews_then_applies_only_valid_changes(self):
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary)
            catalog_path = directory / "catalog.json"
            catalog_path.write_bytes(self.catalog_data)
            table_path = directory / "ja.csv"
            initial = translation_csv(self.catalog, self.names)
            table_path.write_bytes(initial)
            alias_path = directory / "aliases" / "ja.csv"
            alias_path.parent.mkdir()
            initial_aliases = b"id,alias\n3,Search synonym\n"
            alias_path.write_bytes(initial_aliases)
            path = directory / "proposal.csv"
            flags = ["--catalog", str(catalog_path), "--tables", str(directory)]
            review = [*flags, "review", "ja", str(path)]
            export = [*flags, "export", "ja", str(path), "--id", "3"]
            valid = ("ja", 3, "tag", "name-3", "Current", "", "Revised")
            stale = ("ja", 10, "tag", "removable", "Stale", "", "Replacement")

            with patch.object(maintenance, "parse_catalog",
                              side_effect=lambda data: parse_catalog(data, minimum_rows=len(TAG_TYPES))):
                with redirect_stdout(io.StringIO()):
                    maintenance.main(export)
                self.assertEqual(self.proposal(("ja", 3, "tag", "name-3", "Current", "", "")), path.read_bytes())
                with redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                    maintenance.main(export)

                path.write_bytes(self.proposal(valid, stale))
                with redirect_stderr(io.StringIO()) as error, self.assertRaises(SystemExit):
                    maintenance.main([*review, "--apply"])
                self.assertIn("has changed", error.getvalue())
                self.assertEqual(initial, table_path.read_bytes())

                path.write_bytes(self.proposal(valid))
                with redirect_stdout(io.StringIO()) as output:
                    maintenance.main(review)
                self.assertIn("Preview only", output.getvalue())
                self.assertEqual(initial, table_path.read_bytes())
                with redirect_stdout(io.StringIO()):
                    maintenance.main([*review, "--apply"])
                self.assertEqual(translation_csv(self.catalog, self.names | {3: "Revised"}), table_path.read_bytes())
                self.assertEqual(initial_aliases, alias_path.read_bytes())
