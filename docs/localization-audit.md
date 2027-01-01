# Localization audit

## January 1, 2027

The audit compared the working tree with the `1.0.0-beta.12` release tag.
It reviewed 69 added or revised interface strings in English and the twelve
translations. The catalogs now have 1,432 translatable resources per locale.

- Settings search identifies the search-term and recently opened histories in
  their respective accessibility labels, menus, and clear feedback.
- Account recovery describes a new sign-in attempt and indicates that
  verification may still be required. Gallery detail actions identify what
  they reload or describe a menu that can also open a local copy.
- The blocking rules screen identifies the account blocklist as the data being
  synced. Rule details explain local precedence, and tag lookup has its own
  progress and error messages. Existing tag and gallery terms carry over into
  the new screens.
- Pack confirmation uses the interface locale when wrapping names in the
  attribution text. The source and license names keep their linked targets.
## December 31, 2026

The catalog check covered English and the twelve existing translations. Each
catalog has all 1,373 translatable resource keys: 1,356 strings, nine arrays,
and eight plurals. This pass revised 266 entries across the thirteen catalogs.

- Settings search examples use the same translated titles as the index.
  Spelling suggestions preserve text direction for mixed-script queries, and
  the pin-limit message uses the limit enforced by the history store.
- Search history identifies both bounds as a gallery page count. The default
  tag matching setting, the per-search tag identity switch, and the setting
  for skipping local tag rules describe their individual effects.
- Reader controls name both volume buttons and their page-turn actions.
  Grid column announcements identify the starting and destination counts.
  Spanish tap-zone help quotes the actual action label.
- Both reader bookmark editors use a localized page title when the entered
  title is blank. Existing stored titles remain user data.

The catalog check and Python suite passed. The Python suite ran 181 tests,
including one skip for case-sensitive filenames on Windows.
Both debug flavors built and passed 42 focused Robolectric tests each.
MinApi28 debug lint reported zero errors and no findings on changed source
lines. The packaged APKs both contain the revised page-count summary.
On an isolated API 35 emulator, switching the interface to Arabic and opening
Settings search at 1.3× font scale showed a mirrored toolbar and the complete
two-line prompt. Device validation was limited to this smoke test. Independent
native-speaker proofreading remains open.

## December 27, 2026

The starting catalog had 1,339 translatable resource keys in English and in
each of the twelve translations. This pass reviewed resource coverage across
all locales and compared the recent reader, search, download, comment, and
image-viewer wording with its callers. Two new keys are translated in every
catalog, for 1,341 keys per locale. The pass also revised 160 existing entries
across the thirteen catalogs.

- Search history now distinguishes a gallery's page count from a range of page
  numbers. The upload-age range has its own translated pattern, so it can
  combine independently formatted durations, including different units.
- Adding a hidden tag to custom suggestions explains that the action both makes
  the tag visible again and adds it to the user's list. The option to turn off
  suggestions explains that it also hides custom suggestions and lists the
  actual settings labels for turning them back on.
- Comment validation and feedback share the numeric limits. The message formats
  the limits in the interface language. The account switch accessibility label
  wraps the username for mixed text directions. Offline comments tell the user
  how to load the thread.
- Retry deadlines and relative cache timestamps use the interface locale. Retry
  deadlines still follow the device's clock format. Old cache timestamps use
  a localized calendar date.
- Download empty states, cover credits, preview exports, and reader preview
  background controls use wording consistent with their destinations or actions.

The catalog check, 37 Python localization-checker tests, AAPT2 compilation of
the 33 changed resource files, compilation of the shared date formatter against
Android SDK 36, and the Git whitespace check passed. This was a lightweight
validation pass. Full app builds, Android lint, and the added Robolectric
regressions were not run. Visual fit, large text, and right-to-left reading
order remain unverified on a device.

## December 24, 2026

The review compared the current interface with `1.0.0-beta.9` and checked
coverage across the full catalog. Ten translations lacked the same 28 advanced
search entries. All twelve translations now cover the 1,275 translatable
resource keys in the English catalog.

- Suggested tag labels match the shared per-category setting. The disable
  confirmation identifies the route back to that setting using the actual menu
  labels. Arabic uses sequential wording for the right-to-left interface.
- Page filters describe gallery page count and time elapsed since upload, with
  three localized range summaries. The clear confirmation explains which filters
  reset and which criteria remain. The toolbar labels the close action according
  to its behavior, and automatically applied rules display their own count.
- Saved searches have consistent labels across the save dialog and action menu.
  The shared management screen identifies both bookmarks and saved searches.
  History actions edit or copy the query text.
- The contextual menus describe the original page image as the export target
  and the saved reading position as the data needed to resume. Search actions
  distinguish hiding a recommendation, removing its criterion, and restoring it.
- Tag action titles display each name once on a separate line when a translation
  differs from the original. Copying the original name still uses the site value.

The follow-up passed the catalog check, all 37 catalog-checker tests, and
`git diff --check`. Standalone AAPT2 compilation passed for the 73 changed
resource XML files. The follow-up did not run Gradle, Robolectric, or a device.

## December 8–9, 2026

This audit covers English and all twelve existing UI translations. The source
baseline is `c4a6022f8f23c31ea143059374e144028e5e3438`. Resource contracts and
editorial conventions remain in [localization.md](localization.md).

## Coverage and changes

The baseline already had 1,203 translatable resource keys in every locale.
The audit reviewed meaning and runtime usage alongside resource coverage.
The home bookmark and the snapshot age of less than a day add two keys to
each catalog, bringing every catalog to **1,205 keys with complete key
coverage**. A string, array, or plural resource counts as one key.

The table counts existing resources whose text or plural items changed, ignoring
XML formatting and modification notices. File moves are counted separately;
a moved entry may also have editorial changes.

| Catalog | Revised resources | Resources moved to source-matched files |
| --- | ---: | ---: |
| English | 35 | 0 |
| Arabic (Saudi Arabia) | 107 | 56 |
| German | 147 | 56 |
| Spanish | 90 | 56 |
| French | 106 | 56 |
| Italian | 107 | 56 |
| Japanese | 113 | 56 |
| Portuguese (Brazil) | 98 | 56 |
| Russian | 98 | 56 |
| Turkish | 98 | 56 |
| Ukrainian | 107 | 56 |
| Simplified Chinese | 65 | 24 |
| Traditional Chinese | 99 | 24 |
| **Total** | **1,270** | **608** |

No resource keys were removed. Empty translated-only `feature_strings.xml`
files were removed after their entries were relocated to the English source
filenames. This keeps Crowdin imports from creating duplicate definitions.

## Confirmed corrections

- Arabic reading-direction labels described the opposite direction. Russian
  reset meant resume, Brazilian Portuguese resume meant summary, and Italian
  export progress included Spanish text.
- French favorite-count settings described popular tags instead of favorites.
  Japanese relative-time units included an extra past-tense suffix, and its
  cache eviction text described frequency instead of recency.
- Russian and Ukrainian download labels no longer describe 21 pages as one
  whole page. Ukrainian gallery favorite counts describe additions to favorites.
- Cache descriptions distinguish temporary cached images from downloaded
  files. Fallback diagnostics count failed refresh events that continued showing
  cached content, including gallery details; they do not count retained pages.
- Language-pack actions distinguish installation, export, and removal. Reader
  position, local and online favorites, tag preferences, notifications, and
  network image settings use consistent terminology within each locale.
- The unavailable proxy-test message describes an application configuration
  limit without retaining the superseded app-owned-endpoint prerequisite.
- The static follow-up revised 68 resource entries across all 13 catalogs,
  including three already revised in the initial pass. Cache misses no longer
  imply failed operations in German, Spanish, French and Brazilian Portuguese.
  Italian cache diagnostics use translated terms instead of hit/miss and ok/ko.
- All locales explicitly identify the last cache cleanup. Gallery-detail
  diagnostics label refresh successes, failures and removed entries separately.
  Reader navigation labels identify the saved reading position consistently.
- Arabic snapshot age zero now means less than one day, not today: the caller
  divides elapsed milliseconds by 24 hours, so a snapshot may cross midnight.
  Ukrainian distinguishes the reader screen from a person reading, and
  Traditional Chinese uses consistent refresh and crop terminology.
- Strict tag matching describes both included and excluded tags, and the
  missing-metadata message describes the state of the local gallery. Upload-age
  bounds, tag-pack actions, and export notification titles match their actions.
- Arabic bookmark and ignored-tag labels, French and Italian download messages,
  Russian and Ukrainian tag terminology, and Japanese gallery and cache terms
  are consistent across their related screens. Both Chinese translations name
  ZIP explicitly in the archive download phases.

## Runtime coverage

- Saved home and online-favorite bookmarks use localized labels. Tag bookmarks
  localize the category while retaining canonical tag names and saved queries.
  Unavailable bookmarks show the existing translated explanation.
- Page selectors and search-range buttons and chips format displayed integers
  through the resource context. Editable page numbers accept ASCII digits and
  the interface locale's digits; query serialization remains unchanged.
- Backup and log filenames use invariant timestamp digits. The update center
  formats its last-check date with the current interface locale.
- ZIP failure notifications show a translated failure title and gallery name,
  without exposing a raw Java exception as user-facing detail.
- Integer preference sliders use the resource locale for both the visible value
  and the slider label. An Arabic regression covers changes while the process
  default locale is English; it has not been executed under the static-only limit.
- Update, download, and PDF/ZIP export notifications use the selected app
  language even when a background task has an application context in the
  device language. Download phases and PDF writing refresh the title and body
  together. Existing notifications retain their text until they are updated.
  The four channel names and descriptions refresh when the app locale changes.
- Backup restore uses separate text for snapshots less than 24 hours old and
  for unavailable snapshots. Positive day counts use the locale's plural rules.

## Validation and limits

- The static catalog checker passes for all 13 catalogs at 1,205 keys each. It
  checks missing/duplicate keys, source filenames, placeholders, array shape,
  numeric choices, plural categories, newline escapes, and exact English copies.
  Reviewed homographs and shared product names have explicit allowances.
- The follow-up also checks formatting attributes, resource aliases, replacement
  characters, and hardcoded interface labels in XML layouts, menus, preferences
  and the manifest. Source searches found no additional literal-language labels
  in the Java text/title/message/summary/hint/accessibility setters examined.
  This is a bounded source check, not complete data-flow analysis.
- The initial Python suite passed **150 tests**, including **14 catalog-checker
  regression tests**, before Android validation was stopped. These results do
  not establish Android runtime correctness.
- Targeted Robolectric regressions were added for bookmark labels, Slavic
  plural selection, Arabic page entry, and invariant backup filenames.
- Android validation was interrupted at the user's request to free memory.
  The task's Gradle processes and NReader emulator were stopped. No completed
  Android test run, APK/AAB build, lint run, or device presentation result is
  claimed for the final patch. Resume those checks only when the user requests it.
- Editorial review covered every existing catalog and relevant callers, with
  independent static reviews of the language groups and runtime changes. This
  is not native-speaker acceptance or visual validation of every screen. Long
  translations, large text, RTL layout, and live Android input remain device
  validation work.

The follow-up preserved the existing uncommitted changes and used only source
inspection, XML analysis and small Python checks. It did not start Gradle,
Android lint, builds, emulators or Android tests. Its final validation results
are recorded below alongside the earlier Python-suite result.

The subsequent editorial pass also reviewed the translated proxy, reader,
download, cache, PDF/ZIP, privacy and tag-language messages. It corrected
remaining mixed terminology and misleading actions, and changed installed and
online tag-language lists to show a localized language name together with the
stable language code. The code is still the stored and exported identifier.
Reader inactivity wording now refers to lack of screen interaction, and proxy
messages distinguish clearing credentials from testing the configured route.
This pass changed **121 entries** across English and all twelve translations;
eight had already changed in the preceding passes. Arabic PDF terminology,
Italian reading status and online tags, Turkish image terminology, Spanish
inactivity labels and Traditional Chinese cache-refresh messages were among
the corrections. At that point the combined diff had 1,067 revised entries,
608 file moves, and 1,204 keys per locale.

Language-pack names use the resource context locale and retain script identifiers
such as `zh-Hans` and `zh-Hant`. Mixed-direction labels use the existing AndroidX
bidirectional formatter. A resource-context regression was added for all 13
locales with an English process default; it remains unexecuted under the user's
static-only constraint. Long labels and RTL rendering still need device review.

The checker now additionally rejects hardcoded text in styles, including night
variants, and unescaped Android apostrophes after XML entity decoding. These
checks supplement the existing SDK-free validation; they do not replace AAPT
resource compilation. The subsequent pass did not run Gradle, Android lint,
Android tests, builds or an emulator.

That pass verified all 1,204 keys per locale and passed 28 focused Python tests
and the Git whitespace check.

The final pass checks literal percent and newline formatter tokens, indexed
arguments in array and plural entries, and malformed decimal formatter flags.
Three reader accessibility descriptions allow localized percent words or
symbols. A Robolectric regression covers a French update notification from an
English application context on API 28 using stored app locales.

- `python -X utf8 scripts/check_localization.py` passed for English and all
  twelve translations at **1,205 keys per locale**.
- `python -X utf8 -m unittest discover -s scripts/tests` passed **173 tests**,
  including **37 localization checker tests**.
- `git diff --check` passed. Git reported line-ending conversion notices for
  several Java files.
- Android resource compilation, packaging, lint, and Robolectric remain
  unverified. Device review of RTL layout, large text, and TalkBack also remains
  pending under the static-only validation agreement.
