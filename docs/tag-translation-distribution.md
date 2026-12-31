# Tag translation distribution

NReader modifications by TheSkyC (2026); see NOTICE.

This feed is separate from the [canonical tag catalog](tag-distribution.md).
Each release adds or updates one locale. A locale pack never changes
canonical names, search query text, local rules, or account state.

## Translation manifest v1

The UTF-8 JSON object is limited to 32 KiB and must not have a byte order
mark. Unknown, missing, and duplicate fields are invalid at every level.

| Field | Value |
| --- | --- |
| `schemaVersion` | Integer `1` |
| `source` | String `nreader-translations` |
| `kind` | String `translations` |
| `packs` | Array of 1 to 128 descriptors with unique canonical locales |

Each descriptor has exactly these fields:

| Field | Value |
| --- | --- |
| `locale` | Canonical locale accepted by the [pack format](tags.md#translation-packs) |
| `revision` | Integer from 1 through 2,147,483,647, comparable within this locale and source |
| `sizeBytes` | Integer from 1 through 16 MiB |
| `sha256` | 64 lowercase hex digits |

The exact payload is the sibling file `<locale>.json`. There are no URLs in
the manifest. The payload's locale and revision must match the
descriptor. The byte count and digest cover the uncompressed JSON file as
written. For network use, the manifest and payload must come from the same
configured HTTPS origin without redirects or account credentials.
The v1 manifest does not advertise a pack schema version. Current tooling and
the current client require pack version 2; older clients reject it during import
and retain their installed pack. The public manifest is wrapped in the signed
v2 envelope described in the [signature contract](tag-feed-signatures.md).

Android verifies the staged file's length and digest before starting a pack
import. The importer compares the payload's locale and revision with the
descriptor before the transaction, and checks the installed revision again
inside the transaction before replacing anything. A rejected or cancelled pack
leaves installed data intact. A descriptor can replace a locale only if its revision
is newer than the currently installed pack, including one installed from a
local file. The app does not automatically switch sources.

The downloader does not send account cookies or credentials. It uses the
configured manifest URL and derives the payload URL from the selected
descriptor. It requests identity encoding and bounds each response even
when the server does not declare a length. It stages only the selected
locale and discards the staging file on success, failure, or cancellation.
The Android public feed client rejects redirects and has no cookie jar,
authenticator, or application/network interceptors, so a configured feed
cannot silently hand off the request to another origin or account context.

## Enabling the Settings action

Debug and release builds default to the signed translation feed published by
the release workflow. Other build types default to an empty URL. Set the Gradle
property `nreaderTagTranslationManifestUrl` to override the URL or set it to an empty
value to disable the feed. Unsigned manifests are rejected. When configured, users can
choose **Settings → Tag language packs → Browse online** to fetch the locale list.
Only new languages and revisions newer than the installed pack appear. The
app shows the download size before installing the selected pack. Requests
are started only from this action and can be cancelled. Import from a file
and removal of installed packs continue to work offline.

The public signed feed is at
`https://raw.githubusercontent.com/TheSkyC/NReader/main/feed/translations/manifest.json`.

## Publication and attribution

Use [tag feed maintenance](tag-feed-maintenance.md) for routine publication,
local staging, and verification. Keep only the current payload for each locale;
correct a translation by publishing a higher revision. The release tool does
not drop a locale from the feed. A locally built pack is not published until
the repository workflow succeeds.

The `zh-Hans` pack is maintained by TheSkyC. Its curation does not change any
canonical tag ID, type, or query text. Unmatched catalog tags intentionally fall
back to canonical English names; source attribution and reproduction details are
recorded in [the zh-Hans source note](tag-translation-zh-Hans.md).
The feed directory also contains an [attribution notice](../feed/translations/README.md)
and a copy of the source license. These files are not included in the JSON
payload downloaded by the client.
For a published `zh-Hans` payload, identified by its SHA-256, the online
installation confirmation displays the source and license links. The client
recognizes the revision 1, 2, and 3 digests. The notice is not inferred
from a locale or revision alone, since another source can use the same values.
After export, a confirmation explains that the pack does not embed attribution
or license information; the user must obtain the relevant
information from its source.

The Japanese (`ja`) pack is distributed under CC BY-NC-SA 4.0 International.
Maintain corrections in [the Japanese table](../translations/tags/ja.csv). The
[feed notice](../feed/translations/README.md#japanese-ja) records the source,
initial coverage, and license. Packs from the official feed have a shared
sources and licenses link in the online installation confirmation.

Catalog and translation manifests are independent. When a new translation
references IDs added to a catalog, publish and verify the catalog first, then
publish the translations. This ordering alone cannot update every client:
offline devices, cached responses, and failed catalog updates may leave an
older catalog installed. Such a device rejects the entire translation pack and
keeps its installed locale unchanged; after its catalog receives the missing
IDs, the user can retry the same pack revision. A build without a configured
catalog feed may need an app update to receive a newer bundled catalog.

To support devices still using a specific older catalog, verify the staged
translation feed against that snapshot as well as the target catalog with
`scripts.verify_tag_feed --catalog <snapshot> --translation-feed <directory>`.
A successful check covers that snapshot's IDs, not all older or customized
devices.
