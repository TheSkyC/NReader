"""Validate community tag translation tables or build an installable candidate."""

import argparse
import csv
import io
from collections import defaultdict
from pathlib import Path

from scripts import build_tag_translation_release
from scripts.build_tag_translation_pack import encode_pack, parse_pack, validate_locale, validate_text
from scripts.tag_translation_attribution import read_attribution
from scripts.tag_catalog import (
    MAX_BYTES, TAG_TYPES, atomic_write, parse_catalog, read_bounded, read_verified_payload,
)


ROOT = Path(__file__).resolve().parents[1]
TABLES = ROOT / "translations" / "tags"
BASE_PACKS = {"zh-Hans": TABLES / "zh-Hans.base.json"}


def read_translations(data, catalog):
    types = dict(TAG_TYPES)
    tags_by_name = defaultdict(list)
    for tag_id, tag in catalog.items():
        tags_by_name[(tag.category, tag.title)].append(tag_id)

    rows = csv.reader(io.StringIO(data.decode("utf-8-sig"), newline=""), strict=True)
    translations = {}
    try:
        if next(rows, None) != ["tag", "translation", "id"]:
            raise ValueError("Expected CSV header tag,translation,id")
        for row in rows:
            if not row:
                continue
            if len(row) not in (2, 3):
                raise ValueError("Expected a tag, translation, and optional ID")
            tag_type, _, name = row[0].partition(":")
            if tag_type not in types or not name:
                raise ValueError("Enter the tag as type:original name")
            matches = tags_by_name.get((types[tag_type], name), [])
            if not matches:
                raise ValueError("Tag type and original name are not in the catalog")
            tag_id = row[2].strip() if len(row) == 3 else ""
            if tag_id:
                matches = [candidate for candidate in matches if str(candidate) == tag_id]
                if not matches:
                    raise ValueError("Tag ID does not match the type and original name")
            if len(matches) > 1:
                ids = ", ".join(str(candidate) for candidate in matches[:8])
                raise ValueError(f"Ambiguous tag name. Add its ID (matching IDs include {ids})")
            tag_id = matches[0]
            if tag_id in translations:
                raise ValueError(f"Duplicate translation for tag ID {tag_id}")
            translations[tag_id] = validate_text(row[1])
    except (csv.Error, ValueError) as error:
        raise ValueError(f"CSV line {max(1, rows.line_num)}: {error}") from error
    return translations


def build_candidate(catalog, translations, locale, revision=None, base=None, current=None):
    base_entries = {}
    base_revision = 0
    if base is not None:
        if base["locale"] != locale:
            raise ValueError("Base pack locale does not match the table")
        base_entries = {entry["id"]: entry for entry in base["entries"] if entry["id"] in catalog}
        base_revision = base["revision"]
    entries = dict(base_entries)
    for tag_id, name in translations.items():
        aliases = entries.get(tag_id, {}).get("aliases", [])
        entries[tag_id] = {"id": tag_id, "name": name, "aliases": aliases}

    if current is not None and current["locale"] != locale:
        raise ValueError("Current pack locale does not match the table")
    if revision is not None:
        prior_revision = current["revision"] if current is not None else base_revision
        if revision <= prior_revision:
            raise ValueError(f"Revision must be higher than base revision {prior_revision}")
    elif current is not None:
        current_entries = {entry["id"]: entry for entry in current["entries"]}
        revision = current["revision"] + (entries != current_entries)
    else:
        revision = 1 if base is None else base_revision + (entries != base_entries)
    return encode_pack(list(entries.values()), locale, revision, set(catalog))


def read_current_pack(directory, locale):
    manifest_path = directory / "manifest.json"
    if not manifest_path.is_file():
        return None
    packs = build_tag_translation_release.parse_manifest(
        read_bounded(manifest_path, build_tag_translation_release.MAX_MANIFEST_BYTES), allow_v1=True)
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
    parser.add_argument("--output", type=Path, help="Candidate pack path")
    args = parser.parse_args(argv)
    if (args.revision is not None and args.output is None) or (args.output is not None and args.table is None):
        parser.error("Building a pack requires a table and --output; --revision is optional")

    try:
        catalog = parse_catalog(read_bounded(args.catalog, MAX_BYTES))
        tables = [args.table] if args.table is not None else sorted(TABLES.glob("*.csv"))
        if not tables:
            raise ValueError("No translation tables found")
        for table in tables:
            try:
                if table.suffix != ".csv":
                    raise ValueError("Expected a locale CSV file")
                locale = validate_locale(table.stem)
                read_attribution(args.metadata_dir / f"{locale}.meta.json")
                current = read_current_pack(args.current_feed, locale) if args.current_feed else None
                base = None
                if locale in BASE_PACKS:
                    base_path = BASE_PACKS[locale]
                    base = parse_pack(read_bounded(base_path, MAX_BYTES), None)
                inputs = [table, args.catalog]
                if locale in BASE_PACKS:
                    base_path = BASE_PACKS[locale]
                    inputs.append(base_path)
                if args.current_feed:
                    inputs.append(args.current_feed / "manifest.json")
                    inputs.append(args.current_feed / build_tag_translation_release.payload_name(locale))
                if args.output and args.output.resolve() in {path.resolve() for path in inputs}:
                    raise ValueError("Output must be separate from the input files")
                translations = read_translations(read_bounded(table, MAX_BYTES), catalog)
                candidate = build_candidate(catalog, translations, locale, args.revision, base, current)
                if args.output:
                    args.output.parent.mkdir(parents=True, exist_ok=True)
                    atomic_write(args.output, candidate)
                print(f"Validated {len(translations)} table entries for {locale}")
            except (OSError, ValueError) as error:
                raise ValueError(f"{table.name}: {error}") from error
    except (OSError, ValueError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
