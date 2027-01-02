# State and reading contracts

NReader modifications by TheSkyC (2026); see NOTICE.

## Contextual gallery reading

Short saved-search and search-history menus share their overflow and long-press
actions. They anchor inside visible window bounds when all wrapping rows fit,
otherwise they use a scrollable sheet. Rebinding, scrolling the anchor, or
stopping its host dismisses the menu. Opening-touch release does not select a row.
Tapping a search-history row opens results directly using the saved query, tags,
ranges, and sort order. When the saved search uses account rules, replay uses the
active account's current rules and preserves the saved manual choices.
The row menu keeps Edit before searching, Copy search text, and Delete in that
order. The menu title matches the history row title, even without search text.
Advanced history rows show a single line of localized filter conditions and
count any conditions that do not fit. New records keep tags in the order
they were selected. Repeating the same search moves the record to the top and
uses the latest selection order. A preference to use account rules does not
split the history when neither search applied those rules. Editing a row opens
the full search.
Search-plan pin commands change only the pinned column, and editing a plan
does not overwrite its pin. Menu writes retain the bound plan's restore generation
and validate it after acquiring the database writer.

Long presses on online gallery cards open a scrollable action sheet. The card
still opens details on tap, and its favorite/download badges keep their own
shortcuts. The sheet uses the title without fetching or revealing a cover.
The page count uses a single line when it fits. The primary reading action
updates in place. When progress is available, the sheet shows the saved page
and offers a separate action to start from the beginning. An unavailable
progress snapshot also offers that action. With no saved position, Start
reading is the only reading action and no space is reserved for a second row.
Online actions retain the account identity and generation captured when the
menu opened. The sheet shows the confirmed online favorite action immediately
when the current account has a fresh cached state. Otherwise it checks the
state on open, offers a retry if the check fails, and shares successful results
with cover badges through the account cache. Checking the state keeps the sheet
open. A successful add or removal dismisses it, and a failed change leaves it
open so the user can recover.

Reading from a card prepares automatic progress and a usable page source before
launching the configured reader directly. Dismissal cancels preparation and its
subscription to shared detail requests. No loading activity is added to the
back stack. A progress read failure is distinct from no saved position; users
can retry or explicitly start from the beginning. A local copy is preferred,
but a missing target page requires an explicit online or local recovery choice.
The saved page and within-page offset are passed together. Preparation and
opening a menu do not write progress. Submitted favorite changes finish and
notify model observers even if their original sheet has closed.
Direct prepared launches set the application-namespaced `.PREPARED_SOURCE`
extra. Its explicit `.DIRECTORY` value, including null for online reading,
takes precedence over a local folder embedded in gallery metadata after
recreation as well. Other reader entry points retain their existing fallback.

## Local card and task actions

Downloaded cards keep long-press selection. Selection owns the full card,
including nested badges, for touch, keyboard focus, and accessibility. Leaving
selection restores ordinary controls. Download progress rebinds keep the menu
open while its exact task instance remains bound; replaced tasks cannot receive
commands through an older menu.

File inspection and repair previews run off the main thread. Closing the sheet
cancels inspection and its metadata subscription. Starting repair is a separate
command, bound to the inspected directory identity and task-store generation.
Enqueue and page publication revalidate that identity. A healthy page appearing
after inspection, including another supported extension for the same logical
page, is retained. Stop continues to offer Undo, and file deletion keeps its
existing confirmation.

## Contextual page actions

The single-image viewer opens a cover, avatar, or page preview independently
of reader progress. Save and Share export the encoded source shown by the viewer.
Images save to Pictures on API 29 and newer. Android 8 and 9 use the system
file picker. A thumbnail-only image identifies its exports as previews.

Detail previews and all reader modes share page actions with a one-based page
label. Previews and reader pages expose actions through long press and the
accessibility long-click action; pressing a reader image targets that pane.
Continuous-reader movement, pinch entry, double taps, and recycled rows cancel
pending long presses. Opening page actions stops automatic scrolling and does
not restart it on dismissal.

The menu captures the gallery, logical page, restore generation, and page source
before editing or requesting storage permission. Bookmark lookup does not wait
for image decoding. Add/Edit writes only `ReaderBookmarks`, with the restore
epoch checked after acquiring the database transaction. The legacy single-page
marker and automatic progress remain independent. A submitted bookmark write
finishes after dismissal, without dismissing a newer editor.

Save and Share copy the encoded original, retain the gallery/page in unique
filenames, and honor the cache-only network policy. Remote
originals use the full-size URL even when previews use thumbnails. An explicit
local source is never silently replaced with an online image. File attributes
are captured off the main thread and checked before and after export; reopening
after Retry uses its refreshed local slot. Rotation affects only the renderer.

The sheet owns reads and export work until it closes. Sharing requires a current,
visible session and a resumed host. Permission completion resumes only the
request that still owns the workflow, using its captured page. If activity
recreation loses that source snapshot, permission completion reports that the
page is unavailable and requires a fresh selection. It cannot export a later
current page. Initial bookmark lookup cannot replace an action's error message.

## Gallery title and comment actions

Gallery card credits open the existing typed artist or group search. A card with
multiple credits offers a picker. Missing credits use the localized unknown
label in the same metadata row.

The language flag and gallery ID sit below the cover. They share a row when
there is room and stack when the ID needs more space. The ID remains tappable
to copy it. When collapsed, the title uses the space beside the cover and its
metadata and ends with an ellipsis if it does not fit. Tapping the title expands
it in place. The lines beside the cover keep the same width and wrapping; the
remaining lines use the full width below the metadata. Tapping again collapses it.

Long-pressing the title beside the cover selects the word under the press.
If the title is truncated, it expands in place and keeps the press active so
readers can drag to extend the selection before lifting their finger. The
system selection handles and Copy action let readers copy any part of the
title. Dismissing selection leaves the title expanded so it can still be
collapsed with a tap.

Long-pressing the toolbar title opens its action menu. Copy title always applies.
Copy gallery ID appears for a gallery with a server identity, and Share link
appears when the detail supports the existing share flow. Copy commands change
only the clipboard and report through the existing feedback channel; opening or
dismissing the menu leaves gallery, download, and reading state untouched. Both
the toolbar and comment rows expose their long-press action by name.

Comments use a compact header with a circular avatar, author, date, and
comment actions. The selected posting account's comments show a Me marker.
The body uses the full list width and keeps tap-to-expand. The three-dot button
and long press open Copy full comment, plus Delete comment for the posting
account where the host permits deletion. The comment and
its position are not captured when the menu opens; a confirmed removal uses the
comment at its current list position. The menu captures the account identity and
generation, and Delete rechecks both, plus the current ownership rule, before it
writes. A changed account requires a fresh menu and reports the existing
account-changed state. Gallery detail routes deletion through its composer;
other comment hosts keep the existing delete request.

## API request limits

Search, gallery-list, random-gallery and gallery-detail requests use separate in-process
sliding-window estimates for their documented per-IP quotas. Gallery IDs share one detail
bucket. Anonymous and authenticated requests share each operation's local
history, with the appropriate limit for each request. Overlapping identical
list requests remain coalesced before reaching the limiter. When the local
window is full or the server returns HTTP 429, the request returns a rate-limit
state rather than waiting on a network thread. A valid server `Retry-After`
is a minimum wait; invalid or absent hints use a conservative fallback.
For the first policy window after the process initializes the limiter,
each covered operation also limits requests
to half of the applicable quota, rounded down with a minimum of one. The reduced
budget expires at the end of that startup window; requests already sent remain
in the normal sliding-window history. This reduces a restart burst but cannot
reconstruct previous traffic or a server deadline.

The reviewed limits and their OpenAPI baseline are packaged from
`app/src/main/assets/api-rate-policy.json`. `openapi_version` records the
official specification revision reviewed by the app; `rate_limit_source_version`
records the revision whose published rate-limit descriptions supplied the
retained limits. When the current upstream description omits those limits, the
policy may retain the older source version while advancing the reviewed
baseline. The app validates that policy before the first covered request; a
missing, malformed, or unsupported policy prevents covered requests rather than
sending them without limits. Updates to the upstream specification are reviewed
and shipped with the application; they are never applied directly from the
network.

An API version check may fetch only the fixed official OpenAPI document, using
an independent client without account credentials or cookies. It rejects
redirects, oversized or malformed documents, and invalid version fields. The
returned version is informational and cannot change the packaged policy. A
version difference alone does not establish application incompatibility.
Settings show the bundled baseline and policy version, the check state, and the
last successful version and device time. Repeated checks while one is running
share that operation. The operation survives configuration changes and is
canceled when the settings screen is closed; failures retain the previous
successful result. A future last-check time is flagged as a possible clock change.

Maintainers can run `python scripts/check_api_rate_policy.py` to fetch the
official OpenAPI and compare its covered limits and version with the reviewed
policy. `--spec <path>` checks a local fixture; `--validate-only` validates the
packaged policy without accessing the network. The comparison prints the
relevant upstream description and a candidate diff; a difference or an
unrecognized description requires human review and does not edit the policy.
When every covered operation omits the published rate-limit section, the checker
reports `rates_unpublished` for review and retains the packaged limits instead of
treating them as absent or unlimited. Partially published or malformed rate-limit
sections remain unrecognized-rule failures. If review accepts that state, advance
`openapi_version` while keeping `rate_limit_source_version` at the revision that
supplied the retained limits.
When accepting a rate-limit change, update the policy version and review date,
set `rate_limit_source_version` to the revision that supplied the reviewed limits,
verify the source contract, and run the policy and limiter tests for both Android
flavors.
The scheduled API policy workflow records a bounded, unreviewed comparison in
`docs/api-policy-candidate.json` and uploads it with the structured report when
it detects a version, rule, description, or rate-limit publication change. The
run emits a warning and marks the summary as requiring manual review. A missing,
malformed, or inconsistent checker result fails the workflow and is identified
in the summary.
Use the candidate as evidence for a manual review change, then remove it when
incorporating an approved policy update. The workflow never changes the
packaged policy or its review date. It runs on the default branch and supports
manual dispatch.

This is a per-process estimate, not a guarantee that the server will accept a
request: other applications, devices, or a shared network can consume the same
quota. Other API operations and image CDN requests are not covered by these
limits. The estimate is not persisted across process restarts.

An API operation returning HTTP 403 does not invalidate the saved API key:
the rejection can describe operation-specific authorization rather than an
invalid credential. HTTP 401 still marks the current key as invalid; identity
generation checks prevent a stale response from changing a replacement key.

Page download retries retain their deadline in the task store and wait through
delayed work, freeing the download worker for other tasks. The automatic retry
attempt limit is unchanged. Automatic backoff includes bounded random jitter;
a valid server retry hint or a rate-limit delay returned by the API request
layer remains a minimum wait. This deadline is retained even when the attempt
limit is reached; a manual retry before it remains
queued until it expires. A metadata attempt blocked by the local limiter before
any network exchange does not consume the task's retry budget; a previous
exchange in the same call keeps the attempt charged. Paused and canceled tasks do not resume from a stale
wake-up. A retry hint observed as a request finishes while its task is being
paused or stopped by the system is retained before that task can resume. If a
retry deadline cannot be represented, the task fails without
automatic or manual retry and offers an explanation and the option to stop it.
Undoing a stop restores a pending retry deadline and its attempt counts, including
an unrepresentable deadline, so undo cannot send a request before the wait ends.
When a stopped request has already received a retry hint, its cleanup completes
before undo restores the task, allowing that hint to be included in the wait.
During a process lifetime, a retry with verified clock identity uses elapsed
time. On restoration within the same installation and boot, its recorded elapsed
deadline remains authoritative. After a change of boot or installation, the
full recorded delay starts again and is saved before a retry can be sent.
Records without verifiable clock information stop safely and offer an
explanation and a stop action. This includes tasks restored from portable
backups and older records without clock evidence.

The task database records local retry-clock fields when the installation identity
and boot count are available. They are excluded from portable backups, so older
app versions can still read exported download rows. A portable backup therefore
does not carry the clock evidence needed for the verified recovery path. Import
also discards any such fields supplied by a backup, because a portable file
cannot establish that its monotonic-clock data belongs to the current device.

Download workers wait for the persisted queue to be loaded before selecting a
task. Queue loading is performed once per restore generation; a backup restore
invalidates the previous queue before the new generation is loaded. Failure to
load the queue causes the worker to retry instead of reporting completion.
Before a new task is persisted, enqueueing also registers a delayed recovery
wake; if registration fails, the task is not added. The wake remains available
to reconcile the queue if the ordinary worker is not successfully scheduled.
Before processing queued tasks or reconciling waits, a worker registers a delayed
recovery wake. Successful reconciliation cancels its own wake; interruption or
failure leaves it to recheck the persisted queue. This narrows the crash window
between saving a retry deadline and scheduling its normal wake. Android may
delay work or prevent it after force-stop; it is not an exact timing guarantee.
When the system stops a running download worker, its active task is requeued;
a task explicitly paused or canceled by the user retains that state. A stop
before task activation prevents the selected task from starting a new request.
An attempt reserved before a metadata or page request is recorded locally. If
the process exits before its result is recorded, queue recovery returns that
reservation to the attempt budget and saves the recovered state before sending
another request. Portable backups exclude this local in-flight marker and export
the attempt budget as if an unfinished reservation had been returned.

## Reading positions

- Gallery details, page previews, and comments are separate tabs. The details
  reading action opens the paged reader directly. The preview retains the
  existing single-column continuous reading mode and its offset restoration.
- The Details tab keeps reading and recovery actions in one row. With a saved
  position, Continue reading opens the saved page and offset, and Start from
  the beginning opens page 1. The row shortens the resume label before moving
  secondary actions into a menu on narrow layouts. The inline Material 3
  loading indicator uses the theme primary color during initial loading and
  the button foreground color when cached pages can still be opened. When a
  refresh fails, readable cached pages remain available. When details cannot
  load, Retry becomes the primary action and a discovered download can be
  opened from the same row. The toolbar overflow keeps the failure reason available.
- Cached gallery details display the tags in the order saved by the last
  successful detail refresh. Older cached details use the local tag counts,
  highest first, with tag ID breaking ties until an online refresh saves the
  order.
- Horizontal gestures drag between adjacent tabs and settle on release. A touch
  during settling holds the tabs and indicator in place. Dragging continues from
  that position, and a tap resumes the interrupted animation. Nested horizontal
  galleries, zoomed images, and system back gestures retain priority when
  starting a swipe. Tab selection and each page's scrolling state remain
  independent.
- In the paged reader, touching an image during an animated zoom holds its
  current scale and position. Dragging and pinching continue from that point.
- In single-page paged reading, a tap on a previous or next zone moves the
  visible area across the current image when more of it lies in that direction.
  Each step keeps a strip of the previous view visible, then stops at the
  image edge. Another tap in that direction turns the page. Horizontal steps
  follow the reading direction. Vertical steps move up for the previous zone
  and down for the next zone. This also applies when the initial scale leaves
  part of the image outside the viewport. The center tap still controls the
  reader UI, and buttons and keys turn pages directly.
- Paged reading has a boundary screen on either side of the gallery. Swiping
  past the first or last page or spread shows the corresponding message, and
  swiping back returns to the adjacent content. Boundary screens do not count
  toward page numbers, previews, bookmarks, or saved reading positions.
  The selected content loads when its fragment becomes active, even if the
  pager created the view after selecting its position.
  Tap zones work while a page is loading or showing a load error. The Retry
  button still retries the image on that page.
- Continuous reading reveals a compact boundary message while the reader drags
  past the first or last image. Dragging back hides the message, and releasing
  the drag springs back to the content. Fling and automatic scrolling stop at
  the content edges. The last page uses its measured height, and the boundary
  reveal never affects saved page offsets.
- Continuous reading scrolls to the target page when using tap zones, navigation
  keys, or a nearby page selection. Instant page turning and the system setting
  to disable animations both skip the scroll animation. Distant jumps and
  position restoration go directly to their destination. Touching the comic
  during a page turn stops the scroll at its current position.
- Continuous position restoration keeps the requested page and offset available
  for saving while the image loads. Automatic focus recovery during layout or
  after a dialog preserves this position.
- New reader sessions open with their controls hidden. Recreation keeps the
  current visibility. A center tap can reveal hidden controls in every mode.
  Continuous auto-scroll starts with the controls hidden. Single taps toggle
  them while it runs. Manual movement, zoom, or explicit navigation stops it.
  The standard speed uses the previous fast speed of 220 pixels per second.
- The first reader session shows the tap-zone preview once per app settings
  profile, after a page is laid out. Show tap zones in the reader's Controls
  settings opens it again on demand. It shows how single taps work with controls
  hidden and uses the current layout and reading direction. Switching between
  paged and continuous reading shows it again once after leaving settings and
  returning to reading. The settings stay open while choosing a mode. No
  automatic preview appears if the reader switches back before leaving, has
  already previewed the selected mode during that settings visit, or only
  changes the paged swipe axis. The diagram has no visible heading or persistent
  close button. In continuous reading, it covers the viewport, including the
  gaps between pages.
  The first preview has a brief instruction at the bottom; when there is no
  page to tap, a text action remains available. On the comic, a swipe can turn
  pages or scroll normally, and a single tap in an active page-turn zone
  performs the indicated action. Either continues reading and dismisses the
  preview without reopening settings. Single taps on the comic outside the
  page-turn zones and preview labels only dismiss it, as do system Back and
  the accessibility close action. Closing a manual preview without navigating
  returns to the same settings position.
- A gallery detail screen preloads the first comments page when network policy
  permits. The comments tab shares that request and its result. The list area
  shows initial loading, empty, unavailable, offline, and error states. Page
  loading and retry appear in the footer and preserve the visible comments.
  Refresh replaces the loaded pages together and restores the visible comment,
  its offset, and expanded comments by ID. A confirmed post is inserted and
  revealed using the comment returned by the service. Comment publishing uses a separately selected saved
  username/password account; browsing and online favorites keep their selected
  account. The composer places the account avatar and its switcher at the start
  of the editor. Guests, API-key-only users and expired accounts see the
  applicable account action in the composer. Switching restores that account's
  own draft. Progress, validation, and results use the floating feedback box.
  Failed or uncertain submissions retain the draft and are not automatically
  retried. Removing an account prevents further writes with it.

- Site gallery IDs identify automatic positions. Unknown local IDs are excluded
  until a stable local identity model exists.
  Local numeric ID markers accept one through nine digits, including legacy
  six-digit markers; folder names do not establish a site identity.
- `Resume` retains its released meaning: an explicit, one-based page bookmark.
- Database version 14 adds `ReadingProgress` without changing existing tables
  or rows. Its page is one-based; scroll offset is a nonnegative fraction of the
  page height, clamped below one. Paged reading stores offset zero.
- Automatic positions are saved after page selection, idle scrolling and before
  leaving the reader, through a serialized background writer. Only single-column
  reading saves scroll positions; thumbnails and gallery details do not count.
- Opening a gallery offers Continue separately from the manual bookmark. Explicit
  page links and thumbnail taps take precedence over an automatic position.
- Viewing details, opening a page or reaching the last page never assigns a
  custom reading status. Completion remains a deliberate user action.
- A missing or out-of-range position falls back to a valid page. Saved activity
  state takes precedence when Android recreates an active reader.

## Gallery browsing navigation

Home opens the navigation drawer from its toolbar. Child gallery browsing
screens show a back arrow. In screens with inline search or batch selection,
the arrow takes the same action as system Back. It closes inline search, exits
selection, or returns to the previous screen when the list is in its normal
state. A touch on the Downloads toolbar lets the tapped control handle the
interaction before any outside-tap search dismissal.

Downloads keeps the shared gallery card margins when switching between normal
and selection modes. The selection overlay follows the card bounds. Downloaded
galleries and active tasks display the language available in their metadata.
The downloads list distinguishes an empty folder, an empty search or filter,
and a folder it could not read.

## Database and backups

History repairs missing credits and language when affected entries are visible.
A verified tag snapshot records genuine absences as complete. Legacy snapshots
with missing metadata remain eligible for recovery through matching local
metadata, the scoped detail cache, or online details when policy allows.

History stores author, group, language, and the original page total with each
entry when available. A confirmed empty tag list and a known page total are
tracked independently. Metadata updates preserve the entry's opened time.
Clearing, reopening, or restoring history invalidates callbacks for the
earlier entry. History loads saved gallery records and matching download
metadata in the background, followed by the current source and account's
detail cache. If data is still missing and the network policy permits it,
history requests detail metadata through the shared loader. A matching local
page can supply the cover offline. Only an explicit total in download
metadata can fill the original page count.

Favoriting a card saves its available artist, group, and language tags along
with its thumbnail and page total. Local favorites can fill gaps from
matching history and downloaded metadata or from a detail that has already
loaded. The operation preserves the favorite's membership, date, and
previously stored gallery data.

Database version 41 adds the optional page total to existing history rows.
Backups keep the existing History column names and carry known totals in an
optional HistoryPageTotals section. Older importers can skip that section
while restoring History. Backups without the section restore unknown totals.

Database version 43 adds an optional tag order to cached gallery details.
Portable backups keep the existing Gallery columns and tag references.

Upgrading version 13 preserves favorites, history, downloads, bookmarks, tags
and custom statuses. Older supported migrations still run in order. Initialization
must not query tables before their migration has created them.

New backups include automatic positions. Legacy backups without this table remain
importable; replacing the database clears automatic positions absent from the
backup. Database restore is transactional, including failures and invalid rows.
Unknown future tables are skipped. This is backward compatibility for existing
data and backups; an older application cannot be assumed to understand new data.
After successful restore, the in-memory custom status catalog is reloaded from
the committed database. A failed archive leaves both the database and catalog
unchanged. Orphaned status references fall back to the default status.
For local tag rules, gallery and bookmark tag references, and the account cache,
see [the tag backup contract](tags.md#backups).

Backup preview and import reject duplicate ZIP entry names and archives with more
than 128 entries or names longer than 1024 characters. Database data is limited
to 64 MiB, the manifest to 64 KiB, and each preference entry to 16 MiB after
decompression. Unknown entries remain compatible up to 16 MiB in total. These
limits apply before restoration; they do not guarantee that every structurally
valid preview can be imported, since row and preference validation also applies.
Skipped database JSON values may contain up to 64 nested arrays or objects;
deeper values are rejected in both preview and restore. The same limit applies
to unrecognized fields in a backup manifest and to nested fields in restored
download-task metadata.

Before a successful archive import, a cache snapshot captures portable database data,
Settings and ScrapedTags in a single file published by an atomic rename. Existing
multi-file snapshots remain readable. Restoring it verifies and reads the complete
set before changing state, then replaces those preference sets, including removing
keys added after the snapshot. Downloaded files are not included. Cache eviction or a
30-day expiry can make the snapshot unavailable; it is not a substitute for an
exported backup. Database and preferences are separate storage systems and cannot
be committed atomically together across process or device failure.

PDF and ZIP export workers check for stops while processing and before publishing.
PDF image streams use an app-cache scratch file so that completed pages do not
accumulate as decoded images in memory. Export requires enough free cache and
destination storage; an individual page still needs to be decoded in memory.
When stopping wins before publication starts, temporary output is discarded; a
publication already in progress may finish. Abrupt process termination can leave
temporary or reserved files, and automatic recovery of those files is not promised.

## Local and personal state

Favoriting a loaded online list card stores its available summary locally without
a network request. Summary-only records preserve their page count and thumbnail,
but do not contain page URLs. Opening or downloading such a favorite requires a
successful detail fetch; complete existing records are not replaced by summaries.

Existing search bookmarks retain the complete query encoded in their saved URL,
including tag and range terms, rather than adding the current default filters
when reopened. Sort and page are restored separately. Home bookmarks restore the
saved sort and use the current Home filters.

An otherwise empty recent listing uses the browse endpoint. For an otherwise
empty popular listing, the API requires a nonempty search expression, so the
request uses `favorites:>=0`. The expression is not added to the editable query
or stored in bookmarks or plans. Saved queries from prior versions are kept
verbatim because the old generated term cannot be distinguished from typed text.

Database version 17 adds an independent search-plan table with stable row IDs,
names, complete queries, sort, page and pinned state. Existing URL-keyed
bookmarks remain intact. Plans are included in backups; restoring a legacy
backup clears plans absent from it.
Search results can be saved under a name and opened from the bookmark screen.
Plans can be edited, copied, pinned, shared as search links, or deleted after
confirmation. Sharing includes the query, sort and page, not the private name.
Opening a search link preserves its encoded query without adding local default
tags. A shared popular search can carry an explicitly empty query. Missing,
invalid or nonpositive page parameters fall back to page one.
Reopening a search in the editor keeps its portable query, tag conditions,
ranges and sort. A new editor submission starts at page one. Older saved
queries keep their encoded search terms in the keyword field.

Favorite search query, page, sort and search expansion survive activity recreation.
Collapsing search retains its query; clearing text explicitly while expanded resets
it. Favorite and tag queries run in the background. Only the latest requested
query may publish, and its cursor is closed on replacement or view destruction.

Local files, favorites, manual reading status and automatic position are separate
facts. A directory alone never proves a complete download. Completion requires
known expected page count and a readable, nonempty image for every expected page.
Missing pages mean partial; unreadable images mean damaged; missing metadata or
unavailable storage means unverified. This lightweight check does not replace a
full image integrity scan. State is resolved off the UI thread and refreshed on
returning to a screen and after local mutations.

New download metadata preserves the original total in `num_pages`. Legacy
metadata without that field remains readable, but local file count must not be
used as evidence of the original total or of a complete download.

Cards use a consistent rounded cover with favorite and download controls at the
bottom corners and the automatic page position / total at the top right. Unstarted
galleries show only the known total. A bottom gradient keeps controls legible.
Titles reserve two lines below the cover, followed by a single credit line.
Credits prefer nonblank artist names, falling back to group names with the
Bootstrap Icons outline people glyph. Blank and duplicate names are omitted.
Credits use the selected tag language and tag name display setting. Cards look
up installed translations by site tag ID in the background. A card waits for
that lookup before first displaying credits with site IDs. Each name without
a translation uses the original. When credit metadata, the tag language, the
display setting, or installed packs change, the same card keeps its current
credit visible until the new label is ready.
Missing credits hide the text and glyph while preserving the row height and
language-flag alignment. Group credits retain a localized group label for
accessibility and tooltips. Rebinding to another gallery clears the previous
credit immediately.
The selected column count is an upper bound: cards require at least 116dp per
column, including margins, so the two 48dp action targets do not overlap.
Home and its result screens, Downloads, Reading history, Local favorites, and
Custom statuses offer two or three columns from the toolbar. Four columns
are available when the list's usable width is at least 600dp. Large font sizes
increase the minimum column width; an unusually narrow window can temporarily
fall back to one column to preserve action targets. Compact and wide window
choices are stored separately and restored when the window grows again.
The Home, Downloads, History, Local favorites, and Custom statuses grids store
their choices independently. The older portrait/landscape settings seed each
grid's choices once. Settings edits the same compact and wide preferences that
the toolbar uses. All custom status tabs share their grid preference, and each
tab keeps its own scroll position.
Downloaded lists keep search, sort order and download tasks when changing
columns. Their column action is hidden during multi-selection, and temporary
one-column fallback keeps the same card layout. Changing columns
preserves the visible gallery and its vertical offset without replacing the
adapter. If a deeply clipped row becomes too short to remain visible, that
gallery is anchored at the top instead. Language filtering remains available
in the overflow menu.
Three- and four-column lists reduce visible action glyphs to 16dp and the
download ring to 34dp with 40dp touch targets to reduce accidental taps;
two-column lists keep their existing centered glyphs, 48dp targets and 36dp ring.
API list cards retain `num_pages`, including their in-app Parcelable transfer;
legacy history without a known total continues to show `page/?` when started.
Custom status names appear at the top of the cover with their own label color.
The status and page badges share the height required by the taller label.
Both scale with the system font size and use tighter spacing on narrow cards.
Favorite controls toggle local favorites and offer Undo after removal. A gallery
with a positive site ID, including a downloaded gallery, can also use online
favorites with a validated API key. The secondary icon appears at the lower right
of the primary icon. An unknown online state is dimmed, distinct from a confirmed
unselected state. Successful authenticated favorite-list results seed confirmed
online state for their returned IDs; account changes invalidate stale list results,
and overlapping changes prevent only affected IDs from being overwritten when
change history is available. List membership is not inferred for absent IDs.
The favorite action exposes the secondary state to accessibility services,
including when the online state is unknown.
Contextual Add and Remove commands set an explicit favorite state instead of
inverting the state at execution time. They bind to the account and identity
generation selected when the action was offered. Resolving unknown membership
does not write it; an already satisfied target completes without a mutation.
The same client retains request serialization, cache invalidation, and uncertain
mutation handling for explicit commands and the existing badge toggles.
Download controls use both icon shape and color, including verified completion in the local
library, and open task actions or a file-state explanation. Removing local files
is a separate, explicit action. Progress uses `page/total`
with an original metadata total, or `page/?` when that total is unknown. Unknown
storage without evidence of a local copy does
not produce a per-gallery file warning. Truncated labels keep their full
accessibility description. State callbacks must not update a recycled card bound
to another gallery. A complete copy in another indexed directory can establish
completion.

## Download lifecycle

The download sheet offers all pages, a continuous page range, or a ZIP of the
whole gallery. Range inputs use one-based page numbers and validate both ends
against the gallery's page count before enqueueing. The user can save either
full-gallery method as the default. A range applies only to the current
request. ZIP is disabled without an eligible local account identity, and the
sheet selects all pages if the saved ZIP preference is temporarily unavailable.
Server-side permission is checked when the ZIP task runs. An account-related
failure offers an explicit switch to a page download.

The Downloads screen in Settings controls whether a normal download
action opens the sheet and which full-gallery method it selects by default.
The sheet opens by default.
The sheet's “Don't show again” checkbox applies when the user confirms a valid
selection. Subsequent normal actions queue the saved full-gallery method, which
defaults to page downloads. The separate default-method choice also applies when
the user keeps the sheet enabled. A long press on a cover's download action or
the gallery's Download options menu item can open the sheet on demand. Active and
failed cover actions still open the corresponding task. Direct downloads use
the same persisted queue and card progress. An unavailable ZIP default queues a
page download with feedback and keeps the saved default for when ZIP is available.

Database version 15 adds DownloadTasks independently of Gallery metadata. Enqueue
is persisted before work is scheduled, including ID-only requests. State, failure,
range, metadata, queue order and bounded attempt counters survive process death.
Waiting/running tasks resume as waiting; paused/failed tasks require explicit user
action. Legacy Downloads rows migrate as paused. Completed/canceled tasks are
removed without altering personal state. Retry-After deadlines survive restart.
New backups include tasks; old backups reconstruct paused tasks from Downloads.
Successful restore invalidates old task writers and replaces the in-memory queue;
failed restore leaves the existing queue and task data unchanged.
Database version 34 assigns each local download task a random instance ID.
Snapshots and removal apply only to that instance, so a delayed write cannot
recreate a removed task or replace a newer task for the same gallery. This ID is
excluded from portable backups and regenerated for imported and legacy tasks.
Completion releases queue ownership only after the durable row is removed. If
removal fails during completion or cancellation, the task stays in the queue
with a storage failure so the user can retry or stop it again.
Archive request attempts have separate conditional state in the task row, so
ordinary page-download snapshots cannot erase an attempt marker. A request
marked as possibly sent must be treated as having an unknown outcome after
interruption; starting another attempt requires an explicit decision. Until the
portable archive task format is implemented, exporting a task with such a marker
fails instead of silently restoring it as a page download. Import and snapshot
restore also reject replacing tasks while a marker exists. Queue recovery marks
an interrupted request as unknown and does not run it as a page download. This
prevents recovery from issuing a second archive request automatically.
The account vault may assign a random local archive binding to a verified account.
It is preserved across session refresh and verified replacement of the same
account, and discarded when that account is removed. This binding is not a
credential, is not a server identity, and is not part of portable backups.
Requests must still verify the active identity and its generation at dispatch and
delivery, and confirm the current server-side download permission.
An archive attempt records that random local account binding with the attempt
marker. An explicit retry must match the recorded binding; a missing binding on
an older unresolved attempt is not silently assigned to the current account.
Page-download snapshots cannot update a task with an archive marker or binding.
Portable backup, normal task deletion and page-queue recovery must not discard
or reinterpret a row containing an archive binding. Explicitly stopping or
deleting a ZIP task detaches its unresolved attempt to a device-local record and
removes the task from the queue. Adding a ZIP task for that gallery restores the
record as a failed task awaiting explicit retry under the original account
binding. Page downloads remain available. ZIP cancellation cleans only its own
staging and incomplete publication and preserves existing completed galleries.
For older publications whose marker does not establish page ownership,
cancellation preserves the existing directory contents and removes the task.
Batch delete keeps the selection from the confirmation dialog. If a selected
page download finishes before confirmation, its completed folder is deleted.
If a selected ZIP task finishes before confirmation, its published gallery is
kept and can be deleted by selecting the gallery itself.
The archive request boundary binds a single POST to the verified active account,
task instance and current storage generation. It journals the attempt before
sending, disables redirects and automatic connection retries, and uses a
one-shot request body. A 429 and other 4xx rejection responses clear the attempt
for a user-directed retry; redirects, request timeouts and server errors retain an
unknown outcome because the endpoint may already have accepted the POST. Unknown
outcomes are not automatically resent. The in-memory response URL still requires
an independently validated transfer policy.

Reader image requests are submitted independently to Glide, which owns request
cancellation and activity cleanup. A failed or canceled first image must never
block later pages. Rebinding an image clears its previous request, including when
the image loading policy is disabled.

In the continuous reader, eligible downloaded PNG pages taller than 4096 pixels
and at least four times as tall as they are wide can display visible regions at
higher detail. The regular image remains visible while the reader prepares a
private cache copy. The preview and regions use the same copy so they cannot
mix pixels from different revisions of a download. Network images, unsupported
formats, animated or EXIF-bearing PNGs, cropped or rotated pages, and masked
debug images use the regular renderer. Preparation or decoding failures retain
the regular image. The reader releases region resources when a page is recycled
or detached, the reader stops, or Android reports low memory.

Transient network/server/rate-limit failures have a finite retry budget and
backoff. Authentication, missing resources and storage failures stop the task
with an actionable reason. A failed task requires an explicit retry. Metadata
failures obey the same bounded policy. Pausing retains the queued task; stopping
temporarily retains completed pages for the Undo window, then deletes the local
folder after the active writer has stopped. Undo restarts the same gallery and
range, allowing the downloader to skip completed pages. Stopping does not remove
favorites, custom statuses or reading positions.

After a successful download, the completion notification replaces the progress
notification and opens the local gallery when tapped. Tapping also dismisses it.

Each metadata request and page has at most four attempts, with exponential
backoff from one second capped at 30 seconds. A valid longer `Retry-After` is
honored through delayed work. This policy applies to the existing page
downloader, not the API archive endpoint.
Legacy download tasks without saved intent start paused.
Pages are validated in a temporary sibling file before replacing the final
filename. Stopping removes the queued download row; if Undo is not used, its
local gallery folder is deleted after the Snackbar is dismissed.

A second request is accepted only when the queued range covers it. A conflicting
range is rejected with an explanation, preserving the original task and files.
