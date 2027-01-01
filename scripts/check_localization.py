"""Validate Android translation catalogs without an Android SDK."""

from collections import Counter
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET


RESOURCE_ROOT = Path(__file__).resolve().parents[1] / "app/src/main/res"
RESOURCE_TYPES = {"string", "string-array", "plurals"}
FORMAT = re.compile(r"%(?:(\d+)\$)?([-#+ 0,(<]*)(\d*)(?:\.(\d+))?([tT][a-zA-Z]|[a-zA-Z%])")
FORMAT_CONVERSIONS = set("bBhHsScCdoxXeEfgGaA%n")
DATE_CONVERSIONS = set("HIklMSLNpzZsQBbhAaCYyjmdeRTrDFc")
REQUIRED_QUANTITIES = {
    "ar": {"zero", "one", "two", "few", "many", "other"},
    "ru": {"one", "few", "many", "other"},
    "uk": {"one", "few", "many", "other"},
    "zh": {"other"},
    "ja": {"other"},
    "es": {"one", "other"},
    "fr": {"one", "other"},
    "it": {"one", "other"},
    "pt": {"one", "other"},
}
EXPECTED_LOCALE_FOLDERS = {
    "values-ar-rSA",
    "values-de-rDE",
    "values-es-rES",
    "values-fr-rFR",
    "values-it-rIT",
    "values-ja-rJP",
    "values-pt-rBR",
    "values-ru-rRU",
    "values-tr-rTR",
    "values-uk-rUA",
    "values-zh-rCN",
    "values-zh-rTW",
}

# Reviewed words and phrases that are correctly identical to English. Keep this
# explicit so a copied English label cannot silently pass as a translation.
SHARED_TEXT = {"API", "GitHub", "NReader", "ID %1$s", "OK"}
IDENTICAL_TEXT = {
    "de": {"Version %1$s · %2$s %3$s", "Details", "Original", "Sepia", "Information",
           "Tag", "Tags", "Downloads", "Version %s", "Tag:", "OK", "Status: %1$s", "Host", "Port", "Horizontal", "Reader"},
    "es": {"Original", "Sepia", "Error", "OK", "No", "Horizontal", "Vertical", "Host"},
    "fr": {"Source", "Version %1$s · %2$s %3$s", "50 pages", "%1$d page", "%1$d pages",
           "20 pages", "35 pages", "100 pages", "2 pages", "4 pages", "8 pages", "Image",
           "Original", "Saturation", "Page %1$d", "Notifications", "Information", "Parodies",
           "Tag", "Tags", "Options", "Version %s", "Stable", "Actions", "Page %d", "OK",
           "Horizontal", "Vertical", "Mode", "Port", "Pages"},
    "it": {"Account", "Password", "Tag", "Tag:", "OK", "No", "Host"},
    "pt": {"Original", "Tag", "Tags", "Downloads", "Tag:", "OK", "Horizontal", "Vertical",
           "Status: %1$s", "Host"},
}
VALID_QUANTITIES = {"zero", "one", "two", "few", "many", "other"}
SPOKEN_PERCENT_RESOURCES = {
    "reader_status_battery_description",
    "reader_status_battery_charging_description",
    "reader_status_progress_percent_description",
}
TEXT_ATTRIBUTES = {
    "text", "textOn", "textOff", "hint", "title", "titleCondensed", "summary",
    "summaryOn", "summaryOff", "contentDescription", "dialogTitle", "dialogMessage",
    "positiveButtonText", "negativeButtonText", "label",
    "tooltipText", "stateDescription", "accessibilityPaneTitle", "helperText",
    "placeholderText", "prefixText", "suffixText", "errorContentDescription",
    "error", "subtitle", "prompt", "navigationContentDescription",
    "collapseContentDescription",
}
RESOURCE_NAMESPACES = {"http://schemas.android.com/apk/res/android", "http://schemas.android.com/apk/res-auto"}


def text(node):
    return "".join(node.itertext())


def signature(value):
    arguments = []
    implicit_position = 0
    previous_position = 0
    for match in FORMAT.finditer(value):
        position, flags, _, _, kind = match.groups()
        if kind in {"%", "n"}:
            continue
        if "<" in flags:
            position = previous_position
        elif position is None:
            implicit_position += 1
            position = implicit_position
        previous_position = int(position)
        arguments.append((int(position), kind))
    return Counter(arguments)


def format_literals(value):
    return Counter(match[5] for match in FORMAT.finditer(value) if match[5] in {"%", "n"})


def validate_format(value, location, errors, require_positions=False):
    previous_argument = False
    argument_count = 0
    nonpositional = False
    for match in FORMAT.finditer(value):
        position, flags, width, precision, kind = match.groups()
        valid_conversion = (kind in FORMAT_CONVERSIONS or
                            (len(kind) == 2 and kind[0] in "tT" and kind[1] in DATE_CONVERSIONS))
        if not valid_conversion:
            errors.append(f"{location}: invalid formatter conversion {kind}")
        if position is not None and int(position) == 0:
            errors.append(f"{location}: formatter argument positions start at 1")
        if len(flags) != len(set(flags)):
            errors.append(f"{location}: repeated formatter flag")
        if not width and ("-" in flags or "0" in flags):
            errors.append(f"{location}: formatter padding flag requires a width")
        if kind == "d" and ("#" in flags or precision is not None):
            errors.append(f"{location}: invalid decimal integer formatter")
        if "<" in flags and (not previous_argument or kind in {"%", "n"}):
            errors.append(f"{location}: relative formatter has no previous argument")
        if kind == "n" and (flags or width or precision is not None):
            errors.append(f"{location}: newline formatter cannot have flags, width or precision")
        if kind == "%" and (set(flags) - {"-"} or precision is not None):
            errors.append(f"{location}: invalid percent formatter")
        if kind not in {"%", "n"}:
            argument_count += 1
            nonpositional |= position is None or "<" in flags
            previous_argument = True
    if require_positions and argument_count > 1 and nonpositional:
        errors.append(f"{location}: multiple formatter substitutions require explicit argument positions")
    if "%" in FORMAT.sub("", value):
        errors.append(f"{location}: malformed formatter or unescaped percent sign")


def numbers(value):
    # Allow different grouping separators and decimal digit scripts in choice labels.
    return [int(match) for match in re.findall(r"\d+", re.sub(r"(?<=\d)[.,،٬ \u00a0\u202f](?=\d{3}\b)", "", value))]


def validate_android_quotes(value, location, errors):
    quoted = False
    escaped = False
    for character in value:
        if escaped:
            escaped = False
        elif character == "\\":
            escaped = True
        elif character == '"':
            quoted = not quoted
        elif character == "'" and not quoted:
            errors.append(f"{location}: unescaped Android apostrophe")
            break


def validate_text(value, original, location, errors, language="en", require_positions=False,
                  spoken_percent=False):
    validate_android_quotes(value, location, errors)
    if not value.strip():
        errors.append(f"{location}: empty translation")
    if "\ufffd" in value:
        errors.append(f"{location}: Unicode replacement character in text")
    if (original.startswith("@") or value.startswith("@")) and value != original:
        errors.append(f"{location}: resource reference differs from English")
    if re.search(r"\\[ \t]+n", value):
        errors.append(f"{location}: malformed newline escape")
    if value.count("\\n") != original.count("\\n"):
        errors.append(f"{location}: newline escapes differ from English")
    if "\n" in value.strip() or "\r" in value.strip():
        errors.append(f"{location}: use escaped newlines inside resource text")
    if FORMAT.search(original) or re.search(r"%(?:\d+\$|<)", original):
        validate_format(value, location, errors, require_positions)
        actual_literals = format_literals(value)
        source_literals = format_literals(original)
        if spoken_percent:
            # Accessibility descriptions may spell out "percent" or use the symbol.
            actual_literals.pop("%", None)
            source_literals.pop("%", None)
        if actual_literals != source_literals:
            errors.append(f"{location}: formatter percent or newline escapes differ from English")
    if language != "en" and value.strip() == original.strip():
        shared = original in SHARED_TEXT or original in IDENTICAL_TEXT.get(language, set())
        reference = original.startswith("@string/")
        fixed_unit = re.fullmatch(r"[\d., ]+ (?:MiB|GiB)", original)
        words = re.findall(r"[A-Za-z]{2,}", FORMAT.sub("", original))
        if words and not (shared or reference or fixed_unit):
            errors.append(f"{location}: untranslated English text")


def collect(folder, errors):
    entries = {}
    for path in sorted(folder.glob("*.xml")):
        try:
            root = ET.parse(path).getroot()
        except ET.ParseError as error:
            errors.append(f"{path}: {error}")
            continue
        for node in root:
            if node.tag not in RESOURCE_TYPES:
                continue
            key = (node.tag, node.get("name"))
            if key in entries:
                errors.append(f"{path}: duplicate resource {key}")
            entries[key] = (node, path)
    return entries


def validate_interface_text(resource_root, errors):
    paths = list(resource_root.rglob("*.xml"))
    manifest = resource_root.parent / "AndroidManifest.xml"
    if manifest.is_file():
        paths.append(manifest)
    for path in sorted(paths):
        try:
            root = ET.parse(path).getroot()
        except ET.ParseError as error:
            errors.append(f"{path}: {error}")
            continue
        for style in root.findall("style"):
            for item in style.findall("item"):
                name = item.get("name", "").removeprefix("android:")
                value = text(item).strip()
                if (name in TEXT_ATTRIBUTES and not value.startswith(("@", "?"))
                        and any(character.isalpha() for character in value)):
                    errors.append(f"{path.relative_to(resource_root.parent)}:style:{name}: "
                                  "hardcoded interface text; use a string resource")
        for node in root.iter():
            for attribute, value in node.attrib.items():
                if not attribute.startswith("{"):
                    continue
                namespace, name = attribute[1:].split("}", 1)
                if namespace not in RESOURCE_NAMESPACES or name not in TEXT_ATTRIBUTES:
                    continue
                if value.startswith(("@", "?")):
                    continue
                if any(character.isalpha() for character in value):
                    errors.append(f"{path.relative_to(resource_root.parent)}:{node.tag}:{name}: "
                                  "hardcoded interface text; use a string resource")


def validate(resource_root=RESOURCE_ROOT):
    errors = []
    validate_interface_text(resource_root, errors)
    base = collect(resource_root / "values", errors)
    expected = {key: value for key, value in base.items() if value[0].get("translatable") != "false"}
    locales = [folder for folder in sorted(resource_root.iterdir())
               if folder.is_dir() and re.fullmatch(r"values-[a-z]{2,3}(?:-r[A-Z]{2})?", folder.name)]
    locale_names = {folder.name for folder in locales}
    for missing_locale in sorted(EXPECTED_LOCALE_FOLDERS - locale_names):
        errors.append(f"missing supported locale folder: {missing_locale}")
    for unexpected_locale in sorted(locale_names - EXPECTED_LOCALE_FOLDERS):
        errors.append(f"unexpected locale folder: {unexpected_locale}")
    for folder in [resource_root / "values", *locales]:
        entries = collect(folder, errors)
        language = folder.name.split("-")[1] if folder.name != "values" else "en"
        if folder.name != "values":
            for key in sorted(expected.keys() - entries.keys()):
                errors.append(f"{folder.name}: missing {key}")
            for key in sorted(entries.keys() - base.keys()):
                errors.append(f"{folder.name}: unknown {key}")
            for key in sorted(entries.keys() & (base.keys() - expected.keys())):
                errors.append(f"{folder.name}: overrides non-translatable {key}")
        for key, (node, path) in entries.items():
            if key not in expected:
                continue
            original = expected[key][0]
            location = f"{path.relative_to(resource_root)}:{key[1]}"
            if folder.name != "values":
                source_path = expected[key][1]
                if path.name != source_path.name:
                    errors.append(f"{location}: expected catalog {source_path.name} for Crowdin mapping")
                if node.get("translatable") == "false":
                    errors.append(f"{location}: translation marked non-translatable")
                if node.get("formatted", "true") != original.get("formatted", "true"):
                    errors.append(f"{location}: formatted attribute differs from English")
            if key[0] == "string":
                validate_text(text(node), text(original), location, errors, language,
                              require_positions=original.get("formatted", "true") != "false",
                              spoken_percent=key[1] in SPOKEN_PERCENT_RESOURCES)
                if signature(text(node)) != signature(text(original)):
                    errors.append(f"{location}: formatter arguments differ from English")
            elif key[0] == "string-array":
                if len(node) != len(original):
                    errors.append(f"{location}: array length differs from English")
                for index, (item, source_item) in enumerate(zip(node, original)):
                    value, source_value = text(item), text(source_item)
                    validate_text(value, source_value, f"{location}[{index}]", errors, language,
                                  require_positions=True)
                    if signature(value) != signature(source_value):
                        errors.append(f"{location}[{index}]: formatter arguments differ")
                    # Some phrases spell out the quantity (for example, the Arabic dual).
                    actual_numbers, source_numbers = numbers(value), numbers(source_value)
                    if actual_numbers and source_numbers and actual_numbers != source_numbers:
                        errors.append(f"{location}[{index}]: choice number differs from English")
            else:
                quantities = [item.get("quantity") for item in node]
                if len(quantities) != len(set(quantities)):
                    errors.append(f"{location}: duplicate plural quantities")
                if set(quantities) - VALID_QUANTITIES:
                    errors.append(f"{location}: invalid plural quantity")
                required = REQUIRED_QUANTITIES.get(language, {"one", "other"})
                if not required.issubset(quantities):
                    errors.append(f"{location}: missing quantities {sorted(required - set(quantities))}")
                source_items = {item.get("quantity"): item for item in original}
                source_other = source_items.get("other")
                if source_other is None:
                    continue
                for item in node:
                    quantity = item.get("quantity")
                    source_value = text(source_items.get(quantity, source_other))
                    validate_text(text(item), source_value, f"{location}[{quantity}]", errors, language,
                                  require_positions=True)
                    source_signature = signature(source_value)
                    actual = signature(text(item))
                    fixed_arabic = (language == "ar" and quantity in {"zero", "one", "two"}
                                    and source_signature == Counter({(1, "d"): 1}) and not actual)
                    if actual != source_signature and not fixed_arabic:
                        errors.append(f"{location}[{item.get('quantity')}]: formatter arguments differ")
    if errors:
        for error in errors:
            print(error)
        print(f"Localization validation failed: {len(errors)} issue(s).")
        return 1
    print(f"Validated English and {len(locales)} translations: {len(expected)} resources per locale.")
    return 0


if __name__ == "__main__":
    sys.exit(validate())
