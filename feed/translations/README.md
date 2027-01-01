# Tag translation feed

This directory contains signed `manifest.json` and the current `<locale>.json`
payload for each published language.
The signed manifest carries attribution and license links used before online
installation. Standalone payloads do not embed them. Keep this notice and the applicable license with a
copy of the translation when sharing it separately.

## Simplified Chinese (`zh-Hans`)

The pack includes translated names derived from the collaborative
[EhTagTranslation database](https://github.com/EhTagTranslation/Database) and
its contributors, at commit `568e68b6e8e5811016fddd8d4d0c7a491ad1e663`.
The source states that its database text is provided under
[CC BY-NC-SA 3.0 China Mainland](LICENSE-zh-Hans.md), except where otherwise
stated. TheSkyC maintains and curates the NReader pack; the source contributors
retain credit for their translations. This attribution does not imply their
endorsement of NReader.

NReader matched source entries to canonical tag names and types, removed
Markdown presentation, retained conflicting names as search aliases, and added
seven category labels. Revision 2 also removes decorative emoji and invisible
formatting from descriptive names, unescapes Markdown, moves `A | B` alternates
into search aliases, and applies a small curated table for a few ambiguous
terms. Revision 3 adds translations for 1,028 previously unmatched tags.
Revision 4 adds 8,102 validated names to the maintained translation table,
matched to catalog revision 45 by ID, type, and canonical name; exact canonical
matches are omitted.
Artist, group, and character names keep the source spelling. Unmatched
tags use their canonical names. See the
[source and reproduction note](../../docs/tag-translation-zh-Hans.md) for
coverage, changes, and the payload digest.

The license above applies to the derived translation content. NReader's source
code and other components have their own licenses; see the repository's
[LICENSE](../../LICENSE) and [NOTICE](../../NOTICE).

The signed manifest authenticates the publisher; its payload digest detects
byte mismatches. First-install replay remains possible. See the
[distribution contract](../../docs/tag-translation-distribution.md) and
[signed feed contract](../../docs/tag-feed-signatures.md) for details.

## Japanese (`ja`)

TheSkyC maintains the [Japanese translation table](../../translations/tags/ja.csv).

The Japanese translations and their compilation in the source table and
published pack are licensed under [CC BY-NC-SA 4.0 International][ja-license]
to the extent NReader can license those rights. When sharing the translations,
credit the NReader Japanese tag translation pack (TheSkyC and contributors),
link to this notice and the license, and indicate changes. Canonical tag
metadata, application code, and other language packs have their own terms.

[ja-license]: https://creativecommons.org/licenses/by-nc-sa/4.0/

## Traditional Chinese (`zh-Hant`)

TheSkyC maintains the [Traditional Chinese translation table](../../translations/tags/zh-Hant.csv).
The table adapts NReader's [Simplified Chinese pack](#simplified-chinese-zh-hans)
to Traditional Chinese and retains names shared by both tables. The upstream
EhTagTranslation Database contributors retain credit for their translations.
The derived translation content remains under
[CC BY-NC-SA 3.0 China Mainland](LICENSE-zh-Hans.md), except where otherwise stated.

## Contribute translations

Use the [tag translation guide](../../docs/tag-translation-contributions.md) to
add or correct translations by editing a language table. The guide also links
to the form for reporting an incorrect or missing translation.
