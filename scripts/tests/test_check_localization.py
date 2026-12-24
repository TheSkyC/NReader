"""Regression checks for translation coverage and resource contracts."""

from contextlib import redirect_stdout
from io import StringIO
from pathlib import Path
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import check_localization as localization


class LocalizationCatalogTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name) / "res"
        self.locale = "values-fr-rFR"

    def write_catalog(self, folder, contents, filename="strings.xml"):
        target = self.root / folder / filename
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(f"<resources>{contents}</resources>", encoding="utf-8")

    def check(self, english, translated, filename="strings.xml"):
        self.write_catalog("values", english)
        self.write_catalog(self.locale, translated, filename)
        output = StringIO()
        with mock.patch.object(localization, "EXPECTED_LOCALE_FOLDERS", {self.locale}), redirect_stdout(output):
            result = localization.validate(self.root)
        return result, output.getvalue()

    def test_translated_catalog_passes(self):
        result, _ = self.check('<string name="hello">Welcome</string>',
                               '<string name="hello">Bienvenue</string>')
        self.assertEqual(0, result)

    def test_single_word_english_copy_is_rejected(self):
        result, report = self.check('<string name="hello">Welcome</string>',
                                    '<string name="hello">Welcome</string>')
        self.assertEqual(1, result)
        self.assertIn("untranslated English text", report)

    def test_english_array_choice_is_rejected(self):
        value = '<string-array name="modes"><item>Turn pages</item></string-array>'
        result, report = self.check(value, value)
        self.assertEqual(1, result)
        self.assertIn("modes[0]: untranslated English text", report)

    def test_english_plural_is_rejected(self):
        value = ('<plurals name="books"><item quantity="one">%1$d book</item>'
                 '<item quantity="other">%1$d books</item></plurals>')
        result, report = self.check(value, value)
        self.assertEqual(1, result)
        self.assertIn("books[other]: untranslated English text", report)

    def test_shared_names_symbols_and_reviewed_homographs_pass(self):
        value = ('<string name="brand">GitHub</string><string name="symbol">%1$d / %2$d</string>'
                 '<string name="limit">32 MiB</string><string name="action">Notifications</string>'
                 '<plurals name="pages"><item quantity="one">%1$d page</item>'
                 '<item quantity="other">%1$d pages</item></plurals>'
                 '<string-array name="modes"><item>Horizontal</item>'
                 '<item>@string/action</item></string-array>')
        result, report = self.check(value, value)
        self.assertEqual(0, result, report)

    def test_file_mismatch_is_rejected_before_crowdin_import(self):
        result, report = self.check('<string name="hello">Welcome</string>',
                                    '<string name="hello">Bienvenue</string>', "feature_strings.xml")
        self.assertEqual(1, result)
        self.assertIn("expected catalog strings.xml", report)

    def test_missing_and_duplicate_keys_are_rejected(self):
        self.write_catalog(self.locale, '<string name="hello">Salut</string>', "extra.xml")
        result, report = self.check('<string name="hello">Welcome</string><string name="bye">Goodbye</string>',
                                    '<string name="hello">Bienvenue</string>')
        self.assertEqual(1, result)
        self.assertIn("duplicate resource", report)
        self.assertIn("missing ('string', 'bye')", report)

    def test_translated_catalog_cannot_disable_translation(self):
        result, report = self.check('<string name="hello">Welcome</string>',
                                    '<string name="hello" translatable="false">Bienvenue</string>')
        self.assertEqual(1, result)
        self.assertIn("translation marked non-translatable", report)

    def test_reordering_format_arguments_passes_but_changing_type_fails(self):
        english = '<string name="count">%1$s: %2$d books</string>'
        result, report = self.check(english, '<string name="count">%2$d livres : %1$s</string>')
        self.assertEqual(0, result, report)
        result, report = self.check(english, '<string name="count">%2$s livres : %1$s</string>')
        self.assertEqual(1, result)
        self.assertIn("formatter arguments differ", report)

    def test_arrays_keep_shape_references_and_numeric_choices(self):
        english = ('<string name="off">Off</string><string-array name="choices">'
                   '<item>@string/off</item><item>1,000 pages</item></string-array>')
        translated = ('<string name="off">Désactivé</string><string-array name="choices">'
                      '<item>@string/off</item><item>1 000 pages</item></string-array>')
        self.assertEqual(0, self.check(english, translated)[0])
        for incorrect, message in (
                (translated.replace('@string/off', 'Désactivé'), 'resource reference differs'),
                (translated.replace('1 000', '2 000'), 'choice number differs'),
                (translated.replace('<item>1 000 pages</item>', ''), 'array length differs')):
            with self.subTest(message=message):
                result, report = self.check(english, incorrect)
                self.assertEqual(1, result)
                self.assertIn(message, report)

    def test_relative_formatter_signature_is_preserved_but_android_requires_positions(self):
        english = '<string name="pair">Name %1$s, count %2$d, repeated %2$d</string>'
        translated = '<string name="pair">Nom %1$s, nombre %2$d, répété %&lt;d</string>'
        self.assertEqual(localization.signature("%1$s %2$d %2$d"),
                         localization.signature("%1$s %2$d %<d"))
        result, report = self.check(english, translated)
        self.assertEqual(1, result)
        self.assertIn("require explicit argument positions", report)
        result, report = self.check(english, translated.replace("%&lt;d", "%2$d"))
        self.assertEqual(0, result, report)
        result, report = self.check('<string name="pair">%1$s and %1$s</string>',
                                    '<string name="pair">%&lt;s et %1$s</string>')
        self.assertEqual(1, result)
        self.assertIn("relative formatter has no previous argument", report)

    def test_multiple_implicit_arguments_follow_android_formatted_attribute(self):
        english = '<string name="pair">Name %s, count %d</string>'
        translated = '<string name="pair">Nom %s, nombre %d</string>'
        result, report = self.check(english, translated)
        self.assertEqual(1, result)
        self.assertIn("require explicit argument positions", report)
        result, report = self.check(english.replace('name="pair"', 'name="pair" formatted="false"'),
                                    translated.replace('name="pair"', 'name="pair" formatted="false"'))
        self.assertEqual(0, result, report)

    def test_invalid_source_formatter_is_rejected_even_when_translated_identically(self):
        for token in ("%1$z", "%1$tq", "%0$d", "%1$--5s", "%1$", "%<s", "%5n",
                      "%1$#d", "%1$-d", "%1$0d", "%1$.1d"):
            with self.subTest(token=token):
                token = token.replace("<", "&lt;")
                result, report = self.check(f'<string name="value">Value: {token}</string>',
                                            f'<string name="value">Valeur : {token}</string>')
                self.assertEqual(1, result, report)
                self.assertIn("formatter", report)

    def test_date_formatter_suffix_is_part_of_the_contract(self):
        english = '<string name="date">Year %1$tY, month %1$tm</string>'
        translated = '<string name="date">Mois %1$tm, année %1$tY</string>'
        self.assertEqual(0, self.check(english, translated)[0])
        result, report = self.check(english, translated.replace("%1$tY", "%1$td"))
        self.assertEqual(1, result)
        self.assertIn("formatter arguments differ", report)

    def test_formatted_percent_must_remain_escaped(self):
        english = '<string name="progress">Downloading: %1$d%%</string>'
        result, report = self.check(english, '<string name="progress">Téléchargement : %1$d%</string>')
        self.assertEqual(1, result)
        self.assertIn("unescaped percent sign", report)
        result, report = self.check(english, '<string name="progress">Téléchargement : %1$d%%</string>')
        self.assertEqual(0, result, report)

    def test_formatted_percent_cannot_be_silently_dropped_or_duplicated(self):
        english = '<string name="progress">Downloading: %1$d%%</string>'
        for value in ("%1$d", "%1$d%%%%"):
            with self.subTest(value=value):
                result, report = self.check(english, f'<string name="progress">Téléchargement : {value}</string>')
                self.assertEqual(1, result)
                self.assertIn("formatter percent or newline escapes differ", report)

    def test_spoken_percentage_can_use_a_symbol_instead_of_words(self):
        english = '<string name="reader_status_battery_description">Battery %1$d percent</string>'
        translated = '<string name="reader_status_battery_description">Batterie %1$d %%</string>'
        result, report = self.check(english, translated)
        self.assertEqual(0, result, report)

    def test_array_and_plural_substitutions_require_explicit_positions(self):
        for template in (
                '<string-array name="count"><item>{}</item></string-array>',
                '<plurals name="count"><item quantity="one">{0}</item><item quantity="other">{0}</item></plurals>'):
            with self.subTest(template=template):
                result, report = self.check(template.format("Read %1$d of %2$d"),
                                            template.format("Lecture : %d sur %d"))
                self.assertEqual(1, result)
                self.assertIn("require explicit argument positions", report)

    def test_plural_categories_are_required_and_validated(self):
        english = ('<plurals name="books"><item quantity="one">%1$d book</item>'
                   '<item quantity="other">%1$d books</item></plurals>')
        translated = ('<plurals name="books"><item quantity="one">%1$d livre</item>'
                      '<item quantity="other">%1$d livres</item></plurals>')
        for incorrect, message in (
                (translated.replace('quantity="one"', 'quantity="single"'), 'invalid plural quantity'),
                (translated.replace('quantity="one"', 'quantity="other"'), 'duplicate plural quantities'),
                (translated.replace('<item quantity="other">%1$d livres</item>', ''), 'missing quantities')):
            with self.subTest(message=message):
                result, report = self.check(english, incorrect)
                self.assertEqual(1, result)
                self.assertIn(message, report)

    def test_arabic_fixed_quantities_only_omit_the_count_argument(self):
        self.locale = "values-ar-rSA"
        english = ('<plurals name="pages"><item quantity="one">%1$d page</item>'
                   '<item quantity="other">%1$d pages</item></plurals>')
        translated = ('<plurals name="pages"><item quantity="zero">لا صفحات</item>'
                      '<item quantity="one">صفحة واحدة</item><item quantity="two">صفحتان</item>'
                      '<item quantity="few">%1$d صفحات</item><item quantity="many">%1$d صفحة</item>'
                      '<item quantity="other">%1$d صفحة</item></plurals>')
        result, report = self.check(english, translated)
        self.assertEqual(0, result, report)
        result, report = self.check(english.replace('%1$d', '%1$d %2$s'), translated)
        self.assertEqual(1, result)
        self.assertIn("pages[one]: formatter arguments differ", report)

    def test_newlines_must_be_escaped_and_preserved(self):
        english = '<string name="message">First\\nSecond</string>'
        for value, message in (("Premier\nDeuxième", "use escaped newlines"),
                               ("Premier\\ nDeuxième", "malformed newline escape"),
                               ("Premier Deuxième", "newline escapes differ")):
            with self.subTest(value=value):
                result, report = self.check(english, f'<string name="message">{value}</string>')
                self.assertEqual(1, result)
                self.assertIn(message, report)

    def test_formatted_attribute_cannot_be_disabled_in_translation(self):
        result, report = self.check('<string name="count">%1$d books</string>',
                                    '<string name="count" formatted="false">%1$d livres</string>')
        self.assertEqual(1, result)
        self.assertIn("formatted attribute differs", report)

    def test_explicit_default_formatting_is_equivalent_to_omitted_attribute(self):
        result, report = self.check('<string name="count" formatted="true">%1$d books</string>',
                                    '<string name="count">%1$d livres</string>')
        self.assertEqual(0, result, report)

    def test_string_reference_cannot_be_redirected_or_replaced_with_english(self):
        english = '<string name="hello">Welcome</string><string name="alias">@string/hello</string>'
        translated = '<string name="hello">Bienvenue</string><string name="alias">@string/hello</string>'
        self.assertEqual(0, self.check(english, translated)[0])
        for value in ("@string/different", "Welcome"):
            with self.subTest(value=value):
                result, report = self.check(english, translated.replace("@string/hello", value))
                self.assertEqual(1, result)
                self.assertIn("alias: resource reference differs", report)

    def test_translation_cannot_silently_introduce_a_resource_reference(self):
        result, report = self.check('<string name="hello">Welcome</string>',
                                    '<string name="hello">@string/unrelated</string>')
        self.assertEqual(1, result)
        self.assertIn("hello: resource reference differs", report)

    def test_unicode_replacement_character_is_rejected(self):
        result, report = self.check('<string name="hello">Welcome</string>',
                                    '<string name="hello">Bienven\ufffde</string>')
        self.assertEqual(1, result)
        self.assertIn("Unicode replacement character", report)

    def write_interface(self, filename, contents):
        target = self.root / filename
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(contents, encoding="utf-8")

    def test_layout_and_preference_labels_must_use_resources(self):
        for filename, element, attribute, value in (
                ("layout/example.xml", "TextView", "text", "Welcome"),
                ("layout/example.xml", "ImageView", "contentDescription", "Next page"),
                ("layout/example.xml", "EditText", "hint", "搜索"),
                ("xml/preferences.xml", "Preference", "summary", "Choose a language"),
                ("menu/actions.xml", "item", "title", "Save")):
            with self.subTest(attribute=attribute):
                self.write_interface(filename, f'<{element} xmlns:android="http://schemas.android.com/apk/res/android" '
                                     f'android:{attribute}="{value}"/>')
                result, report = self.check('<string name="hello">Welcome</string>',
                                            '<string name="hello">Bienvenue</string>')
                self.assertEqual(1, result)
                self.assertIn(f"{element}:{attribute}: hardcoded interface text", report)
                (self.root / filename).unlink()

    def test_resources_theme_attributes_previews_and_symbols_are_allowed(self):
        self.write_interface("layout/example.xml", '<TextView xmlns:android="http://schemas.android.com/apk/res/android" '
                             'xmlns:tools="http://schemas.android.com/tools" android:text="@string/hello" '
                             'android:hint="?attr/hint" tools:text="Preview" android:contentDescription="123 / 456"/>')
        result, report = self.check('<string name="hello">Welcome</string>',
                                    '<string name="hello">Bienvenue</string>')
        self.assertEqual(0, result, report)

    def test_app_namespace_labels_must_use_resources(self):
        self.write_interface("xml/preferences.xml", '<Preference xmlns:app="http://schemas.android.com/apk/res-auto" '
                             'app:title="Language"/>')
        result, report = self.check('<string name="hello">Welcome</string>',
                                    '<string name="hello">Bienvenue</string>')
        self.assertEqual(1, result)
        self.assertIn("Preference:title: hardcoded interface text", report)

    def test_accessibility_and_input_assistance_text_must_use_resources(self):
        for attribute in ("tooltipText", "stateDescription", "accessibilityPaneTitle",
                          "helperText", "placeholderText", "prefixText", "suffixText",
                          "errorContentDescription", "error", "subtitle", "prompt",
                          "navigationContentDescription", "collapseContentDescription"):
            with self.subTest(attribute=attribute):
                self.write_interface("layout/input.xml", '<View xmlns:app="http://schemas.android.com/apk/res-auto" '
                                     f'app:{attribute}="Choose a page"/>')
                result, report = self.check('<string name="hello">Welcome</string>',
                                            '<string name="hello">Bienvenue</string>')
                self.assertEqual(1, result)
                self.assertIn(f"View:{attribute}: hardcoded interface text", report)

    def test_shared_brand_or_action_text_still_uses_resources_in_layouts(self):
        for value in ("NReader", "OK"):
            with self.subTest(value=value):
                self.write_interface("layout/example.xml", '<TextView xmlns:android="http://schemas.android.com/apk/res/android" '
                                     f'android:text="{value}"/>')
                result, report = self.check('<string name="hello">Welcome</string>',
                                            '<string name="hello">Bienvenue</string>')
                self.assertEqual(1, result)
                self.assertIn("TextView:text: hardcoded interface text", report)

    def test_manifest_component_labels_must_use_resources(self):
        target = self.root.parent / "AndroidManifest.xml"
        target.write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android">'
                          '<application android:label="Reader"/></manifest>', encoding="utf-8")
        result, report = self.check('<string name="hello">Welcome</string>',
                                    '<string name="hello">Bienvenue</string>')
        self.assertEqual(1, result)
        self.assertIn("application:label: hardcoded interface text", report)

    def test_apostrophes_require_android_escaping_even_with_xml_entities(self):
        for translated in ("L'application", "L&apos;application"):
            with self.subTest(translated=translated):
                result, report = self.check('<string name="hello">The app</string>',
                                            f'<string name="hello">{translated}</string>')
                self.assertEqual(1, result)
                self.assertIn("unescaped Android apostrophe", report)

    def test_escaped_quoted_and_typographic_apostrophes_are_allowed(self):
        for translated in ("L\\'application", '"L\'application"', "L’application"):
            with self.subTest(translated=translated):
                result, report = self.check('<string name="hello">The app</string>',
                                            f'<string name="hello">{translated}</string>')
                self.assertEqual(0, result, report)

    def test_escaped_quotes_do_not_start_an_android_quoted_section(self):
        result, report = self.check('<string name="hello">The app</string>',
                                    '<string name="hello">\\"L\'application\\"</string>')
        self.assertEqual(1, result)
        self.assertIn("unescaped Android apostrophe", report)

    def test_styles_and_qualified_styles_must_localize_text(self):
        for folder in ("values", "values-night"):
            with self.subTest(folder=folder):
                self.write_interface(f"{folder}/styles.xml", '<resources><style name="Example">'
                                     '<item name="android:text">Welcome</item>'
                                     '<item name="title">Options</item>'
                                     '</style></resources>')
                result, report = self.check('<string name="hello">Welcome</string>',
                                            '<string name="hello">Bienvenue</string>')
                self.assertEqual(1, result)
                self.assertIn("style:text: hardcoded interface text", report)
                self.assertIn("style:title: hardcoded interface text", report)

    def test_style_resource_references_and_non_text_items_are_allowed(self):
        self.write_interface("values/styles.xml", '<resources><style name="Example">'
                             '<item name="android:text">@string/hello</item>'
                             '<item name="android:fontFamily">sans-serif</item>'
                             '<item name="android:textStyle">bold</item>'
                             '<item name="title">?attr/title</item>'
                             '</style></resources>')
        result, report = self.check('<string name="hello">Welcome</string>',
                                    '<string name="hello">Bienvenue</string>')
        self.assertEqual(0, result, report)


if __name__ == "__main__":
    unittest.main()
