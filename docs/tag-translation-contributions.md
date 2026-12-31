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
tag,translation,id
category:manga,漫画,
```

Enter the exact tag type and original name before the translation. The ID is
optional unless multiple tags have the same type and name. In that case, the
pull request check lists the matching IDs. Add one row per translation. You can
start with a few rows; tags without a translation keep their canonical names.

Use double quotes around fields that contain commas. Write a literal double
quote as two double quotes. The table records translated display names. Existing
aliases come from the locale's source pack.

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

Keep approved changes in the locale table so later builds retain them. Removing
a row restores its source-pack name, or the canonical name when the source pack
has no translation. Update a row if its original tag changes or leaves the
catalog.

The Simplified Chinese pack retains its
[source attribution and reproduction notes](tag-translation-zh-Hans.md).
Submit Japanese translations that can be shared under the
[Japanese pack's CC BY-NC-SA 4.0 International terms](../feed/translations/README.md#japanese-ja).
Credit other translation sources and follow their reuse terms.
