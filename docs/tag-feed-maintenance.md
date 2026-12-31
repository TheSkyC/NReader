# Tag feed maintenance

NReader modifications by TheSkyC (2026); see NOTICE.

The **Publish Signed Tag Feeds** workflow is the release path for both the
catalog and translations. It builds from `data/tags.json`, `data/tagsVersion`,
and the locale tables under `translations/tags/`, validates all current packs,
signs changed manifests, and commits the complete feed update. The public feed
contains one current `catalog.json`, one current `<locale>.json` per locale,
and one signed `manifest.json` in each feed directory. The translation
attribution notice and applicable license remain alongside the payloads.

## Review and publish

1. Review catalog changes for ID/type consistency, missing IDs, and count
   changes. Review translation tables for tag identity, wording, and reuse
   permissions. A merged input change is not published until the workflow
   succeeds.
2. Push the approved change to `main`, or start **Publish Signed Tag Feeds**
   manually after confirming `main` contains the intended inputs.
3. Check the workflow summary for verification, signing, and publication
   results. No feed commit is created for an unchanged run. A failed stage
   leaves the published files unchanged.
4. If inputs changed during publication or the push retries were exhausted,
   rerun against the latest `main`. Fix validation errors in source inputs;
   do not hand-edit generated manifests or payloads.

The builder reads the complete name table at `translations/tags/<locale>.csv`
and the optional alias table at `translations/tags/aliases/<locale>.csv`.
The current pack is only used to compare content and determine the next
revision; it supplies no translation entries. A new locale starts at revision
1, and a changed pack receives the next revision. Maintain one validated
`translations/tags/<locale>.meta.json` file
beside each published locale's CSV; the builder copies this source metadata into
the signed manifest. A metadata-only correction updates the signed translation
manifest but does not change payload bytes or revision. The catalog and all
locale candidates are verified together before either signed pointer is
published. Therefore a catalog-only update follows the same validation and
publication path without requiring manual payload renames.

## Local checks and recovery

Use CPython 3.14 with Unicode 16.0 data for translation tooling. To reproduce
the unsigned staging and validation steps in a disposable directory, copy both
feed directories there, then run:

```powershell
python -m scripts.publish_signed_tag_feeds --catalog-feed .gradle/staged-catalog `
  --translation-feed .gradle/staged-translations --stage
python -m scripts.build_tag_catalog --catalog data/tags.json `
  --revision (Get-Content data/tagsVersion -Raw).Trim() --output .gradle/staged-catalog
```

Build candidates in an empty directory and pass them to the release builder.
Verify the staged feeds:

```powershell
python -m scripts.build_tag_translation_contributions `
  --current-feed .gradle/staged-translations --output-dir .gradle/tag-candidates
python -m scripts.build_tag_translation_release `
  (Get-ChildItem .gradle/tag-candidates -Filter *.json).FullName `
  --output .gradle/staged-translations
python -m scripts.verify_tag_feed --catalog-feed .gradle/staged-catalog `
  --translation-feed .gradle/staged-translations
```

The production workflow supplies the signing key through the
`NREADER_FEED_SIGNING_KEY` Actions secret. Never place it in the checkout,
command arguments, logs, or a local test fixture. For signing-key recovery and
protocol details, see [signed tag feed manifests](tag-feed-signatures.md).
For wire formats and device behavior, see [catalog distribution](tag-distribution.md),
[translation distribution](tag-translation-distribution.md), and the
[tag format versioning contract](tag-format-versioning.md).
