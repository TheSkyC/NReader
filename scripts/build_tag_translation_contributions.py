"""Validate community tag translation tables or build an installable candidate."""

import argparse
import csv
import io
from pathlib import Path

from scripts import build_tag_translation_release
from scripts.build_tag_translation_pack import (
    MAX_ALIASES, encode_pack, parse_pack, search_key, validate_locale, validate_text,
)
from scripts.tag_translation_attribution import read_attribution
from scripts.tag_catalog import (
    MAX_BYTES, TAG_TYPES, atomic_write, check_feed_filename, parse_catalog, read_bounded, read_verified_payload,
)


ROOT = Path(__file__).resolve().parents[1]
TABLES = ROOT / "translations" / "tags"
TRANSLATION_HEADER = ("id", "type", "original", "translation")
ALIAS_HEADER = ("id", "alias")
TYPE_NAMES = {type_id: name for name, type_id in TAG_TYPES}


def csv_rows(data, header):
    rows = csv.reader(io.StringIO(data.decode("utf-8-sig"), newline=""), strict=True)
    try:
        if next(rows, None) != list(header):
            raise ValueError(f"CSV line 1: Expected header {','.join(header)}")
        for row in rows:
            if not row:
                continue
            if len(row) != len(header):
                raise ValueError(f"CSV line {rows.line_num}: Expected {len(header)} columns")
            yield rows.line_num, row
    except csv.Error as error:
        raise ValueError(f"CSV line {max(1, rows.line_num)}: {error}") from error


def encode_csv(header, rows):
    output = io.StringIO(newline="")
    writer = csv.writer(output, lineterminator="\n")
    writer.writerow(header)
    writer.writerows(rows)
    data = output.getvalue().encode("utf-8")
    if len(data) > MAX_BYTES:
        raise ValueError("CSV exceeds size limit")
    return data


def parse_id(value):
    if (not 1 <= len(value) <= 10 or value[0] == "0"
            or not value.isascii() or not value.isdecimal()):
        raise ValueError("Expected a positive decimal tag ID")
    return int(value)


def match_tag(catalog, id_text, type_name, original):
    tag_id = parse_id(id_text)
    tag = catalog.get(tag_id)
    if tag is None:
        raise ValueError(f"Tag ID {tag_id} is not in the catalog")
    if type_name != TYPE_NAMES[tag.category] or original != tag.title:
        raise ValueError(f"Type or original name does not match catalog tag ID {tag_id}")
    return tag_id


def read_translations(data, catalog):
    translations = {}
    for line, (id_text, type_name, original, translation) in csv_rows(data, TRANSLATION_HEADER):
        try:
            tag_id = match_tag(catalog, id_text, type_name, original)
            if tag_id in translations:
                raise ValueError(f"Duplicate translation for tag ID {tag_id}")
            translations[tag_id] = validate_text(translation)
        except ValueError as error:
            raise ValueError(f"CSV line {line}: {error}") from error
    return translations


def read_aliases(data, translations):
    aliases = {}
    for line, (id_text, text) in csv_rows(data, ALIAS_HEADER):
        try:
            tag_id = parse_id(id_text)
            if tag_id not in translations:
                raise ValueError(f"Alias for tag ID {tag_id} has no translation")
            alias = validate_text(text)
            values = aliases.setdefault(tag_id, [])
            if len(values) >= MAX_ALIASES:
                raise ValueError(f"Too many aliases for tag ID {tag_id}")
            if any(search_key(existing) == search_key(alias) for existing in values):
                raise ValueError(f"Duplicate normalized alias for tag ID {tag_id}")
            values.append(alias)
        except ValueError as error:
            raise ValueError(f"CSV line {line}: {error}") from error
    return aliases


def translation_csv(catalog, translations):
    return encode_csv(TRANSLATION_HEADER, (
        (tag_id, TYPE_NAMES[catalog[tag_id].category], catalog[tag_id].title, translations[tag_id])
        for tag_id in sorted(translations)
    ))


def alias_path(table):
    return table.parent / "aliases" / table.name


def validate_alias_tables(table_dir, tables):
    directory = table_dir / "aliases"
    check_feed_filename(directory)
    if directory.exists():
        expected = {table.name for table in tables}
        unexpected = sorted(path.name for path in directory.iterdir() if path.suffix.lower() == ".csv"
                            and path.name not in expected)
        if unexpected:
            raise ValueError(f"Alias table has no matching locale table: {unexpected[0]}")


def build_candidate(catalog, translations, locale, revision=None, aliases=None, current=None):
    aliases = {} if aliases is None else aliases
    if aliases.keys() - translations.keys():
        raise ValueError("Aliases require a translation")
    entries = {tag_id: {"id": tag_id, "name": name, "aliases": aliases.get(tag_id, [])}
               for tag_id, name in translations.items()}

    if current is not None and current["locale"] != locale:
        raise ValueError("Current pack locale does not match the table")
    if revision is not None:
        prior_revision = current["revision"] if current is not None else 0
        if revision <= prior_revision:
            raise ValueError(f"Revision must be higher than current revision {prior_revision}")
    elif current is not None:
        current_entries = {entry["id"]: entry for entry in current["entries"]}
        revision = current["revision"] + (entries != current_entries)
    else:
        revision = 1
    return encode_pack(list(entries.values()), locale, revision, set(catalog))


def read_current_manifest(directory):
    manifest_path = directory / "manifest.json"
    if not manifest_path.is_file():
        return {}
    return build_tag_translation_release.parse_manifest(
        read_bounded(manifest_path, build_tag_translation_release.MAX_MANIFEST_BYTES), allow_v1=True)


def read_current_pack(directory, locale, packs=None):
    if packs is None:
        packs = read_current_manifest(directory)
    descriptor = packs.get(locale)
    if descriptor is None:
        return None
    payload_path = directory / build_tag_translation_release.payload_name(locale)
    data = read_verified_payload(payload_path, descriptor["sizeBytes"], descriptor["sha256"])
    return parse_pack(data, None)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("table", nargs="?", type=Path, help="Locale CSV to validate or build")
    parser.add_argument("--catalog", type=Path, default=ROOT / "data" / "tags.json")
    parser.add_argument("--metadata-dir", type=Path, default=TABLES,
                        help="Directory containing <locale>.meta.json attribution inputs")
    parser.add_argument("--revision", type=int, help="Explicit next revision for the locale")
    parser.add_argument("--current-feed", type=Path, help="Staged current translation feed")
    outputs = parser.add_mutually_exclusive_group()
    outputs.add_argument("--output", type=Path, help="Candidate pack path for one locale")
    outputs.add_argument("--output-dir", type=Path, help="Build candidates for all locale tables")
    args = parser.parse_args(argv)
    if (args.output is not None and args.table is None) or (args.revision is not None and args.output is None):
        parser.error("Building one pack requires a table and --output; --revision is optional")
    if args.output_dir is not None and args.table is not None:
        parser.error("--output-dir builds all locale tables; do not pass a table")

    try:
        if args.output_dir and args.output_dir.exists() and any(args.output_dir.iterdir()):
            raise ValueError("Candidate output directory must be empty")
        catalog = parse_catalog(read_bounded(args.catalog, MAX_BYTES))
        tables = [args.table] if args.table is not None else sorted(TABLES.glob("*.csv"))
        if not tables:
            raise ValueError("No translation tables found")
        current_packs = read_current_manifest(args.current_feed) if args.current_feed else {}
        if args.table is None:
            validate_alias_tables(TABLES, tables)
            missing = sorted(current_packs.keys() - {table.stem for table in tables})
            if missing:
                raise ValueError(f"Missing source table for published locale: {missing[0]}")
        for table in tables:
            try:
                if table.suffix != ".csv":
                    raise ValueError("Expected a locale CSV file")
                locale = validate_locale(table.stem)
                metadata = args.metadata_dir / f"{locale}.meta.json"
                read_attribution(metadata)
                current = read_current_pack(args.current_feed, locale, current_packs) if args.current_feed else None
                aliases_file = alias_path(table)
                check_feed_filename(aliases_file.parent)
                check_feed_filename(aliases_file)
                inputs = [table, aliases_file, metadata, args.catalog]
                if args.current_feed:
                    inputs.append(args.current_feed / "manifest.json")
                    inputs.append(args.current_feed / build_tag_translation_release.payload_name(locale))
                output = args.output
                if args.output_dir:
                    output = args.output_dir / build_tag_translation_release.payload_name(locale)
                if output and output.resolve() in {path.resolve() for path in inputs}:
                    raise ValueError("Output must be separate from the input files")
                translations = read_translations(read_bounded(table, MAX_BYTES), catalog)
                try:
                    aliases = (read_aliases(read_bounded(aliases_file, MAX_BYTES), translations)
                               if aliases_file.exists() else {})
                except (OSError, ValueError) as error:
                    raise ValueError(f"aliases/{aliases_file.name}: {error}") from error
                candidate = build_candidate(catalog, translations, locale, revision=args.revision,
                                            aliases=aliases, current=current)
                if output:
                    output.parent.mkdir(parents=True, exist_ok=True)
                    atomic_write(output, candidate)
                print(f"Validated {len(translations)} table entries for {locale}")
            except (OSError, ValueError) as error:
                raise ValueError(f"{table.name}: {error}") from error
    except (OSError, ValueError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
