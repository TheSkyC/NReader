# NReader changes

## Unreleased

## 1.0.0-beta.13 — 2027-01-01

- Manage device rules and sync the account blocklist in one screen. Exclude
  tags from searches, or use tags and title keywords to hide results or blur
  covers. Device rules are included in backups and rule exports.
- Recover expired sessions automatically by default when a saved password is
  available. Verify in place, resume account pages, and keep pending favorite
  actions and comment drafts for retry.
- Resume or restart reading, retry loading, or open a download from a single
  row of controls on the gallery details page.
- Reuse recent queries and reopen recently visited settings. Clear each
  settings history separately with undo, or tap a search example to run it.
- Keep single exact-tag searches on the tag listing with local exclusions.
  Reapply current exclusions from search history, keep empty Popular queries
  blank, and restore the sort from Home bookmarks.
- Add Japanese and Traditional Chinese tag translation packs and update the
  Simplified Chinese pack. Show pack attribution and the selected language.
- Refine interface translations for sign-in recovery, blocking rules, reading
  controls, and settings search.
- Remove the legacy site mirror setting and use the official site for browsing
  and sign-in.
- Update the bundled nhentai API baseline to `2.0.0+b185538` and raise the
  favorites list limit to 25 requests per minute.

## 1.0.0-beta.12 — 2026-12-31

- Show the installed version and update status in the navigation drawer, with
  a shortcut to check for updates.
- Add search to settings, with recent and pinned entries and support for
  Chinese, Japanese, and accent-free Latin queries.
- Refresh settings and navigation with clearer labels and icons.
- Add gallery start and end screens, smoother continuous page turns, and a
  preview of the reader's tap zones.
- Let zoomed single pages pan before turning, add a volume-button direction
  option, center page progress by default, and remove the image-cache
  indicator from the reader toolbar.
- Apply account tag exclusions while browsing tags, and move tag preferences
  into the menu.
- Browse the exact tag from cover credits, gallery details, and the tag
  directory. Keep the selection when editing a search or reopening a bookmark.
- Match multiple selected tags by ID in advanced search and keep the matching
  mode in search history, bookmarks, and saved searches.
- Use 作品 consistently for galleries in Simplified and Traditional Chinese.

## 1.0.0-beta.11 — 2026-12-27

- Preview gallery covers, page images, and avatars in a zoomable viewer. Save
  or share the original image when the source permits it.
- Make gallery cover credits searchable and translate them when available. Keep
  gallery lists and their scroll positions stable during refreshes.
- Unify gallery cards and column controls across browsing, favorites, history,
  and downloads. Preserve gallery credits and page totals for offline use, and
  repair missing history details from available local data.
- Save and replay advanced search history with its filters. Manage custom
  recommended tags without changing the current search draft.
- Refresh comment rows and the composer, with clearer actions and feedback.
  Preserve list position on refresh and reveal newly posted comments.
- Refine reader settings, navigation, search, and translations across supported
  languages. Format retry and cache times for the selected interface language.

## 1.0.0-beta.10 — 2026-12-24

- Arrange the reader's time, battery, and page progress in a live preview with
  drag handles, corner shortcuts, top and bottom presets, and fine adjustments.
  Preview on a light or dark sample page with display cutouts and system insets
  marked. Alignment guides help space items evenly, and overlapping items get a
  quick fix. Save all position changes together or discard the draft.
- Open reader settings at a consistent height, scroll the options, and swipe
  down to close.
- Fill the reader's battery icon in proportion to the current charge and keep
  the fill visible when showing the charging indicator. Center the icon on a
  square background in icon-only mode.
- Long-press a page in gallery previews or in single-page, spread, and
  continuous readers to add or edit its bookmark, save its original image,
  or share the image. The same actions are available through accessibility
  long clicks.
- Add contextual actions for galleries, comments, and downloads. Open the
  reader directly, add or remove favorites, inspect local files, and copy
  comments or delete your own. Keep downloaded-card selection available,
  and expand long gallery titles in place.
- Separate explicit filters, automatic rules, and tag suggestions in advanced
  search. Switch between history and filters, manage suggestions by category,
  and submit a query with the hardware Enter key.
- Add tag, search-history, and saved-search menus. Browse tags while keeping
  saved rules intact, resolve filter conflicts for a single query, and confirm
  online block removal.
- Complete advanced search and contextual action translations across supported
  languages, and show each tag name once in bilingual action menus.
- Refresh the reviewed API baseline to `2.0.0+31a48cf` while retaining the
  previously reviewed request limits, because upstream no longer publishes
  rate-limit descriptions.

## 1.0.0-beta.9 — 2026-12-09

- Add network proxy settings for Android system routing, direct connections, and
  HTTP proxies with optional authentication. Store proxy credentials securely on
  the device and test a draft configuration before saving it. Keep update
  downloads on the configured proxy through redirects.
- Follow the Android theme by default and keep the onboarding progress indicator
  in sync when the theme changes.
- Start reading with the controls hidden. During continuous auto-scroll, tap to
  show the controls and drag or zoom to stop scrolling. Adjust the speed presets.
- Reuse cached author and language details in reading history. Preload the first
  page of comments and show a person icon for missing avatars.
- Make stopping ZIP downloads recoverable with Undo and clean up canceled
  transfers safely. Preserve page deletion when a download finishes during
  confirmation and retain ZIPs that have already been published.
- Refine all twelve interface translations, correcting reading-direction labels,
  action meanings, plural forms, cache descriptions, and inconsistent terminology.
- Localize saved bookmark labels, page-range numbers, and integer slider labels.
  Keep export filename timestamps stable across locales and show localized ZIP
  failure notifications.
- Keep background notifications and Android notification categories in the app
  language. Clarify tag matching, missing download metadata, and restore
  snapshots created less than a day ago.
- Show localized language names and script codes throughout tag language-pack
  management, and clarify proxy credentials and reader inactivity messages.
- Align translated catalogs with Crowdin source files and strengthen checks for
  missing, duplicated, untranslated, or incompatible resource values.

## 1.0.0-beta.8 — 2026-12-07

- Add official ZIP downloads for eligible accounts, with account selection,
  transfer and extraction progress, and safeguards for interrupted requests.
- Redesign download options and support one-tap downloads with a configurable
  default. Improve queue fairness, retry deadlines, and recovery after failures.
- Coordinate API request limits and server cooldowns across browsing, account
  actions, and downloads, with clearer retry information.
- Add first-launch setup, optional screen capture protection, and refreshed
  launcher and lock-screen branding.
- Download updates directly from the startup prompt, with progress and an option
  to continue in the background.
- Keep floating feedback anchored during scrolling, support swipe dismissal,
  and adapt action layout to available space.
- Reduce release APK size and memory use during large PDF exports.
- Refine onboarding, API checks, downloads, and cache and privacy settings
  across supported interface languages.

## 1.0.0-beta.7 — 2026-12-03

- Expand cache management for gallery details, browse and favorite pages, and
  reader images. Add configurable limits, usage statistics, and cleanup controls.
- Improve offline reading and recovery of cached covers, pages, and gallery
  details. Add reader prefetch controls and page loading statistics.
- Improve error messages and retry actions throughout the app, including compact
  screens, accessibility focus, account operations, and downloads.
- Keep gallery details stable while loading, and edit search queries inline
  across downloads, favorites, tags, and search screens.
- Publish Simplified Chinese tag translation revision 3 with 1,028 additional
  translations, and support community contributions to tag translations.
- Refine translations across supported interface languages and improve update
  controls for accessibility.

## 1.0.0-beta.6 — 2026-11-29

- Complete the Material 3 migration across the main screens, settings, search,
  gallery details, reader, downloads, and dialogs. Refine semantic color roles,
  support dynamic colors, and retain light, dark, and pure-black themes.
- Add a configurable reader status overlay for time, battery, and page progress,
  with edge placement and expanded idle-delay choices.
- Improve reader controls and transitions, download task sorting, and search,
  account, and settings usability across compact screens, landscape, and larger
  text sizes.

## 1.0.0-beta.5 — 2026-11-25

- Prefer a static update feed and fall back to the GitHub Releases API when the
  feed is unavailable, reducing the impact of API rate limits.
- Show an update prompt on startup when the app is in the foreground, with a
  notification fallback when it is not; simplify the update center.
- Position toolbar overflow menus below their buttons when screen space permits.

## 1.0.0-beta.4 — 2026-11-25

- Bundle an offline tag catalog and support signed catalog updates, independent
  tag display languages, and online or local translation packs.
- Add tag rule import and export, bulk editing with undo, saved views, recent
  history, and filters for rule status and translation coverage.
- Improve translated tag suggestions, gallery tag display, and advanced search
  filters, including clearer range controls and account-tag handling.
- Organize app and reader settings, and improve catalog update feedback.
- Load comments for downloaded galleries, retain language and credit information
  in reading history, and improve download search focus handling.
- Migrate the Java namespace to `com.theskyc.nreader`, preserving existing
  launcher settings and scheduled work. Older download notifications open the
  downloads list; older update notifications open the update screen.
- Publish `zh-Hans` tag translation revision 2 with curated names: decorative
  emoji and invisible formatting are removed from descriptive names, escaped
  Markdown is fixed, `A | B` alternates become search aliases, and a few
  ambiguous or mistranslated tags get corrected labels.

## 1.0.0-beta.3 — 2026-11-20

- Add continuous vertical reading with position restoration, pinch and double-tap
  zoom, auto-scroll, page spacing, rotation, and page saving and sharing.
- Expand paged reading with double-page and automatic spread modes, scale modes,
  page previews, configurable tap actions, external page keys, and orientation lock.
- Add named page bookmarks, display presets, image adjustments, margin cropping,
  background modes, and a completion prompt.
- Improve reader accessibility, page loading and retry, local page handling,
  gesture navigation, and reading-position stability.
- Keep paged reader images stable when system bars and reader controls toggle,
  and prevent canceled control animations from hiding a newer transition.
- Load the visible regions of eligible downloaded PNG long pages in the
  continuous reader so fine details remain readable when zooming.
- Add an update center with signed-release selection, checksum verification,
  background checks, durable downloads, installation guidance, and reminders.
- Offer opt-in foreground account session recovery and retain guest browsing
  when a session expires.
- Improve download preparation feedback, gallery detail loading, navigation
  drawer gestures, and reader and update translations.

## 1.0.0-beta.2 — 2026-11-16

- Standardize release metadata, minimum-API flavor names, artifact filenames,
  pre-release comparison, signed CI validation, and SHA-256 manifests.

## 1.0.0-beta.1 — 2026-11-16

- Revise English and all existing translations for accurate account, reading,
  sharing and backup behavior. Complete untranslated interface text and use
  locale-aware plurals for counts and snapshot ages.

- Add nhentai account sign-in with Turnstile, bounded proof of work and
  renewable session credentials. Keep API keys separate and isolate online
  favorite state across account changes.
- Support account sessions in online tag filtering, with identity-bound blacklist
  synchronization, atomic cache replacement and a retryable status in the tag UI.
- Split gallery details, page previews, and comments into separate tabs, with a
  direct reading action and retained single-column reading. Load comments using
  the paginated API and provide a browser entry and support comment posting and deletion.
- Make gallery tabs readable and swipeable, compact tag chips, and size related
  gallery cards to show multiple covers on a phone screen.
- Make gallery pages follow horizontal drags, with an animated transition or
  return when released, while retaining nested scrolling and reading progress.
- Expand long tag categories independently, prefer related-item credit metadata
  from the API response, and fit the default comment avatar within its bounds.
- Resolve related-gallery tag IDs through the batch tag API so author and group
  credits are available even when those tags are absent from the local cache.
- Move gallery page count, favorites, and upload date below the ID into a
  compact icon row using Material Design Icons with recorded attribution.

- Replace gallery-list and random-gallery language flag emoji with local Tabler
  vector artwork, consistent dimensions and accessible language descriptions.

- Retain favorite searches when closing the search field or recreating the screen.
  Discard stale favorite/tag query results and close their cursors with the view.

- Prevent a failed or canceled first reader image from blocking later pages and
  release image requests through Glide's activity lifecycle.

- Switch online list columns from the toolbar, with separate compact/wide
  choices, width-aware four-column availability and preserved scroll position.
  Move language filtering into the overflow menu.
- Add the same toolbar column control to downloaded galleries, remembering
  independent compact/wide choices and keeping search and selection behavior.
- Use one consistent single-column page placeholder while requests wait or fail,
  with balanced logo padding in light and dark themes.
- Keep cover loading and error placeholders centered at a bounded size while
  loaded cover images continue to fill their cards.
- Refine gallery cards with rounded covers, reading position and total at the top
  right, favorite and download controls inside the cover, and aligned title and
  author rows below. Keep touch targets separated by adapting grid columns.
- Save automatic reading positions separately from manual bookmarks, with
  page and single-column restoration and a Continue action.
- Add database version 14 through an additive migration. Preserve existing
  tables and import legacy backups; roll back failed database restores.
- Bound metadata and page retries, classify failures, honor rate-limit delays,
  and allow explicit retry after failure. Write pages through temporary files.
- Stop downloads with an Undo window that resumes the same gallery and page range
  from completed pages; delete the local folder when the message is dismissed
  without Undo. Preserve favorites, statuses and reading positions.
- Show independent local favorite, custom status, automatic reading position and
  verified local download state across gallery lists, with asynchronous refresh.
- Preserve expected page totals in partial downloads; distinguish missing pages,
  damaged images and unavailable storage. Recognize longer local site ID markers.
- Reject conflicting queued download ranges without replacing the original task.
- Reload the custom status catalog after successful backup restore.
- Add an optional opaque debug image mask for covers and reader pages, enabled by
  default in debug builds. Translate the new controls into the existing locales.
- Replace named APKs on repeat Windows builds while retaining the canonical APK.

## 1.0.0 — 2026-11-09

Modified by TheSkyC; see NOTICE and LICENSE.

- Import NClientV3 with its original Git history.
- Replay the original capture change after NReader initialization
  (source commit `5084b77`, `fix(capture): allow screenshots and screen recording`).
- Rename the Gradle project, app labels, version display, APKs, storage root,
  and HTTP user agent to NReader.
- Start NReader at version `1.0.0`; debug builds use `1.0.0-debug`.
- Use `com.theskyc.nreader` as the application ID; preserve the upstream Java
  namespace to simplify ongoing maintenance.
- Add maintainer and upstream credits, with LICENSE and NOTICE included in APKs.
- Allow debug builds without release-signing files. Release builds without a
  local signing configuration produce unsigned APKs.
- Make the fork's release repository and issue tracker configurable and disabled
  by default. Retain the upstream tag-data feed.
- Adapt documentation and CI for independent fork maintenance.
- Define Git text normalization, LF source files, CRLF Windows scripts,
  and binary-file handling in `.gitattributes`.

The upstream source baseline is NClientV3 `4.2.7`; NReader versions are independent.
