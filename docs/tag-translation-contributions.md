# Contributing tag translations

## Submit translations

1. [Edit the Simplified Chinese translation table on GitHub](https://github.com/TheSkyC/NReader/edit/main/translations/tags/zh-Hans.csv).
   For another language, edit its table under [translations/tags](../translations/tags)
   or [create one on GitHub](https://github.com/TheSkyC/NReader/new/main/translations/tags).
   Name a new table after its language, such as `zh-Hant.csv`, and include the header shown below.
2. Add one row per tag or edit an existing row. Enter the tag type, original name,
   and your translation. If the app only shows the translated name, set **Tag name
   display** to show both names. Add the ID only if more than one tag has the
   same type and original name. The check lists matching IDs, and you can look up
   the rows in the [tag catalog](../data/tagsPretty.json). The ID is the first
   value in each row.
3. Choose **Propose changes** and open a pull request. Replace the default
   description with a short summary and say whether you wrote the translations
   or link to the sources and their reuse terms. GitHub checks the table and
   shows any errors on the pull request.

You can submit a single row or a batch in the browser, without installing Python
or exporting a language pack. Example table:

```csv
tag,translation,id
category:manga,漫画,
```

The supported types are `tag`, `parody`, `character`, `artist`, `group`,
`language`, and `category`. Use the exact original tag name. If a field
contains a comma, put the field in double quotes. In a quoted field, write a
literal double quote as two double quotes. The table records added or changed
display names. Other names and existing search aliases come from the base pack.

If you spot an issue and have no translation to submit, use the
[tag translation report form](https://github.com/TheSkyC/NReader/issues/new?template=tag_translation.yaml).
Both channels are public. Leave out account details, personal data, and logs.

## Build and publish from the tables

Review the pull request for tag identity, terminology, and reuse permissions.
After merging, use CPython 3.14 to build a candidate at the next available
revision for the locale. For example:

```powershell
python -m scripts.build_tag_translation_contributions translations/tags/zh-Hans.csv `
  --revision 4 --output .gradle/zh-Hans-candidate.json
```

The builder applies the table to a fixed base. Simplified Chinese starts from
the published revision 3, which retains its [original attribution](tag-translation-zh-Hans.md).
A new locale starts from an empty base. Keep approved display-name changes in
the table so they survive future builds. Deleting a row restores the base name,
or the original tag name if the base has no translation. Update or remove a
table row if its original tag changes or leaves the catalog. If maintaining
aliases or other entries outside the tables, review and update the fixed base
before the next table-based release.

Install the candidate on a test device with **Settings → Tag languages**.
Remove that test pack before installing revised bytes at the same revision.
Stage the approved pack against the current feed to retain its other languages:

```powershell
python -m scripts.build_tag_translation_release .gradle/zh-Hans-candidate.json `
  --output feed/translations
python -m scripts.verify_tag_feed --catalog data/tags.json --translation-feed feed/translations
```

Include the new payload, revised manifest, and any attribution changes in the
feed update. On main, **Publish Signed Tag Feeds** verifies the files and updates
the signed manifest. Keep source and contributor credits with the feed.
See the [signed feed publishing procedure](tag-feed-signatures.md#publishing-procedure).

## Maintainer review for structured proposals

Check the tag identity, language, and any reuse permissions before incorporating
a suggestion. A report does not automatically grant a license or become part of
a release. Publish corrections at a higher locale revision and retain the
existing source and contributor credits.

Use this workflow to turn reports or batch proposals into a candidate locale pack.
It works with local files and does not contact a server. A proposal, a review
report, and an installable pack are three separate artifacts. The process does
not establish contributor identity, permission to reuse outside translations,
or authority to publish.
Use CPython 3.14 with Unicode 16.0 data for translation validation, review,
acceptance, and release preparation. Other runtimes are rejected when text is
normalized so their Unicode data cannot silently change the candidate.

Version 1 development packs are not accepted as review bases. A pack built with
different Unicode data can contain aliases that now share a key. The tools reject
such a pack as a base, including when
reviewing a proposed correction. Preserve the original file, manually prepare
and review a corrected source using its entries, and build a version 2 pack with a
higher locale revision. The original and corrected bytes must remain distinct.
This recovery path is for unpublished development data; it does not establish a
safe migration procedure for a public feed.

1. Start from the checked-in tag catalog and the current pack for the locale.
   Omit `--base` only for a new locale. Draft a proposal for the affected tag
   IDs; repeat `--id` for additional tags:

   ```powershell
   python -m scripts.review_tag_translations draft --locale zh-Hans --id 8378 `
     --base .gradle/zh-Hans-current.json --output .gradle/proposal.json
   ```

2. Edit each change's `after` value to an object with `name` and optional
   `aliases`. Set it to `null` to remove an existing translation. Provide
   optional short context in `note`. Do not edit `id`, `canonicalName`,
   `type`, or `before`; these describe what the contributor reviewed. Send
   the proposal for review without credentials, account information, or user
   rules.

3. As maintainer, generate and retain your own report and the base pack used
   for it. Use the current pack from your release files and the next revision.
   Settings can export an installed pack whose alias order is known. The export
   contains the locale, revision, tag IDs, translated names, and aliases, not
   account data or rules. Aliases installed before database version 26 do not
   retain their input order, so those packs cannot be exported when they contain
   aliases. Use the original release pack, or remove and reinstall it first.
   Keep the original release files as the authoritative publishing base.

   ```powershell
   python -m scripts.review_tag_translations review .gradle/proposal.json `
     --base .gradle/zh-Hans-current.json --revision 2 --output .gradle/review.json
   ```

   Review all the changes together. The report includes canonical names and
   types, before and after values, contributor notes, and SHA-256 digests of the
   normalized base and resulting pack. JSON escapes invisible formatting
   characters so the review file cannot use them to disguise the surrounding
   structure. If a tag changed
   name or type, or its current translation no longer matches `before`, draft
   it again against the current data. Count changes and edits to other tags do
   not invalidate a proposal. If they change the resulting pack or its revision
   during review, regenerate the report before accepting it.

4. After reviewing the report, use it with the same proposal, base pack, and
   revision to produce a candidate:

   ```powershell
   python -m scripts.review_tag_translations accept .gradle/proposal.json `
     --base .gradle/zh-Hans-current.json --revision 2 --review .gradle/review.json `
     --output .gradle/zh-Hans-candidate.json
   ```

   The tool recomputes the report and candidate and writes the candidate
   atomically only if the report matches. The candidate retains unaffected
   translations and can be installed using Settings → Tag languages. For a
   different canonical snapshot, pass `--catalog` to all three commands.

5. When staging a reviewed candidate, pass its report to the release tool:

   ```powershell
   python -m scripts.build_tag_translation_release .gradle/zh-Hans-candidate.json `
     --review .gradle/review.json --catalog data/tags.json --output .gradle/translation-feed
   ```

   The tool checks the candidate digest and compares the report's normalized
   base digest and revision with the current local release. If they differ,
   review the proposal again against the current pack and accept a new candidate.
   For a batch, repeat `--review` once per candidate locale. An identical
   already-published candidate can be retried. Reports use schema version 2;
   regenerate older reports before acceptance and staging. Release preparation
   without `--review` remains available for packs built directly by the authoring
   tool and does not perform this base check. Use a single publisher, and verify
   the hosted manifest separately: this check only covers the local release. It
   does not recompute the report from the proposal or authenticate its author;
   retain and use the report you reviewed and accepted.

Each proposal uses `schemaVersion: 1`, covers one locale, and contains 1 to
1,000 changes with unique positive tag IDs. It cannot remove the last entry
from a locale or change a tag's canonical identity. The app pack format has
its own separate schema version.

If a target catalog omits IDs present in the current pack, pass the target
snapshot as `--catalog` and the earlier snapshot that covers the base pack as
`--base-catalog` to draft, review, and accept. For an omitted ID, the proposal
shows its name and type from the earlier snapshot; its `after` must be `null`.
The candidate must remove every ID absent from the target catalog, and both
catalogs must agree on the type of every retained base ID. All removals must
fit in one proposal alongside any additions or edits: the intermediate candidate
cannot contain unknown IDs. For a larger correction, prepare a complete pack
with the authoring tool and apply the maintainer's review process separately.

Keep authoring inputs and generated outputs in separate files. The pack builder
and proposal commands reject an output path that resolves to an input path.

Anyone with the same inputs can reproduce the report. A match binds the inputs
to the candidate. Approval is recorded through the maintainer's review.
