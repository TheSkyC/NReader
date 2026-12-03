# NReader

NReader is an unofficial NHentai Android client maintained and modified by **TheSkyC**.
It is a derivative of [NClientV3 by maxwai](https://github.com/maxwai/NClientV3),
which is based on [NClientV2 by Dar9586](https://github.com/Dar9586/NClientV2).

NReader modifications are Copyright 2026 TheSkyC and are distributed under
Apache License 2.0. The original authors retain copyright in their work.
See [LICENSE](LICENSE), [NOTICE](NOTICE), and [CHANGELOG](CHANGELOG.md).

## Build on Windows

Use JDK 17 or newer, Android SDK platform 36, and the included Gradle wrapper.
Set `JAVA_HOME` to a JDK and configure `ANDROID_HOME` or an ignored
`local.properties` file with your SDK location.

```powershell
.\gradlew.bat assembleDebug
```

- `minApi28`: Android 9 / API 28 and newer.
- `minApi26`: Android 8 / API 26–27, retaining the upstream compatibility flavor.
- Release APKs use `NReader-<version>-minApiXX-release.apk` names. Debug builds are labeled `NReader Debug`.

Debug builds use Android's standard debug signing configuration and do not need
`keystore.properties`. To sign release builds, copy
[keystore.properties.example](keystore.properties.example) to
`keystore.properties`, supply your own keystore and credentials, and run:

```powershell
.\gradlew.bat assembleRelease
```

Without that local configuration, release APKs are **unsigned** and must be signed
before installation or distribution. Keep the same private signing key for future
NReader releases. Keystores, passwords, local SDK configuration, build outputs, and
IDE caches were not imported from the source working directory and must not be committed.

For a machine-local signing directory, you can keep `nreader-release.jks`,
`store-password.txt`, and `key-password.txt` outside the checkout and build without
creating `keystore.properties`:

```powershell
.\gradlew.bat :app:assembleMinApi28Release -PnreaderSigningDir=C:/Users/User/.nreader-signing
```

Gradle reads those files inside the build process; their contents are not written to
the repository or command output. The default key alias is `nreader`; override it with
`-PnreaderSigningKeyAlias=...` when necessary.

The current test release uses version `1.0.0-beta.5`. Pushing a matching Git tag runs
the prerelease workflow and publishes both SDK flavor APKs and the minApi28 AAB.
The earlier `1.0.0-pre1` release was unsigned; CI signing is configured for subsequent releases.

Release assets include a `SHA256SUMS.txt` file covering every APK and AAB.

Debug builds mask gallery covers and reader images with an opaque checkerboard
by default. The Settings switch **Mask images for debugging** applies when a screen
is reopened. It preserves image dimensions for layout and reading-position checks;
it does not change downloaded files. Its preference is separate from NReader’s
exported ZIP backups.
Release builds always display images normally and omit this switch.
Sharing or saving the displayed reader image is unavailable while masked;
use the synthetic fixtures with masking disabled to check those actions.

Run the regression tests and shared debug packaging checks with:

```powershell
.\gradlew.bat :app:testMinApi26DebugUnitTest :app:testMinApi28DebugUnitTest
.\gradlew.bat assembleDebug bundleDebug :app:lintMinApi26Debug :app:lintMinApi28Debug
```

The tests use Robolectric for migrations, backup rollback, reading positions,
local file state and download lifecycle behavior. CI runs both debug unit-test
variants and separately checks the catalog-source dialog with a configured test
URL. It builds the instrumentation APKs and publishes test and lint reports.
Lint fails on errors outside the existing [baseline](app/lint-baseline.xml).
The baseline records API 26 compatibility findings. Review the lint report
for warnings as well. Instrumentation tests require a device;
process-death scenarios also require the host scripts in `scripts/` and are not
run by CI.

## Data and updates

NReader installs alongside NClientV3. App-private settings, databases, favorites,
and login state are separate; they are not automatically copied from NClientV3.
Export supported data in the old app and import it in NReader. The default shared
storage directory is `NReader`; back up and copy existing downloads manually if needed.
The old application's files are not renamed or removed.

NReader uses its own GitHub Releases repository for application updates. Update
checks and the update settings entry are enabled in release builds when this
repository contains a compatible signed release. The issue-report destination
remains independent and is still disabled until configured.

Release builds check `feed/app-updates.json` on the repository's main branch
first, then fall back to the GitHub Releases API if the feed is unavailable or
invalid. A failed check retains the previous result and its last successful
check time; it does not establish that the installed version is current. The
feed contains separate stable and prerelease manifests, with the existing APK
identity, size and SHA-256 checks. Android verifies the APK signer before install.
The release workflow publishes the feed only after uploading the release, and
fails if it cannot update main. Re-run the release workflow after resolving a
publication failure. A stale CDN response can delay discovery of a new release.
The debug-only `nreaderUpdateEndpoint` override continues to use the API-shaped
fixture directly.

When a startup check finds an update while the main screen is in the foreground,
NReader shows an update prompt with release notes. If the main screen is not in
the foreground, it uses the update notification instead. Both respect the same
reminder and skipped-version settings; choosing to view the update opens the
update center. Download and installation notifications remain independent.

The relevant fields in [app/build.gradle.kts](app/build.gradle.kts) are:

- `UPDATE_REPOSITORY`: the GitHub `owner/repository` for NReader releases; it is
  currently `TheSkyC/NReader`.
- `ISSUE_TRACKER_URL`: your NReader issue-reporting URL.

Leave `ISSUE_TRACKER_URL` empty to keep issue reporting disabled. Publish APKs
built with NReader's application ID and your own signing key. NReader bundles a
tag directory for offline search. Debug and release builds use the signed
NReader catalog feed by default, independently of APK updates. The Gradle
property `nreaderTagCatalogManifestUrl` overrides either default; set it to an
empty value to use the legacy upstream feed. See the
[catalog distribution contract](docs/tag-distribution.md) and
[tag directory and rules](docs/tags.md) for refresh and storage behavior.
The separate `nreaderTagTranslationManifestUrl` property enables optional
[online tag language packs](docs/tag-translation-distribution.md) in Settings.
Debug and release builds default to the signed `zh-Hans` translation feed
published under `feed/` on the repository's `main` branch. Set the property
explicitly to override it, or to an empty value to disable online translation
downloads. Other build types default to an empty translation URL. Unsigned v1
feeds require `nreaderEnableUnsignedTagFeeds=true`. Without a translation feed, users can
still install packs from local files.
App interface translations remain in `app/src/main/res/values-*/strings.xml`; `crowdin.yml`
is retained as a format mapping, without claiming ownership of the upstream
Crowdin project.

See [localization conventions](docs/localization.md) for the complete resource
catalogs, quantity handling and terminology.

Help translate tags by editing a language table in GitHub and opening a pull
request. See the [tag translation guide](docs/tag-translation-contributions.md).

## Features

- Browse and search galleries by query or tags.
- Include, exclude, blur, or hide tags.
- Download manga and manage favorites and bookmarks.
- Keep local and online favorites independent from gallery cards. The card
  supports a configurable heart or star primary action; online favorite status
  requires a saved account session or valid API key. Unknown states are confirmed
  through the v2 API before changing them. Explicit server rejection keeps the last
  confirmed state; transport or timeout failures mark it unknown.
  A bounded, account-scoped cache restores recent confirmed states after restart;
  restored states are checked with the server before an online favorite is changed.
- Add multiple accounts using username and password or an API key, and switch
  between them from the navigation drawer. Online favorites and account tags use
  the selected account; local favorites, downloads, bookmarks, and reading history
  remain shared on the device. Password storage is optional. Account credentials
  and sessions are encrypted with a device-local Android Keystore key and excluded
  from backups; sign in again after moving to another device.
- When an account session expires, public browsing continues without its online
  tag filter. Settings offers an opt-in automatic sign-in recovery for the active
  account when its password was saved. Recovery starts in the foreground and may
  require completing the site's verification. Cancelling leaves manual sign-in
  available; the app does not repeatedly retry the same expired session.
- Save reading positions automatically in paged and single-column reading,
  with a separate Continue action and preserved manual page bookmarks.
- Read gallery comments and post or delete your own comments with a separately
  selected username/password account. API keys can read comments; posting needs
  an account session and interactive verification. Comment drafts stay scoped to
  the selected account while the gallery screen is open.
- Share galleries or open them in a browser.
- Protect app access with a PIN.
- Take screenshots and screen recordings, as enabled by the preserved local change.

Screenshots and screen recording are permitted even on PIN-protected screens;
multitasking previews are no longer hidden by `FLAG_SECURE`.

State definitions, database upgrades and backup compatibility are documented in
[state and reading contracts](docs/state-and-reading.md).
Research for a possible future API key creation workflow is recorded in
[API key creation research](docs/api-key-creation-research.md).

For favorite-card interaction checks, sign in to an nhentai account or configure a
valid API key and open Settings to switch **Favorite button actions** between local and online favorites as the
preferred tap action. The selected account supplies authentication for online
requests. Choosing guest mode keeps saved accounts available; removing an account
deletes its credentials. Passwords are stored only when Remember password is
selected. API keys are validated against the user profile before saving. Replacing
a key requires the same confirmed server user ID; a mismatch leaves saved accounts
unchanged.
Account sessions also support the online blacklist and account-tag search option.
Blacklist data is loaded for the active identity and is hidden until a complete
response is available. The online tags screen offers refresh and retry controls.
Verify short press, long press, and `Shift+Enter` on a focused card; moving a
pressed finger cancels the long action. With no account session or valid key, local favorites stay
available and online actions offer account sign-in. Test local-only, online-
only, both, and unknown states; explicit rejection keeps confirmed state while
ambiguous transport failures return to unknown. Online state is held in a bounded
cache separated by the active account identity and is cleared when that identity
changes or is removed.

## Upstream screenshots

These images are retained from NClientV3 and show the upstream interface.

| Main page | Lateral menu |
| --- | --- |
| ![Main page](docs/images/phoneScreenshots/img1.png) | ![Lateral menu](docs/images/phoneScreenshots/img2.png) |
| Search | Random manga |
| ![Search](docs/images/phoneScreenshots/img3.png) | ![Random manga](docs/images/phoneScreenshots/img4.jpg) |

## Contributors to NClientV3

- [shirokun20](https://github.com/shirokun20) for the initial bug fixes
- [w0x8m](https://github.com/w0x8m) for the new language picker & Chinese Simplified & Traditional translation
- [ananas7](https://github.com/ananas7) for Arabic translation
- [raymi7066](https://github.com/raymi7066) for Chinese Simplified translation
- Худі Таджик (tadzikhudi) for Ukrainian translation
- [PegadaDLancha](https://github.com/PegadaDLancha) for Brazilian Portuguese translation
- Ivan Lost (dovakin1886) for Ukrainian translation
- crorcetn for Japanese translation
- [Inori333](https://github.com/inori-3333) for the initial implementation of the new api
- [Kronos2308](https://github.com/kronos2308) for Spanish translation
- [Locked_Fog](https://github.com/locked-fog) for Chinese Simplified translation
- [zhongshen6](https://github.com/zhongshen6) for bug fixes

## Contributors to NClientV2

- [Still34](https://github.com/Still34) for code cleanup & Traditional Chinese translation
- [TacoTheDank](https://github.com/TacoTheDank) for XML and gradle cleanup
- [hmaltr](https://github.com/hmaltr) for Turkish translation and issue moderation
- [ZerOri](https://github.com/ZerOri) and [linsui](https://github.com/linsui) for Chinese translation
- [herrsunchess](https://github.com/herrsunchess) for German translation
- [eme22](https://github.com/herrsunchess) for Spanish translation
- [velosipedistufa](https://github.com/velosipedistufa) for Russian translation
- [bottomtextboy](https://github.com/bottomtextboy) for Arabic translation
- [MaticBabnik](https://github.com/MaticBabnik) for bug fixes
- [DontPayAttention](https://github.com/DontPayAttention) for French translation
- [kuragehimekurara1](https://github.com/kuragehimekurara1) for Japanese translation
- [chayleaf](https://github.com/chayleaf) for Cloudflare bypass
- [Atmosphelen](https://github.com/Atmosphelen) for Ukrainian translation

## Libraries

- OKHttp ([License](https://github.com/square/okhttp/blob/master/LICENSE.txt))
- PersistentCookieJar ([License](https://github.com/franmontiel/PersistentCookieJar/blob/master/LICENSE.txt))
- JSoup ([License](https://github.com/jhy/jsoup/blob/master/LICENSE))
- Glide ([License](https://github.com/bumptech/glide/blob/master/LICENSE))
- AmbilWarna ([License](https://github.com/yukuku/ambilwarna/blob/master/LICENSE))
- AndroidFastScroll ([License](https://github.com/zhanghai/AndroidFastScroll/blob/master/LICENSE))

These components retain their respective licenses and notices.

## License

```text
Copyright 2024 maxwai
Copyright 2026 TheSkyC (NReader modifications only)

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
```

The full license and attribution notices are included in APK assets and are
readable from the NReader entry in Settings.
