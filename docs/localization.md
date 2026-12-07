# Localization

NReader uses Android resources for English defaults and the twelve existing
translations under `app/src/main/res/values-*/`. Locale-specific terminology
should read naturally rather than follow English word order.

## Resource contracts

- Keep resource names, preference values, array order, format argument positions
  and argument types stable. Translate display text, not stored identifiers.
- `strings.xml` contains the main catalog. Feature catalogs, quantity resources,
  cache settings, API version checks and gallery language names also have their
  own files.
  `crowdin.yml` maps each of these catalogs.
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
- For Simplified Chinese, use 账号, 本地收藏, 在线收藏, 屏蔽列表, 画廊, 画师,
  社团 and 图片 consistently. For Traditional Chinese, use 帳號, 本機收藏,
  線上收藏, 封鎖清單, 圖庫, 繪師, 社團, 圖片 and 剪貼簿 consistently.
- Keep API, PIN, PDF, ZIP, GitHub and NReader casing. Translate surrounding prose,
  including accessibility descriptions, errors and permission explanations.
- Display language names in the current interface language, including when the
  interface follows the system setting.
- Distinguish the reader status overlay from a gallery's reading status and saved
  reading position. Describe the background choices by what they show.
- Format displayed counts with the locale of the resource context. Preserve
  invariant digits in filenames, identifiers, and search syntax.
- Retry messages with a deadline receive a formatted calendar date and time.
  Use wording that works with both parts of an absolute timestamp.
- The first-run tag preview shows original English tags and example translations.
  Its caption identifies the example language, including Simplified Chinese in
  the default English resources.
- Describe ZIP and page-by-page downloads using the selected scope. A ZIP
  covers the full gallery and may consume account download quota.
- Distinguish the API specification version check from application updates,
  and distinguish cached favorite status from account or session status.

## Validation

Build both compatibility flavors and inspect Android lint findings, including
translation and plural diagnostics. Resource tests exercise quantity selection
and formatted values across the existing locales. Review locale resources as a
whole, including the smaller feature catalogs, for missing or duplicate keys,
array shape and formatter compatibility.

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
