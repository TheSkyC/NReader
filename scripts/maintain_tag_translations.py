"""Export tag translation suggestions, preview changes, or apply a reviewed CSV."""

import argparse
from dataclasses import dataclass
from pathlib import Path

from scripts.build_tag_translation_contributions import (
    ROOT, TABLES, TYPE_NAMES, alias_path, build_candidate, csv_rows, encode_csv, match_tag, parse_id,
    read_aliases, read_translations, translation_csv,
)
from scripts.build_tag_translation_pack import validate_locale, validate_text
from scripts.tag_catalog import MAX_BYTES, atomic_write, check_feed_filename, parse_catalog, read_bounded

PROPOSAL_HEADER = ("locale", "id", "type", "original", "current", "action", "translation")


@dataclass(frozen=True)
class Change:
    tag_id: int
    previous: str
    replacement: str

    @property
    def action(self):
        if not self.replacement:
            return "delete"
        return "update" if self.previous else "add"


def needs_sheet_escape(text):
    return text.startswith("\\") or text.lstrip().startswith(("=", "+", "-", "@"))


def sheet_text(text):
    # Keep formula-like values inert when a proposal is opened in a spreadsheet.
    return "\\" + text if needs_sheet_escape(text) else text


def read_sheet_text(text):
    return text[1:] if text.startswith("\\") and needs_sheet_escape(text[1:]) else text


def export_rows(locale, catalog, translations, aliases, ids, type_name, query, untranslated):
    unknown_ids = ids - catalog.keys()
    if unknown_ids:
        raise ValueError(f"Tag ID {min(unknown_ids)} is not in the catalog")
    query = query.casefold() if query else None
    for tag_id in sorted(ids or catalog.keys()):
        tag = catalog[tag_id]
        current_type = TYPE_NAMES[tag.category]
        current = translations.get(tag_id, "")
        if (type_name and current_type != type_name) or (untranslated and current):
            continue
        if query and not any(query in value.casefold()
                             for value in (tag.title, current, *aliases.get(tag_id, ()))):
            continue
        yield (locale, tag_id, current_type, sheet_text(tag.title), sheet_text(current), "", "")


def review(data, locale, catalog, translations, aliases):
    changes = []
    errors = []
    seen = set()
    for line, (row_locale, id_text, type_name, original, current, action, name) in csv_rows(data, PROPOSAL_HEADER):
        try:
            if row_locale != locale:
                raise ValueError(f"Expected proposal locale {locale}")
            action = action.strip()
            if not action and not name.strip(" "):
                continue
            tag_id = match_tag(catalog, id_text, type_name, read_sheet_text(original))
            if tag_id in seen:
                raise ValueError(f"Duplicate proposal for tag ID {tag_id}")
            seen.add(tag_id)
            previous = translations.get(tag_id, "")
            if read_sheet_text(current) != previous:
                raise ValueError(f"Current translation for tag ID {tag_id} has changed; export this tag again")
            if action == "delete":
                if name.strip(" ") or not previous:
                    raise ValueError("Delete requires an existing translation and an empty replacement")
                if tag_id in aliases:
                    raise ValueError(f"Tag ID {tag_id} has search aliases; remove them in the same manual edit")
                replacement = ""
            elif action in ("", "set"):
                replacement = validate_text(read_sheet_text(name))
            else:
                raise ValueError("Action must be blank, set, or delete")
            if replacement != previous:
                changes.append(Change(tag_id, previous, replacement))
        except ValueError as error:
            errors.append(f"CSV line {line}: {error}")
    if errors:
        displayed = errors[:20]
        if len(errors) > len(displayed):
            displayed.append(f"{len(errors) - len(displayed)} more errors")
        raise ValueError("\n".join(displayed))
    return sorted(changes, key=lambda change: change.tag_id)


def apply_changes(translations, changes):
    updated = dict(translations)
    for change in changes:
        if change.replacement:
            updated[change.tag_id] = change.replacement
        else:
            del updated[change.tag_id]
    return updated


def read_optional_aliases(path):
    check_feed_filename(path.parent)
    check_feed_filename(path)
    return read_bounded(path, MAX_BYTES) if path.exists() else None


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--catalog", type=Path, default=ROOT / "data" / "tags.json")
    parser.add_argument("--tables", type=Path, default=TABLES, help="Directory containing the source tables")
    commands = parser.add_subparsers(dest="command", required=True)
    export = commands.add_parser("export", help="Write a proposal worksheet with current names")
    export.add_argument("locale")
    export.add_argument("output", type=Path)
    export.add_argument("--id", action="append", type=parse_id, default=[])
    export.add_argument("--type", choices=tuple(TYPE_NAMES.values()))
    export.add_argument("--query", help="Substring of the original name, current translation, or alias")
    export.add_argument("--untranslated", action="store_true")
    preview = commands.add_parser("review", help="Preview a proposal without writing source files")
    preview.add_argument("locale")
    preview.add_argument("proposal", type=Path)
    preview.add_argument("--apply", action="store_true", help="Apply after validating the entire proposal")
    args = parser.parse_args(argv)

    try:
        locale = validate_locale(args.locale)
        table = args.tables / f"{locale}.csv"
        check_feed_filename(table)
        aliases_file = alias_path(table)
        catalog_data = read_bounded(args.catalog, MAX_BYTES)
        catalog = parse_catalog(catalog_data)
        table_data = read_bounded(table, MAX_BYTES)
        translations = read_translations(table_data, catalog)
        alias_data = read_optional_aliases(aliases_file)
        aliases = read_aliases(alias_data, translations) if alias_data is not None else {}
        if args.command == "export":
            rows = list(export_rows(locale, catalog, translations, aliases, set(args.id), args.type, args.query,
                                    args.untranslated))
            if not rows:
                raise ValueError("No tags match the export filters")
            data = encode_csv(PROPOSAL_HEADER, rows)
            with args.output.open("xb") as stream:
                stream.write(data)
            print(f"Exported {len(rows)} tags for {locale} to {args.output}")
            return

        changes = review(read_bounded(args.proposal, MAX_BYTES), locale, catalog, translations, aliases)
        if not changes:
            print(f"No translation changes for {locale}")
            return
        updated = apply_changes(translations, changes)
        build_candidate(catalog, updated, locale, aliases=aliases)
        counts = {action: sum(change.action == action for change in changes) for action in ("add", "update", "delete")}
        for change in changes:
            print(f"{change.action} {change.tag_id} {catalog[change.tag_id].title!r}: "
                  f"{change.previous!r} -> {change.replacement!r}")
        print(f"{locale}: {counts['add']} added, {counts['update']} updated, {counts['delete']} removed")

        if args.apply:
            data = translation_csv(catalog, updated)
            if (read_bounded(args.catalog, MAX_BYTES) != catalog_data or read_bounded(table, MAX_BYTES) != table_data
                    or read_optional_aliases(aliases_file) != alias_data):
                raise ValueError("Translation inputs changed during review; run it again")
            atomic_write(table, data)
            print(f"Updated {table}; review the Git diff before committing")
        else:
            print("Preview only; use --apply to write the changes")
    except (OSError, ValueError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
