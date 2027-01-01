# Tag directory and rules

NReader modifications by TheSkyC (2026); see NOTICE.

The tag directory uses the site's positive tag IDs. Canonical names and counts
can change without changing the meaning of a rule. The directory feed must
agree with the known type of an existing ID. An omitted ID stays available, so
gallery links and rules continue to resolve. Search-only tags with no site ID
do not acquire a directory identity.

Every APK and app bundle includes the catalog and revision from its source
checkout. A background job can install that catalog without Internet access.
A bundled revision can replace an older bundled revision; it cannot replace an
installed remote catalog. Upstream and the repository's bundled dataset have
independent version histories. An open tag-management screen refreshes when
the installation commits.

## Data ownership

Public metadata, local rules, and the active account's blacklist use separate
tables. The public directory updates names and counts. A rule uses the site's
positive ID and retains the type and last known canonical name for display and
queries when metadata is missing. A matching directory entry takes precedence
for display and query text. If a restored rule disagrees with the known type
for its ID, it stays visible in Applied filters for correction or removal, but
is not used in gallery filters or site queries. The browse count threshold
does not hide saved rules. Legacy names that cannot be quoted safely are
preserved for display and editing but are excluded from automatic queries
until matching canonical metadata resolves them.

## Blocking rules

The rules screen combines device rules with the current account's blacklist.
Existing Ignore entries default to search exclusion. New rules created in the
blocking editor default to a blurred cover. Tag rules also offer hiding and
search exclusion. Title keywords match original title fields on the device
and offer blurring and hiding. Local filtering preserves
the site's page boundaries and respects explicit tag choices for a search.
Reading history applies display rules to available metadata without changing
the stored entries. A rule can take effect as the existing history metadata
loader resolves additional tags or an original title.

On gallery cards, the cover and its mask share the same clipping. Tapping the
mask reveals the cover temporarily. Holding it opens the gallery actions
without revealing the cover.

The account blacklist sync reads from the site and applies the response to the
current account. Device display overrides take effect while their account
entry exists. A standalone device rule takes precedence and can be created
with Copy to device. It stays active across account changes and removals from
the website blacklist.

## Translation packs

The Tag display language setting shows the selected language. When it follows
the app language, the setting shows the current app language.

The separate [tag format versioning contract](tag-format-versioning.md)
defines how database versions, wire schemas, and snapshot revisions evolve.

Translations are stored independently from canonical directory names, local
rules, account data, and backups. A locale pack is a complete snapshot for one
canonical BCP 47 locale using a two- or three-letter language and optional
script and region, such as `ja`, `pt-BR`, or `zh-Hant`. Use `id`, `he`, and `yi`
in place of the legacy codes `in`, `iw`, and `ji`. The JSON envelope contains
`schemaVersion: 2`, the locale, a positive monotonically increasing revision,
and an `entries` array.
Each entry contains a positive site tag ID, one plain-text display name, and an
optional list of plain-text search aliases. Site IDs remain the only identity;
translation text never enters a site query or changes a saved rule.
Write schema version, revision, and site IDs as JSON integers without decimal
points or exponents, as in the pack builder and manifest formats.
Each JSON string's wire spelling is limited to 3,073 UTF-16 units, counting
the opening quote and escape characters but not the closing quote. This bound
is separate from the 256-code-point limit on normalized translation text.

The installer reads, validates, and normalizes the bounded payload outside the
database write transaction. It keeps prepared rows in an app-private scratch
file that closes with the import. It rejects duplicate IDs, duplicate
normalized aliases for one tag, invalid locale identifiers, control characters,
oversized text, and unsupported fields. The transaction rechecks the installed
revision and canonical IDs against the current database. Applying a newer pack
replaces only that locale's names, aliases, and revision. An invalid, cancelled,
equal, or older pack leaves the installed locale unchanged. Removing a locale
deletes only that locale's translation rows and revision. Translations are public
replaceable data and are excluded from user backups. This local pack format
does not specify a publishing authority, signature policy, contribution
license, moderation workflow, or display preference.

Database version 25 records a durable change generation for each locale,
including removed locales. Settings checks the displayed installation's revision
and generation in the removal transaction, including after a same-revision
reinstall. Local imports capture a generation before opening the document;
online installs capture one before downloading. If that locale changes before
an otherwise eligible import commits, the import leaves the current state intact
and asks the user to retry. Changes to other locales do not prevent installation.
These checks do not hold a database write transaction while reading, validating,
or downloading.

Database version 26 records the original order of aliases for newly installed
packs. Aliases installed before this upgrade have unknown order, marked by -1;
the upgrade preserves their searchable text but cannot reconstruct their input
order. Removing and importing a pack again records its order. This storage
change does not alter the pack format.
Database version 27 gives each stored alias a separate row identity instead of
using its search key as part of the primary key. The version 26 to 27 step
preserves alias text, search keys, and order, including unknown legacy order.
This allows a later search-key rebuild to retain distinct aliases whose new keys
collide. The importer still rejects duplicate normalized aliases in a new pack;
this storage change did not change the pack format or fix Unicode-version drift.
The export snapshot layer serializes one selected installation to an app-private
temporary file under a database transaction, checks its revision and generation,
and rejects unknown alias order and aliases for one tag that now normalize to
the same key, rather than producing a pack the current importer would reject.
If an installed name or alias has a different NFC spelling under Unicode 16,
export writes its normalized spelling while retaining the stored text unchanged.
Exported bytes can therefore differ from the original
release file even when the revision is unchanged; keep the original release file
as the publishing authority. Export still rejects invalid text or alias collisions;
use the original file or a corrected pack when aliases collide. It limits the
UTF-8 JSON to the 16 MiB import
limit; the caller closes the temporary file. It does not write an external
document while holding the transaction. Settings can save this snapshot as a
JSON document. It checks the selected revision and generation again after the
document picker returns. A failed or cancelled write may leave an empty or
partial document; the installed language pack is unchanged. Configuration
changes retain the running operation, but process death during a write can leave
an incomplete document and requires the user to retry.

Pack version 2 uses Unicode 16.0 NFC normalization, removes surrounding U+0020
spaces, rejects control and surrogate code points, and limits normalized text to
256 Unicode code points. Search keys apply NFC, full-string root lowercase, and
replace Greek final sigma with ordinary sigma. Duplicate alias keys for one tag
are rejected. Android uses the bundled ICU data; translation tools require CPython
3.14 with Unicode 16.0 data and reject other runtimes. Version 1 packs are no
longer accepted; their normalization depended on the platform. Keep the original
development files and build a corrected version 2 pack at a higher locale revision.

Database version 28 rebuilt display and alias keys from stored text in the
upgrade transaction. Version 29 upgrades older databases by recording a pending
rebuild and processing bounded batches in the background. Each batch commits its
keys and checkpoint together; interrupted work resumes. Until all keys are ready,
tag displays and search use canonical names, while installed packs remain available
for export, replacement, and removal. Completion refreshes translation observers.
The rebuild preserves text, alias identities and order, revisions, rules, and
account state, including aliases whose rebuilt keys collide. Export continues to
reject colliding aliases until they are corrected. Version 28 databases already
have rebuilt keys and do not need this work.
While a rebuild is pending, Settings explains the temporary fallback before
opening the language-pack list. The status is read when the list is requested,
so the rebuild can finish before the notice is shown. If progress stalls,
free storage and reopening the app can allow the scheduled work to resume.
`TranslationRebuildNoticeDeviceTest` checks the notice, its management action,
and the list after the marker is removed in an isolated benchmark installation.
On 2026-11-23 it passed on an API 26 emulator in its default locale and theme;
this observation does not cover other locales, themes, or physical devices.
The historical version 24 upgrade kept the first alias when legacy keys became
equivalent. A direct upgrade from version 23 to version 29 instead preserves
the distinct aliases before rebuilding their keys in the background.

Prepare a pack using CPython 3.14 from a local JSON array of entries, using the
checked-in catalog snapshot to reject unknown IDs:

```powershell
python scripts/build_tag_translation_pack.py .gradle/zh-Hans-source.json `
  --locale zh-Hans --revision 1 --output .gradle/tag-packs/zh-Hans.json
```

Each source entry has `id`, `name`, and an optional `aliases` string array.
The builder normalizes text, sorts entries by ID, checks limits and duplicate
identities, and writes the deterministic v2 envelope. Empty packs are rejected;
removal uses the locale-scoped database operation.

To add or correct translations, see
[contributing tag translations](tag-translation-contributions.md).
The [translation distribution contract](tag-translation-distribution.md)
defines how to stage these packs and a separate manifest for a release.

On Android, Settings → Tag languages opens the system document picker for a
local pack. The picker accepts JSON, text, and generic binary MIME labels
because some document providers do not classify `.json` consistently;
the importer still validates the complete pack before changing the database.
Selecting a newer revision validates and installs it in the
background. The installed-locale list is independently removable; cancelling
the picker or an invalid pack leaves current translations intact. A build
with a [configured translation feed](tag-translation-distribution.md#enabling-the-settings-action)
also allows users to browse and install newer packs online on demand.
When a pack references tags missing from the catalog, Settings offers a catalog
check only if a catalog feed is configured. Otherwise it recommends updating
the app or selecting a compatible pack without queuing a network request.
The local import continues through Settings configuration changes and reports
its result once to the recreated screen. A second local import cannot start
while the first is running. An unknown-tag dialog remains available through
configuration changes until dismissed. Import feedback is not persisted across
process death.

Tag display and search follow the app's active locale by default. Settings can
instead select an installed tag-language pack independently of the interface
language. The selection is retained if that pack is removed, so reinstalling it
restores the choice; until then, locale fallback may use a compatible installed
pack or canonical names. The selection is a normal backed-up preference, not
part of a translation pack. Invalid stored selections use the app locale.
Tag names default to translated-only display when a translation is available;
the tag name display setting can instead show both the translation and canonical
name. Missing translations fall back to the canonical name. This preference
changes presentation only and is included in normal settings backups.
Variants and Unicode extensions are ignored when matching a pack. An exact installed locale wins;
otherwise an explicitly specified script pack takes precedence over a generic
language pack. Chinese locales without an explicit script infer `zh-Hans` or
`zh-Hant` from the region before falling back to the generic language pack.
Suggestions search canonical names,
translated names, and aliases with a prefix query that returns at most 50
results. The translation and alias indexes restrict lookups to the matching
key range within the installed locale. A translated
suggestion follows the tag name display setting; selecting any suggestion
places the canonical site name in the query editor and keeps its site ID.
Confirming a selection refreshes the tag by ID. Editing the text clears the
selection. Typed names are looked up within their type in the background,
preferring the exact spelling, then an ASCII case-insensitive match, then
the exact lowercased spelling. An unmatched valid name is still usable as a
custom search term. Search does not submit while an entry is being resolved.
Uninstalled locales use canonical names only.

Tags of the same type can share a canonical name and still have different
site IDs. Search keeps their selections separate. An account blacklist entry
only changes an existing selection with the same ID and type. The request
sends identical signed tag terms once; terms with opposite signs are kept.
Because the site query uses names, opposing signs for one name can leave no
site results even when the local IDs differ.

With Match all search tags enabled, results must contain the site IDs of
included structured tags and must omit the site IDs of excluded structured
tags. This check uses the IDs returned with the gallery, so a missing directory
entry does not affect it. Custom terms without a site ID and free-text terms
are still sent to the site for matching.
If a page has no results and the site reports multiple pages, the numbered
controls remain available even in infinite scroll mode. The app waits for the
user to choose a page instead of automatically requesting more empty pages.

Advanced searches can set their own exact matching mode for explicitly chosen
site tags. Exact matching requires every included ID and rejects every excluded
ID. Explicit exact exclusions are checked against the returned IDs only, so a
name-based exclusion cannot remove an otherwise valid candidate before this
check. Custom terms, keywords, and automatic rules retain their existing
handling. A sole effective exact inclusion uses the tagged listing, including
when the tag was selected in the advanced search editor. Combined searches keep
the site's candidate pagination.

Custom terms have no site ID. A bookmark for a custom term saves the query,
page, and sort. Bookmarks and search plans for searches with an explicit matching
mode save their structured conditions and matching mode. Bookmarks from tag
browsing also retain the browsed tag, following its canonical rename when the
directory has a matching ID and type. Older records without a structured search
keep their existing replay behavior.

The tag manager keeps substring search for canonical names and also matches
translated names and aliases in the active locale. It checks aliases by tag ID
within the eligible type or rule list. Its labels follow the tag name display
setting. The order, count threshold, applied-rule
visibility, and account blocklist eligibility still use the canonical data.
A shared alias can return each matching tag, and `%` and `_` in a search are
matched literally rather than treated as SQL wildcards.
The type pages can also be filtered by local rule status: all tags, tags without
a rule, accepted tags, or avoided tags. This preference is stored locally and
does not affect the Applied filters or Online tags pages. When an installed
translation is selected, a separate coverage filter can show only tags with a
display translation; it is ignored on the other page types and when no matching
translation pack is installed.
The tag manager's **Reset tag view filters** action restores the default minimum
count, popularity sort, rule-status filter, and translation-coverage filter
without clearing saved rules.
The minimum-count menu item includes its current threshold.
Selecting a tag records its canonical ID and type in a bounded local recent list.
The **Recent tags** menu can jump to a supported type page and fill its search;
the history does not change saved rules or site query identity. The recent-tags
dialog can clear this local history without changing any tag data.
A tag manager view can save the current type, search text, minimum count, sort,
rule-status, and translation-coverage filters. Views are local database rows,
remain independent of the active catalog and selected translation language.
Newly saved views are unpinned. **Saved tag views** offers a management mode
to rename, pin, unpin, or delete a view; pinned views appear first. If the
selected view changes before a management action commits, reopen the list and
select it again. Loading a view restores only its stored filters; it does not
change saved rules or account blacklist state.
A rule with an incompatible catalog type keeps its own saved label and
cannot match a translation for the catalog tag.
On a concrete type page, entering a non-empty search enables **Bulk edit matching
tags**. The operation previews the matching count, refuses more than 200 rows,
and can set all matches to Accepted, Avoided, or Default. The write uses one
SQLite transaction and either changes every selected tag or leaves all rules
unchanged. Accepted changes still enforce the existing maximum-rule limit;
translation and status filters used for the preview are applied again when the
operation commits.
After a successful bulk edit, **Undo last bulk edit** keeps one in-memory
snapshot. Undo checks that every affected rule still has the bulk target status
before restoring the previous statuses; if any tag changed, it refuses the
whole undo. The snapshot is cleared after undo, after a stale check, or when
the app process ends.

Gallery details show their header and metadata while installed translations for
positive site IDs are looked up in the background. The tag section waits for
the first lookup so translated labels do not flash as canonical names. Missing
translations and failed lookups use canonical names. Later translation changes
keep the existing labels visible while refreshing. A translated tag button
follows the tag name display setting and can wrap onto multiple lines.
Tapping searches by the original site tag. Long press opens a tag menu with
Copy original name first; opening it alone does not change the clipboard.
When showing both names together, the app ignores explicit text direction
controls in the labels so neither can reorder the other.

Tag directory rows show existing rule markers next to the count.
Tapping a tag directory row opens results. To edit its local rule, long-press
the row and choose Local rule. Applied filters opens the rule selector
directly. The selector offers Accepted,
Avoided, and Clear rule with the saved choice selected. Edits and clear
operations run in the background in the order submitted.
Each edit reads the saved status inside its write transaction, so a delayed
edit does not cycle from a stale row or icon. Open tag lists refresh after
commit. Explicit single-tag choices set the selected status directly, without
cycling through intermediate values. An already satisfied choice is a no-op;
new effective rule contributions obey the existing limit, and the same restore
checks protect explicit choices and cycles. Selectors carry the restore
generation captured on opening; an unchanged choice does not publish a change.
The home feed rebuilds its request with the committed rules even if the editor
has already closed. On tag results, the overflow menu's **Tag preference**
opens the same rule selector for the browsed tag. It marks the saved choice
and offers **Use default**, **Accept this tag**, and **Ignore this tag**.
Tag links resolve the canonical name within the link's
tag type. A queued edit cannot create a rule of an obsolete type; an existing
incompatible rule can still be edited or removed from Applied filters.
A backup restore skips edits that have not passed the restore check inside
their write transaction and rejects edits submitted while it is active. An
edit already admitted to SQLite may commit before the restore acquires its
own write lock; a completed restore still takes precedence. Views refresh
after restore and ignore callbacks from the previous state.
Account blacklist entries do not modify the local status. Applying an
account blacklist still requires the existing opt-in and identity checks.
When submitting a search after opting out, automatic blacklist entries are
removed from the selection, while manual tag choices are preserved.
Only the active account's validated cache is exposed; an in-flight result
from a previous account or before restore cannot publish.
Home, searches, and tag browsing bind automatic exclusions to the validated
cache revision that supplied them, including an empty blacklist. The search
form passes automatic selections in a process-local handoff. Its regular
launch arguments contain only manual and local selections. If the launch
arguments still indicate a handoff but it is missing or its revision changed,
the result screen requires confirmation to search without automatic
exclusions. A form submission made with account tags off stays that way.
Editing or removing an automatic selection makes it
a manual choice for the life of that form, even if the blacklist refreshes.
A bare positive gallery ID opens that gallery directly as before; this is
a gallery lookup and does not use the tag filters.
Turning off account tags invalidates requests bound to that revision as soon
as the preference is saved. When the revision is no longer current, the home
feed rebuilds; other affected result lists discard the old results and offer
to repeat the search without online tags. If the user accepts, the result
screen can restore that search after recreation using only its portable
conditions, without saving account terms or loaded results. A search still
waiting for confirmation carries that requirement across recreation and does
not automatically apply a newer blacklist. Newly created bookmarks and
search plans from these queries omit automatic exclusions and retain explicit
search terms and local rules. An empty saved search still replays as a search;
it does not reload the home feed's filters.

If a running search loses its account session, it waits for sign-in to the
same account and a fresh blacklist before trying its current page again.
Switching accounts or turning off account tags returns to the confirmation
flow. Leaving the search discards the pending reload.

The tag list reads its cursor and copies rows in bounded batches on a worker.
Cached rows remain usable while a directory update is holding the database;
an uncached position waits asynchronously and cannot be edited before its
row loads. Changing the search or leaving the list discards pending results.
Account blacklist rows are cleared when their account or revision changes.
Their tap and long press open actions; removal requires an explicit
choice and confirmation. Detail and directory menus can add a block, while
removal stays in the online list. Commands retain account and restore generations.
An in-flight write keeps its reservation for that identity through an account
round trip. Its completion reconciles current server state before that identity
can expose another cache snapshot. Other accounts remain independent.
Confirmation feedback survives removal of the source list row.

**Ignore other tags** skips the local tag rules when browsing a tag. The
language filter and the separate **Use account tag preferences** setting
still apply.

Opening a gallery tag, a cover credit, or **View results** keeps the selected
site ID through refresh, sort changes, and pagination. With that tag as the
only effective condition, the app uses the site's tagged gallery listing and
its page count. Additional language, rule, or keyword conditions use search.
Search pages, including cached pages, must contain the selected ID even when
Match all search tags is off. Their page counts describe the server's candidate
results. A typed tag link resolves against the directory by name and type.
Links without a unique directory match use typed-name search.

Live tag browsing waits for the active account's validated blacklist before
dispatch when account tag preferences are enabled. If the initial sync fails,
the user can retry or continue this search without account exclusions. Both
choices keep the selected tag, sort, and page. Saved tag searches replay their
portable conditions.

Browsing a tag excluded by effective local or account filters stops before
dispatch and offers Edit this search. The editor keeps portable conditions as
chips and handles automatic account exclusions through the existing scoped path.
Choosing Include explicitly overrides that condition for this query. Browsing
and editing leave persistent rules, account blocks, and global preferences intact.

The results toolbar and search editor use the selected tag's display name.
The search button opens the editor with the browsed tag as the first removable
Include chip, with its localized type. The editor keeps the current sort and
other active conditions and opens with exact matching enabled for a known site
tag. Removing the chip or changing it to Exclude clears the browsed-tag context.
An excluded chip can still match by ID when exact matching is enabled. If a rule
excludes the browsed tag, the editor opens its condition selector so the user can
resolve the conflict explicitly.

The search editor shows explicit conditions separately from automatically
applied rules and suggestions. The exact matching switch appears below the
selected conditions when at least one explicit tag has a site ID. New drafts
start from the global strict matching preference, which defaults to off.
Clearing the search conditions returns the switch to that preference. Reopening
a saved search restores its explicit matching choice. Help expands inline below
the switch without changing the draft. When reopening a search, the editor shows its
carried-over conditions before the background tag lookup finishes. Suggestions
load for the current category and are reused when switching back to it in the
same editor. Custom suggestions appear first in their category and count
separately from built-in suggestions. Adding or removing a custom suggestion
edits the device's recommendation list. Tapping a suggestion edits the draft.
Manage lists custom and hidden suggestions, adjusts the built-in per-category
limit, or turns the card off. A zero limit hides the card and skips built-in suggestion reads; only the
search settings can re-enable it. The limit does not affect the current draft,
automatic rules, or manual tag entry. The filters card distinguishes
unrestricted fields from selected values and always shows the current sort
order. The toolbar toggles between
history and filters; a dot on the filter icon indicates explicit tag or range
conditions in the draft. Hiding
an automatic suggestion stores its typed tag identity on the device and clears
its explicit condition in the current draft. Undo restores both. Manage can
restore one or all hidden suggestions without adding any condition.
Hidden tags are still available through the tag picker. Hiding a suggestion
leaves persistent and account rules intact.

## Backups

Database version 42 adds an optional structured search to search plans. Backup
version 5 carries it and accepts older backups. Search snapshots with an explicit
matching mode use version 2. Existing version 1 snapshots remain readable.

Versions 4 and 5 carry tag rules with site ID, name, type, and status
(1 for Avoided, 2 for Accepted). Version 6 adds `blockingAction`
(0 for query exclusion, 1 for hiding, 2 for blur) to each `TagRules` row and
a `BlockingKeywords` section with `keyword` and `action` fields. Title
keywords support actions 1 and 2. Earlier backups restore Ignore as query
exclusion and have an empty title keyword set. `TagReferences` contains
`idTag`, `name`, `type`, and `count` only for tags referenced by saved
galleries and bookmarks. `TagViews` contains the local tag-manager view name,
type, query, and filter values. The backup excludes the full directory, its applied
revisions, and account blacklist data. Restore replaces the saved rules,
merges missing reference metadata, and keeps the installed directory and its
revisions. An authoritative catalog can subsequently correct a provisional
reference. Undo restores the previous rules and library references; any
additional public metadata acquired during restore stays cached. The account
cache must be revalidated after a restore operation. Attached account
overrides stay on the device and are reconciled on the next successful
account refresh.

Version 3 and manifestless legacy backups use the old combined `Tags` rows.
Restore reads their valid local rules and needed reference metadata, ignoring
the legacy online flags and unrelated directory rows. Invalid tag data or
duplicate identities abort the database restore. An invalid backup cannot
partially replace the rules. The database upgrade preserves public metadata,
local rules, and library references, and discards legacy account flags.

## Independent rule transfer

The standalone rule document uses `schemaVersion: 2` and has `rules` and `keywords`
arrays. Each tag row carries `idTag`, `type`, `status`, `name`, and `blockingAction`.
Each keyword row has `keyword` and `action`, with the same action codes as full
backups. The app still accepts schema 1 with tag rows only and defaults their
Ignore rules to query exclusion. The transfer contains standalone device rules.

The importer bounds the UTF-8 document at 2 MiB, 10,000 tag rows, and 1,000
title keyword rows. It rejects unknown fields, duplicate tag IDs or keyword keys,
invalid labels, unsupported types or actions, and type
conflicts. It previews additions, updates, unchanged rows, and conflicts before
writing. Merge keeps unrelated rules; Replace clears all local rules first.
Either mode commits in one SQLite transaction, enforces the existing rule
limit, and leaves the previous rules unchanged if validation or the write fails.
Settings exposes the transfer as an offline action. Export writes the current
rules as JSON. Import reads and validates the complete file before showing the
preview; choosing Merge or Replace then applies the selected mode in the
background and reports the result once.

## Directory refresh

The upstream feed currently exposes an integer revision and a JSON array of
`[id, canonicalName, count, typeId]` rows. The app downloads the payload to a
private temporary file before starting the database transaction. It checks the
revision again after downloading because the upstream paths are mutable. The
legacy protocol has no digest that binds the revision to the payload.

Debug and release builds default to the signed NReader catalog manifest. A
build can set the Gradle property `nreaderTagCatalogManifestUrl` to override
that source; an explicit empty value selects the legacy upstream feed. The
client rejects unsigned NReader manifests. See
[catalog distribution](tag-distribution.md) for independent revisions,
integrity checks, and publishing procedure.

Directory payloads are limited to 16 MiB and 250,000 rows. They must contain at least
50,000 rows covering all seven known types. A canonical name must fit in the
site's quoted query syntax. Invalid fields, duplicate IDs, type conflicts,
cancellation and database errors reject the import. Rows and the
applied revision are committed together. Equal or older revisions do not
replace the directory. The importer reads and validates the input before
taking the app database writer lock. It rechecks the source revision and
checks for conflicts with installed metadata inside the transaction, then
merges the validated rows in batches. Unchanged authoritative rows are left
alone. A newer revision is still recorded when its rows are identical.

Remote checks share one WorkManager job. A successful check is cached
for seven days. Failures retry a bounded number of times. Existing directory
rows and rules are usable without network access.

## Format evolution

The SQLite database version is a monotonically increasing schema version.
Database upgrades must preserve the meanings of site IDs, local rule states,
account ownership, catalog source revisions, and installed locale revisions.
When a schema change alters storage, add an ordered upgrade and a migration
regression that checks both retained data and the new constraints. A destructive
database downgrade is not a supported migration path.

Serialized formats carry their own versions: translation packs use
`schemaVersion`, and portable backups use their manifest version. A change that
cannot be read under the current contract requires a new format version and an
explicit reader path; do not silently reinterpret an existing field. Keep the
current full-snapshot pack behavior and backup ownership boundaries unless a
new format deliberately specifies otherwise. Development data does not require
a long-term compatibility path, but every in-repository format change still
needs a deterministic fixture and a documented version.

A failed database upgrade leaves the previous schema version and data intact.
The migration regression reopens a version 23 database after an injected SQLite
failure, then retries the upgrade after the failure is removed.

## Device-scale benchmark

`TagCatalogDeviceBenchmarkTest` uses the isolated benchmark app. Most cases use
a separate file-backed SQLite database in its private cache. Choose one method
with the `Class#method` syntax: `importsBundledCatalog`,
`importsFullCatalogTranslationPack`, `queriesInstalledAliases`, or
`upgradesLargeVersion26AliasTable`. The upgrade case deletes and recreates the
benchmark app's main database and refuses to run outside the benchmark package.
Each case logs setup and measured phases separately. Translation data is
generated from the bundled catalog and checked against the normal pack size
limit. No phase uses the regular app's database or a live translation source.
Run it on an attached API 26+ emulator or device with the isolated
`tagBenchmark` variant, whose APKs are kept out of the release archive:

```powershell
.\gradlew.bat :app:assembleMinApi26TagBenchmark :app:assembleMinApi26TagBenchmarkAndroidTest
# Use the numeric ID reported by pm create-user below.
adb -s $serial shell pm create-user NReaderTagBenchmark
adb -s $serial shell am start-user $benchmarkUser
adb -s $serial install --no-incremental --user $benchmarkUser app/build/outputs/apk/minApi26/tagBenchmark/app-minApi26-tagBenchmark.apk
adb -s $serial install --no-incremental --user $benchmarkUser -t app/build/outputs/apk/androidTest/minApi26/tagBenchmark/app-minApi26-tagBenchmark-androidTest.apk
adb -s $serial shell am instrument --user $benchmarkUser -w -r -e class 'com.theskyc.nreader.async.database.TagCatalogDeviceBenchmarkTest#importsBundledCatalog' com.theskyc.nreader.tagbenchmark.test/com.theskyc.nreader.TagBenchmarkRunner
adb -s $serial logcat -d -s TagCatalogBenchmark:I
adb -s $serial shell pm uninstall --user $benchmarkUser com.theskyc.nreader.tagbenchmark.test
adb -s $serial shell pm uninstall --user $benchmarkUser com.theskyc.nreader.tagbenchmark
adb -s $serial shell pm remove-user $benchmarkUser
```

Set `$serial` from `adb devices`, and wait for the temporary user to start
before installing the packages. Keep the test app off the owner profile.
Use the equivalent `minApi28` paths for API 28+ builds. Benchmark output is
logged under `TagCatalogBenchmark`; results are device- and workload-specific.
The test reports import duration, first and warm alias-query timings, and
SQLite journal mode, synchronous setting, and page count. The first query
runs after import in the same process and is not a cold-start measurement.
The upgrade case times opening a version 26 database containing 172,060 synthetic
aliases and checks the upgrade, revision, sample alias, rule, account blacklist,
and indexes. Measurements are observations, not performance limits.
On an API 28 emulator, one such run took 381 ms; physical-device startup,
storage exhaustion, and power-loss behavior were not measured.
The test does not measure peak memory, battery use, UI input-to-render latency,
process-death recovery, or reviewed production translations. Do not compare
numbers across devices as a release threshold without controlling hardware,
thermal state, and data revision.

## Offline first-launch check

The Tags step in first-launch onboarding shows three original tags paired with
illustrative translations. The English interface labels the example as
Simplified Chinese. With an online translation source configured,
the optional online browser opens over onboarding and uses the same pack list,
download confirmation, and installation flow as Settings. Closing the browser
returns to the Tags step. Users can finish onboarding without installing a pack.

The ordinary debug application also needs a runtime check because the
benchmark application deliberately skips production startup. Use a disposable
API 26+ emulator or a temporary Android user, install the matching debug APK,
disable Wi-Fi and mobile data, and launch the application. After the first
startup, force-stop and relaunch it before checking the tag manager. The
database must contain the bundled catalog revision and the tag page must show
catalog names while the device has no default network.
Check the active default network before launching and again during the check;
do not assume that `svc` succeeded just because the command returned. On the
API 26 emulator below, disabling Wi-Fi as the shell user did not take effect.

For a disposable API 28 AVD, the check can be recorded with:

```powershell
adb -s $serial shell svc wifi disable
adb -s $serial shell svc data disable
adb -s $serial install --no-incremental -R --user 0 app/build/outputs/apk/minApi28/debug/app-minApi28-debug.apk
adb -s $serial shell am start -W -n com.theskyc.nreader.debug/com.maxwai.nclientv3.components.launcher.LauncherReal
adb -s $serial shell am force-stop com.theskyc.nreader.debug
adb -s $serial shell am start -W -n com.theskyc.nreader.debug/com.theskyc.nreader.TagFilterActivity -d https://nhentai.net/tags/
```

At revision 43, the check is complete when the installed database reports schema 27,
bundled revision 43, and 86,030 catalog rows, and the live tag page displays
an expected catalog name such as `glasses`. Record the Android API, flavor,
network state, and whether the database was empty before launch. This is a
runtime smoke check rather than a release performance threshold.

On 2026-11-23, a fresh MinApi26 debug install on an API 26 emulator started
with no default network. After force-stop and relaunch, its database contained
schema 26, bundled revision 43, and 86,030 rows. The tag page displayed
`glasses`, and searching for it returned `glasses` and `sunglasses` with no
default network. The test app was removed and the prior network state restored.

On 2026-11-23, the isolated benchmark imported bundled revision 43 with
86,030 rows on an API 26 emulator in 3,686 ms. This measures one benchmark
import and does not establish the first-launch UI or network state.

To check database contention, run
`com.theskyc.nreader.async.database.TagImportContentionTest` with the same
runner and a fresh benchmark app installation in a temporary Android user.
The test opens a file-backed database through the application's database
helper. Separate cases pause the catalog or translation input and verify that
a tag read and local rule write finish before the installer resumes. A third
case holds a small catalog transaction immediately before commit.
It reports under `TagImportContention` whether an independent tag read and
local rule edit can finish while the transaction is held. It then verifies
that the new canonical row and the saved rule both survive. This isolates
database waiting from file size and does not measure UI latency.

`com.theskyc.nreader.async.database.TagListReadContentionTest` uses the
same runner and isolation with a 36,000-row synthetic tag category. It
compares the default database configuration with test-only WAL, using the
same search query as the tag list. It measures both a new list read and a
move beyond an already loaded cursor window while the catalog transaction
is paused. It records the journal mode, synchronous setting, first window
size, and whether each read completed during the observation window. After
commit it verifies the catalog name and the last list row. It does not
measure interactive scrolling, power-loss durability, or the performance of
real translated names, and does not change the production journal mode.

For process-death checks, build the matching target and instrumentation APKs.
Run `scripts/test_tag_process_recovery.ps1` with `-Flavor MinApi26` or
`-Flavor MinApi28` and one of these scenarios. When several devices are
attached, pass `-Serial` with the exact ADB device serial:

- `-Scenario CatalogTransaction` stops the process after catalog rows and
  revision are written but before SQLite commits. Restart checks the previous
  revision, rows, and local rule, then retries the import.
- `-Scenario TranslationStaging` stops the process while the downloader is
  waiting for the rest of a synthetic HTTP response. Restart checks the
  previous translation and rule, then retries the digest-verified download
  and checks that the partial file is removed.
- `-Scenario TranslationTransaction` stops the process after the translated
  name, alias, revision, and change generation are written but before SQLite
  commits. Restart checks the previous translation, generation, and rule and
  the absence of a stranded prepared pack, then retries the import.

Each run installs the benchmark packages for its own temporary Android user.
It uninstalls them for that user before removing the user. The driver checks
that the process that reached the stop point is alive before force-stop and
gone afterward.
Connect exactly one device that supports secondary users and does not
already have either benchmark package installed. Run one scenario at a
time. The driver does not replace existing packages. The instrumentation
runner skips normal application startup and its scheduled background work.

The staging scenario uses a synthetic response. These checks do not
simulate a network interruption over TLS or a device power loss.

`scripts/test_tag_rebuild_process_recovery.ps1 -Flavor MinApi26 -Serial emulator-5560`
checks translation-key rebuild recovery on a dedicated
`NReader_Tag_Validation_API26` or `NReader_Tag_Validation_API28` AVD in its
owner profile. Build the corresponding benchmark and AndroidTest APKs first;
the script refuses to replace existing benchmark packages and removes its own
installations. The setup uses real WorkManager to fail the second batch after
the first checkpoint commits. The host kills that app process while its retry
is queued, launches a benchmark-only probe through the normal application
startup, and checks that the same work succeeds in a new process with its keys,
alias, revision, rule, and account blacklist intact. It checks logs on both sides
of the kill to reject a rebuild completed by the old process.
On 2026-11-23 this passed on an API 26 emulator. The test explicitly relaunches
the app; it does not prove unattended scheduling after process death, force-stop,
interruption during a database transaction, device power loss, or behavior on a
physical device.

Run `com.theskyc.nreader.async.database.TagImportStorageLimitTest` with the
same runner and a fresh benchmark installation to exercise SQLite's
out-of-space rollback. It lowers the maximum page count on a private test
database, verifies that directory and locale installs fail without replacing
previous data or local rules, then raises the limit and retries. The fixture
does not fill device storage or test failure to write the scratch file.

The host test `TagTranslationCatalogTest` separately injects an I/O failure
after a partial write to the private prepared-pack file. It verifies closure
of the input and scratch channel, preservation of both installed locales and
the local rule, and successful retry at the same candidate revision. This
does not simulate a full Android storage partition.
