# Tag catalog distribution

NReader modifications by TheSkyC (2026); see NOTICE.

The catalog tool builds an independent feed from a validated full snapshot.
The files in `data/` still supply the bundled catalog. A data pull request does
not publish a runtime feed. Release builds use the signed NReader catalog feed
by default. Debug builds use the same signed NReader catalog feed unless a
different source is explicitly configured.

The scheduled collection PR includes a per-type summary of observed rows,
retained IDs missing from the latest API crawl, additions, renames, and count
changes. Missing IDs remain in `data/tags.json`; they are reported for review
and are never removed from a single crawl. Existing counts are updated only
when the absolute change is greater than 10 percent of the prior count. The
report also shows observed count changes that were held below that threshold.

## Catalog manifest v1

The manifest is a UTF-8 JSON object of at most 4 KiB with these required
fields. Duplicate, missing, and unknown fields are invalid.

| Field | Value |
| --- | --- |
| `schemaVersion` | Integer `1` |
| `source` | String `nreader-catalog` |
| `kind` | String `catalog` |
| `revision` | Integer from 1 through 2,147,483,647 |
| `sizeBytes` | Integer from 1 through 16 MiB |
| `sha256` | 64 lowercase hex digits |

The exact payload is the sibling file `catalog-<sha256>.json`; the manifest
contains no URL. HTTP transport uses an uncompressed response from the
configured HTTPS origin, without redirects or credentials. The digest and
size describe those exact bytes. The payload is the catalog array defined in
[the tag data contract](tags.md). A full catalog contains 50,000 to 250,000
unique positive IDs and covers all seven known types. Matching names are
limited to 256 UTF-16 code units and must fit the site's quote syntax.

Revisions are comparable only within this source. Once installed, a
configured NReader catalog takes precedence over the bundled and legacy
sources. A stale or failed refresh keeps the installed catalog and rules.
For both remote sources, a revision lower than the installed revision of
that source also leaves the last successful check unchanged and uses the
bounded retry policy. A matching revision needs no payload download.
When a translation pack contains IDs missing from the device, its error dialog
offers a catalog update check. This replaces any pending catalog refresh,
requires a network connection, and bypasses the normal seven-day check interval.
The status dialog distinguishes waiting, running, a completed check, an
unavailable source, failure, and cancellation. Closing it leaves the background
work running. A completed check does not promise a newer catalog or automatically
retry the translation. Source precedence and failure handling are unchanged.
To correct a published catalog, publish a corrected snapshot at a higher
revision; do not reset the counter. An omitted ID continues to resolve
under the existing catalog merge policy.

Manifest v1 is retained for compatibility and local feed tooling. Release
builds use the signed v2 manifest, which authenticates the manifest contents
against the public key bundled in the app. The HTTPS origin remains the
transport boundary for payload downloads. The signature protects publisher
identity for the manifest; payload size and digest bind the downloaded bytes to
that signed descriptor.

The app build accepts the manifest URL through Gradle property
`nreaderTagCatalogManifestUrl`. Both Debug and Release default to
`https://raw.githubusercontent.com/TheSkyC/NReader/main/feed/catalog/manifest-v2.json`.
An explicit property overrides both defaults; an explicit empty value returns
to the legacy upstream feed. Because manifest v1 has no publisher signature,
a build that configures either NReader manifest URL to a v1 `manifest.json`
must also set `nreaderEnableUnsignedTagFeeds=true`.

The checked-in `Publish Tag Catalog Feed` workflow publishes the validated
catalog to `feed/catalog/` on the public `main` branch. Release builds use this
signed v2 manifest URL:

```text
https://raw.githubusercontent.com/TheSkyC/NReader/main/feed/catalog/manifest-v2.json
```

The workflow retains immutable payload files and moves the manifest pointer in
the same commit. Translation feed changes also trigger a verification run; a
run with no catalog or translation changes exits without creating a new commit.
A feed update therefore needs only a normal `main` push that changes the
catalog data, translation feed, or release tooling.

The update workflow summary reports the collection revision and its pull
request action. After that PR is merged to `main`, the signed-feed workflow
reports catalog verification, signing, and publication outcomes, including the
published commit when one was created. A failed stage fails its workflow run;
configure GitHub Actions notifications for the repository to receive failure
alerts. A successful PR merge alone does not mean the client feed was published.

## Preparing a release

Run `python -m scripts.build_tag_catalog --catalog data/tags.json --revision N
--output PATH` with an independent feed revision and a dedicated output
directory. Run one publisher per directory. The tool verifies the payload,
writes its immutable filename first, and replaces `manifest.json` last.
If interrupted before the pointer changes, the prior pointer and payload
remain usable; rerunning can reuse the new payload. Stage and verify the
immutable payload on the host before replacing the hosted pointer. Keep
payloads available for clients that already read an older manifest. Do not
publish a feed as part of the bundled data PR.
Both catalog and translation release tools reject existing manifest or payload
filenames whose casing conflicts with the required name. Correct the filenames
before retrying, including when staging on a case-insensitive filesystem.

The Android legacy-feed worker writes downloads to an app-private `.part` file
and removes abandoned catalog stages before the next import. A process stop
during the download therefore leaves the installed catalog and local rules
unchanged; the next refresh can discard the partial file and retry. The
disposable-device recovery check can be run for both benchmark flavors with
`scripts/test_tag_process_recovery.ps1 -Scenario CatalogStaging`.
The driver refuses to run if either benchmark package is already known to the
device, including retained uninstalled packages. After an installation error it
checks the temporary user for packages that were nevertheless installed and
attempts to remove them. A forcibly terminated driver cannot run its cleanup;
check the temporary user and packages manually if the driver is interrupted.

To check a local copy of the staged feed before switching the hosted pointer:

```powershell
python -m scripts.verify_tag_feed --catalog-feed .gradle/staged-catalog
```

Give the command a directory containing the intended `manifest.json` and its
immutable payload. It checks exact filename casing, manifest format and limits,
payload size and digest, and the catalog rows. On success it prints the revision
and row count. Use
`--translation-feed PATH` to also check every referenced translation pack
against that exact catalog. The command exits nonzero on failure and never
modifies the copy. It does not exercise installation in Android, test how a
host serves the files, or establish publisher authorization or revision freshness.

Android CI runs the release tooling tests and stages and verifies the checked-in
catalog in a temporary directory on pushes to `main` and pull requests. This
check does not use feed credentials or publish files.

Retain the current manifest and its payload in the publisher's input
directory between releases. The tool checks the prior payload against that
manifest and rejects releases that omit an existing ID or change its type.

## Collecting a bundled snapshot

The collector follows bounded pagination across all seven API categories,
validates each row, and rejects duplicate IDs, type conflicts, short pages,
or changing page totals. A crawl needs at least 50,000 rows. For each API
category with at least 10 prior IDs, it must find at least 90% of those IDs.
For a category with fewer than 10 prior IDs, it must find every prior ID
with a nonzero count. Whenever a category has any prior IDs, at least one
must still be present, even if all prior counts are zero.
The collector retains and reports omitted IDs, accepts canonical renames,
and updates counts when they change by more than 10%. Count changes alone can
advance the revision.
The collector uses connection and read-idle timeouts and checks elapsed
time between body reads. Transient connection, read timeout, and interrupted
response errors share the bounded retry budget with rate-limit and temporary
HTTP errors. Certificate errors and invalid responses stop the collection.
The CI job also has an overall timeout.
The pull request is the publication unit for the bundled files, so review
the row changes and revision together. Run one collector per checkout. The
collector journals these files so an interrupted commit can restore the
previous set. Each transaction file is limited to 64 MiB; oversized output is
rejected before staging begins. Recovery reads all required backups before
changing any target.
If a backup is missing, unreadable, or exceeds the recovery size limit, it
stops with the targets and journal intact. Restore the required backups
before retrying; a failure while writing a restored file leaves the journal
available for another attempt.
