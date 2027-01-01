# Localization

NReader uses Android resources for English defaults and the twelve existing
translations under `app/src/main/res/values-*/`. Locale-specific terminology
should read naturally rather than follow English word order.

See the [localization audit](localization-audit.md) for reviewed changes,
coverage measurements, and validation limits.

## Resource contracts

- Keep resource names, preference values, array order, format argument positions
  and argument types stable. Translate display text, not stored identifiers.
- `strings.xml` contains the main catalog. Feature catalogs, quantity resources,
  cache settings, API version checks and gallery language names also have their
  own files.
  `crowdin.yml` maps each of these catalogs.
- Keep each translation in the file with the same name as its English source.
  A translated-only catalog is not covered by Crowdin's source mapping and can
  produce duplicate keys when translations are imported into the mapped file.
- Quota choices that consist only of a number and the fixed unit symbols MiB
  or GiB are shared resources. Localize labels that contain words, such as a
  page count or an option to turn prefetch off.
- Page counts, favorite counts, tag limits, minimum comment lengths and snapshot
  ages use Android `plurals`. Their existing resource names are retained, and
  callers must use `getQuantityString` with the displayed count as the selector.
- Provide every quantity required by a supported locale, including Arabic zero,
  one, two, few and many, and Russian/Ukrainian one, few and many. Every plural
  must include `other`. Chinese and Japanese use `other` only.
- In summaries with several counts, putting each number after its label can
  avoid using the same inflected noun for every quantity.
- Keep deliberate `\n` escapes in multiline messages. Do not put literal line
  breaks inside strings to approximate Android runtime line breaks.
- New or revised upstream-derived resource files retain a modification notice.

## Settings search

Search indexes the active locale's settings titles and both Chinese title
variants. Keep settings search aliases in `SettingsSearchTerms.java`. Use
common queries that fill gaps in those titles, and include enough context to
distinguish similar entries, such as clearing a cache and changing its limit.
Only use aliases for capabilities the setting actually controls.
Use indexed setting titles as the labels and queries for the search examples
shown when the search box and history are empty. Use the actual pin limit in
the feedback message and format it with the interface locale.
Describe clearing search terms and clearing the history of opened settings as
separate actions. Use the same history names in accessibility labels and
confirmation feedback.

## Meaning and tone

- Distinguish app unlocking from website account sign-in. Unlocking supports
  biometrics and the device lock-screen credentials; it does not sign in online.
- Describe the selected account model. An expired password account does not
  automatically fall back to a separately saved API-key account. Password storage
  is optional, and account removal affects saved credentials on this device.
- Distinguish local favorites from online favorites. Favorite action settings
  explain tap and touch-and-hold behavior rather than relying on icon shape.
- Reading-progress filters test for a saved automatic position. They do not test
  a manually assigned reading status or whether the last page has been reached.
- Saving a reader page saves an image. Sharing may attach the page link as text;
  it does not draw a watermark on the image.
- Ignored-gallery visibility settings hide or blur results; they do not delete
  downloaded files. Network image policy controls loading rather than removing
  existing local images.
- Backup import confirmation explains that it replaces database data and imports
  the settings included in the archive. Downloaded image files are unchanged.
  Integrity verification does not establish who created an archive.
- State the requested operation and its consequences in confirmations. Keep
  labels brief and errors actionable; do not blame the user or promise success
  before verification or server-side eligibility checks finish.
- Use 作品 in both Chinese locales for a gallery as a whole. Refer to an
  individual image or reader page as 图片/圖片 or 页面/頁面 as appropriate.
- For Simplified Chinese, use 账号, 本地收藏, 在线收藏, 屏蔽列表, 画师,
  社团 and 图片 consistently. For Traditional Chinese, use 帳號, 本機收藏,
  線上收藏, 封鎖清單, 繪師, 社團, 圖片 and 剪貼簿 consistently.
- Keep API, PIN, PDF, ZIP, GitHub and NReader casing. Translate surrounding prose,
  including accessibility descriptions, errors and permission explanations.
- Name the account blocklist when synchronizing it. In the rule editor,
  distinguish a device rule from a rule imported from the account. Explain
  local precedence and keep tag lookup feedback separate from rule loading.
- Display language names in the current interface language, including when the
  interface follows the system setting. The first-run language chooser uses
  autonyms so users can find their language before selecting an interface locale.
- Distinguish the reader status overlay from a gallery's reading status and saved
  reading position. Describe the background choices by what they show.
- Format displayed counts with the locale of the resource context. Preserve
  invariant digits in filenames, identifiers, and search syntax.
- Bookmark labels localize navigation and tag categories while preserving saved
  queries and canonical tag names. Numeric page entry accepts both ASCII digits
  and the interface locale's digits. Export notifications use resource messages
  rather than displaying exception text.
  A search bookmark with an empty query remains a valid unfiltered search and
  uses the localized search label; missing tag metadata without a saved query
  remains unavailable.
- Cache fallback diagnostics count failed refresh events that kept showing cached
  content; they do not count distinct pages or retained cache entries.
- Cache misses mean the requested data was absent from the cache, not that an
  operation failed. Keep hits, misses, refresh failures and evicted entries
  distinct, and label each count rather than pairing unexplained numbers.
- Cache cleanup timestamps identify the last cleanup explicitly. A snapshot
  younger than one day uses a dedicated label, since the elapsed time can cross
  midnight. Older snapshots use the day-count plural.
- Background download, export, and update notifications use the selected app
  language. Notification channel names and descriptions update with the app
  locale while keeping their existing channel IDs.
- Retry messages with a deadline receive a formatted calendar date and time.
  Format the deadline in the interface locale, respecting the device clock
  format. Cache summaries also use the interface locale for relative times.
  Use wording that works with both parts of an absolute timestamp.
- The first-run tag preview shows original English tags and example translations.
  Its caption identifies the example language, including Simplified Chinese in
  the default English resources.
- Describe ZIP and page-by-page downloads using the selected scope. A ZIP
  covers the full gallery and may consume account download quota.
- Distinguish the API specification version check from application updates,
  and distinguish cached favorite status from account or session status.
- Cache cleanup descriptions refer to cached images, not downloaded gallery
  files. Language-pack management offers installation, export, and removal.
- Use the same terms for settings, tag rules, online favorites, and reader
  controls throughout a locale. Describe notification channels as categories;
  their descriptions cover both progress and results.
- Distinguish matching selected tag identities from requiring every included
  tag in the results. The tag browsing switch skips local tag rules when opening
  a tag, while the language filter and enabled account rules still apply.
- Say which controls change when swapping the volume buttons used for page
  turns. Describe the current and next column counts with words so the action
  is clear in right-to-left layouts and with screen readers.
- When saving a reader bookmark with a blank title, generate its page label in
  the current interface language. Bookmark titles are stored as text in backups.
- Use natural action labels and a consistent form of address within a locale.
  Do not translate a saved reading position as proof that preceding pages were read.
- Integer slider labels follow the resource context's locale, just like page
  numbers and percentage sliders; stored preference values remain integers.
- Tag language selection, installed-pack management, removal confirmations and
  online-pack browsing display language names in the interface locale, including
  script distinctions. Keep the canonical language code visible and isolate its
  direction in RTL text; continue using the unchanged code for storage and exports.
  Apply the interface locale's text direction when inserting pack titles,
  credits, source names and license names into localized attribution.
- Reader overlay inactivity means no interaction with the screen, not that the
  user stopped reading. Proxy controls clear saved credentials, and a successful
  connection test confirms access to the test server only.
- Search page bounds describe a gallery's minimum and maximum page count, not
  the first and last page to download. The legacy `from_page` and `to_page`
  dialog titles alias the same translated labels as the corresponding fields.
  Use the page-count label in search history when both bounds are present.
- In advanced search, use suggested tags for the recommendations and search
  criteria for the active query conditions. Hiding a suggestion also removes
  its associated explicit criterion when present. Undo restores both, while
  restoring a hidden suggestion from the management dialog restores visibility.
  The disable confirmation uses the actual localized settings labels in
  navigation order and explains that custom suggestions are hidden as well.
  Counts for automatically applied rules describe those rules separately from
  the criteria selected in the editor.
- Use the saved-search terminology for saving, editing, duplicating, and
  deleting a search. The shared management screen contains bookmarks and saved
  searches. The history menu edits or copies the query text.
- Range summaries use localized wording for lower and upper limits. The clear
  confirmation names the page-count, upload-age, and tag filters it resets and
  identifies the query, sort order, and existing rules that stay in effect.
- The tag action menu shows the translated tag name and its original site name
  on separate lines when they differ. The copy action uses the original name.
- Page actions save or share the original image for the selected page.
- Saved reading positions identify the last displayed page, including after a
  page jump; they do not certify that every preceding page was read. Color
  validation rejects solid black and solid white, not grayscale images.
- Time-unit choices use standalone unit names. Displayed durations continue to
  use the locale-aware formatter rather than concatenating these menu labels.
- Search history uses a localized sentence for upload-age ranges. Each bound is
  an independently formatted duration because the bounds can use different units.
- Comment length feedback formats the minimum and maximum from the same values
  used to validate the comment. Keep both arguments in every translation.
- Custom suggestions are tags the user adds to advanced search suggestions.
  The restore confirmation explains that the previously hidden tag will be
  shown again and added to the user's suggestions.
- Download range fields accept both ASCII digits and the interface locale's
  digits, as do page-jump and saved-search page fields. Input regression checks
  exercise editable text replacement so that the key listener's filtering is
  actually tested. Saved page values and shared links retain invariant integers.

## Validation

Build both compatibility flavors and inspect Android lint findings, including
translation and plural diagnostics. Resource tests exercise quantity selection
and formatted values across the existing locales. Review locale resources as a
whole, including the smaller feature catalogs, for missing or duplicate keys,
array shape and formatter compatibility.

The catalog check also enforces source-file alignment and checks exact copies
of English text in strings, array choices, and plural forms. Identical wording that is
correct in both languages is explicitly allowed; product names, symbols, and
shared resource references do not count as missing translations. Regression
tests for the checker run with `python -m unittest discover -s scripts/tests`.
The checker also checks formatting attributes, resource aliases, replacement
characters, and hardcoded labels in layouts, menus, preferences and the manifest.
Preview-only `tools:` text and deliberate symbols are not interface translations.
Style items, including qualified variants such as night themes, follow the same
resource rule. ASCII apostrophes must be escaped for Android or enclosed in an
Android quoted string; XML entities alone do not escape them for Android.
Accessibility tooltips, pane titles, and input helper/error text follow the same
resource rule. Translations cannot introduce a resource alias in place of text
or change the source alias target.

Formatter checks compare argument positions, conversion types and date suffixes,
and reject unknown conversions, malformed tokens, repeated flags and relative
arguments without a predecessor. Keep literal percent signs (`%%`) and formatter
line breaks (`%n`) when translating. The reader's spoken battery and progress
descriptions may use the local word for percent or the symbol. Formatted strings,
array choices and plural forms with multiple substitutions use explicit positions
such as `%1$s` and `%2$d`. These are
partial syntax and compatibility checks, not a complete Java Formatter validator
or an AAPT resource compilation. They do not validate every flag/type combination
or the Java argument types supplied at runtime.

For static-only work, run the catalog checker and its small Python regression
suite without Gradle, the Android SDK, or a device:

```powershell
python -X utf8 scripts/check_localization.py
python -X utf8 -m unittest discover -s scripts/tests -p test_check_localization.py
git diff --check
```

UTF-8 mode keeps diagnostics readable on Windows consoles with a legacy default
encoding. These checks do not compile Android resources or run Android tests.

Run the catalog check and the resource tests for both compatibility flavors:

```powershell
python scripts/check_localization.py
.\gradlew.bat :app:testMinApi26DebugUnitTest --tests '*LocalizationTest' :app:testMinApi28DebugUnitTest --tests '*LocalizationTest'
```

The resource tests run with Robolectric on API 28. The Android build workflow
also runs the catalog check before packaging.

Compilation and resource tests do not establish native-language editorial
quality or visual fit. Check representative screens with long translations,
large text and right-to-left layout on an available device. Keep device checks
and static checks distinct when reporting results.
