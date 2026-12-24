# Tag translation feed

This directory contains translation feed manifests and immutable payloads.
`manifest-v2.json` is signed; `manifest.json` is the unsigned v1 manifest.
The Android client does not include the attribution files
when downloading a payload. Keep this notice and the applicable license with a
copy of the translation when sharing it separately.

## Simplified Chinese (`zh-Hans`), revision 3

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
Artist, group, and character names keep the source spelling. Unmatched
tags use their canonical names. See the
[source and reproduction note](../../docs/tag-translation-zh-Hans.md) for
coverage, changes, and the payload digest.

Revisions 1 and 2 remain available as immutable payloads for clients that read
an earlier manifest.

The license above applies to the derived translation content. NReader's source
code and other components have their own licenses; see the repository's
[LICENSE](../../LICENSE) and [NOTICE](../../NOTICE).

The v1 manifest provides a digest for detecting byte mismatches, but does not
authenticate a publisher or protect a first-time installation from replay. See
the [distribution contract](../../docs/tag-translation-distribution.md) and
[signed feed contract](../../docs/tag-feed-signatures.md) for the respective
formats and limitations.

## Contribute translations

Use the [tag translation guide](../../docs/tag-translation-contributions.md) to
add or correct translations by editing a language table. The guide also links
to the form for reporting an incorrect or missing translation.
