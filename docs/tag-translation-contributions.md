# Contributing tag translations

## Suggest or submit a translation

For one missing or incorrect translation, use the
[tag translation report form](https://github.com/TheSkyC/NReader/issues/new?template=tag_translation.yaml).
Include the language, tag, and suggested wording. Add the type or ID if known.

For a batch or a new language, edit the existing CSV under
[translations/tags](../translations/tags) or
[create a language table on GitHub](https://github.com/TheSkyC/NReader/new/main/translations/tags).
Name the file after its locale, such as `ja.csv` or `zh-Hant.csv`, and use
this header:

```csv
id,type,original,translation
1,category,manga,漫画
```

The row is illustrative. Copy the ID, type, and original name from the
catalog. Keep one row per translated tag, using the ID to distinguish tags
that share a name. Edit the existing row to change a translation. Tags
without a row keep their original names.

For a batch, you can also ask a maintainer for a
[filtered worksheet](tag-feed-maintenance.md#review-translation-suggestions)
instead of editing the full locale table.

Save the table as UTF-8 CSV. Use double quotes around fields that contain
commas, and write a literal double quote as two double quotes. Search aliases,
if needed, go in `translations/tags/aliases/<locale>.csv` with the header
`id,alias` and one alias per row. An alias needs a translation with the same ID.
For a new locale, provide the matching `<locale>.meta.json` with source
attribution and license information.

Open a pull request with a short summary. Say whether you wrote the translations
or link to the source and its reuse terms. Do not include account details,
personal data, or logs.

## Review and publication

Maintainers review the wording, tag matches, and source attribution in the
pull request. The GitHub check validates the table and reports errors there.
After merge, **Publish Signed Tag Feeds** builds and verifies the locale packs,
signs the feed manifests, and publishes the current files. A new locale starts
at revision 1. An unchanged translation keeps its revision. A failed workflow
does not publish the candidate. See [tag feed maintenance](tag-feed-maintenance.md)
for workflow status and recovery.

The CSV files contain the complete maintained translations and aliases.
Do not edit the generated feed JSON. To remove a translation, remove its
row and any aliases for that ID. If an original name changes in the catalog,
review the translation and update the row against the new catalog entry.

The Simplified Chinese pack retains its
[source attribution and reproduction notes](tag-translation-zh-Hans.md).
Submit Japanese translations that can be shared under the
[Japanese pack's CC BY-NC-SA 4.0 International terms](../feed/translations/README.md#japanese-ja).
Credit other translation sources and follow their reuse terms.
