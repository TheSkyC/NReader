# Build, test, and release

NReader is a single-module Android project. Use JDK 17 or newer, Android SDK
platform 36, and the checked-in Gradle wrapper. Set `JAVA_HOME` and either
`ANDROID_HOME` or an ignored `local.properties` file. Run commands from the
repository root. Use `gradlew.bat` in Windows PowerShell and `./gradlew` on Linux.

## Development setup

Install a JDK (17 or newer), the Android SDK command-line tools, SDK platform
36, and the SDK packages required by the Android Gradle plugin. Accept the SDK
licenses with `sdkmanager --licenses`. Set `JAVA_HOME` and `ANDROID_HOME` to
the JDK and SDK directories, and add the SDK's `platform-tools` to `PATH` if
using a device. Alternatively, set `sdk.dir` in the ignored `local.properties`.
Android Studio can manage the JDK and SDK as well.

The first Gradle invocation may download the wrapper distribution and
dependencies. Debug builds do not need release signing keys. On Linux, the
wrapper is tracked as executable; if a checkout loses that permission, run
`chmod +x gradlew`.

For the Python checks below, install Python and the script dependencies in a
virtual environment. For example:

**Windows (PowerShell)**

```powershell
python -m venv "$env:USERPROFILE\.venvs\nreader"
& "$env:USERPROFILE\.venvs\nreader\Scripts\python.exe" -m pip install -r scripts/requirements.txt -r scripts/requirements-signing.txt
```

Activate the environment with `& "$env:USERPROFILE\.venvs\nreader\Scripts\Activate.ps1"`
or use its Python executable directly.

**Linux**

```sh
python3 -m venv ~/.venvs/nreader
. ~/.venvs/nreader/bin/activate
python -m pip install -r scripts/requirements.txt -r scripts/requirements-signing.txt
```

## Build variants

**Windows (PowerShell)**

```powershell
.\gradlew.bat assembleDebug
```

**Linux**

```sh
./gradlew assembleDebug
```

The `minApi28` flavor supports Android 9 / API 28 and newer. `minApi26` retains
the Android 8 / API 26 compatibility configuration. Debug builds use the standard
debug signing key, the `com.theskyc.nreader.debug` application ID, and the label
`NReader Debug`. Release APKs are named `NReader-<version>-minApiXX-release.apk`.

Debug builds mask gallery covers and reader images by default. **Mask images for
debugging** in Settings takes effect when a screen is reopened. The mask preserves
dimensions, does not change downloaded files, and is excluded from exported ZIP
backups. Sharing or saving the displayed reader image is unavailable while it is
masked; use synthetic fixtures with masking disabled to test those actions.
Release builds display images normally and omit the switch.

## Tests and checks

**Windows (PowerShell)**

```powershell
python -m unittest discover -s scripts/tests
python scripts/check_localization.py
.\gradlew.bat :app:testMinApi26DebugUnitTest :app:testMinApi28DebugUnitTest
.\gradlew.bat assembleDebug bundleDebug :app:lintMinApi26Debug :app:lintMinApi28Debug
.\gradlew.bat :app:assembleMinApi26TagBenchmarkAndroidTest :app:assembleMinApi28TagBenchmarkAndroidTest
git diff --check
```

**Linux**

```sh
python -m unittest discover -s scripts/tests
python scripts/check_localization.py
./gradlew :app:testMinApi26DebugUnitTest :app:testMinApi28DebugUnitTest
./gradlew assembleDebug bundleDebug :app:lintMinApi26Debug :app:lintMinApi28Debug
./gradlew :app:assembleMinApi26TagBenchmarkAndroidTest :app:assembleMinApi28TagBenchmarkAndroidTest
git diff --check
```

CI runs both debug unit-test variants, builds instrumentation APKs, and publishes
test and lint reports. Under **Artifacts**, each versioned
`NReader-<version>-minApiXX-debug.apk` is available as a direct download for
30 days. Instrumentation APKs are compiled for validation.

Each unit-test job reuses its Gradle daemon for the full
suite, configured-catalog test, and lint. The full suites run serially and reuse
one test JVM per flavor. Pass `-PnreaderReuseUnitTestJvm=true` to reproduce that
test worker configuration locally. Robolectric uses the host JVM's security
providers to keep its sandboxes compatible with the loopback HTTPS tests in the
same JVM.
The build and unit-test jobs have separate Gradle dependency caches. The two
unit-test flavors share a cache keyed by Gradle configuration files and can
restore a previous cache when those files change. The Gradle wrapper and the
Robolectric Android runtimes are cached separately. The jobs retry Gradle twice
on Maven Central HTTP 429 responses, with 30- and 60-second delays.
CI runs lint for each flavor in its unit-test job so lint can reuse the resolved
test dependencies. Lint uses the existing [baseline](../app/lint-baseline.xml).
Review warnings in the report as well. Instrumentation tests require a device;
process-death scenarios also require the host scripts in `scripts/` and are not
run by CI. Those host scripts are currently documented and validated on Windows;
Linux execution of the device recovery and TalkBack workflows has not been
verified. Compiling instrumentation APKs does not run them on a device. See the
[device validation reports](README.md#device-validation).

## Release signing

Debug builds do not require `keystore.properties`. To sign release builds, copy
[keystore.properties.example](../keystore.properties.example) to
`keystore.properties`, supply your own keystore and credentials, and run:

**Windows (PowerShell)**

```powershell
.\gradlew.bat assembleRelease
```

**Linux**

```sh
./gradlew assembleRelease
```

Without signing configuration, release APKs are unsigned and must be signed
before installation or distribution. Keep the same private key for future
updates. Never commit keystores, passwords, or local SDK configuration.

Alternatively, keep `nreader-release.jks`, `store-password.txt`, and
`key-password.txt` outside the checkout and pass the directory to Gradle:

**Windows (PowerShell)**

```powershell
.\gradlew.bat :app:assembleMinApi28Release -PnreaderSigningDir=C:/path/to/signing
```

**Linux**

```sh
./gradlew :app:assembleMinApi28Release -PnreaderSigningDir=/path/to/signing
```

The default alias is `nreader`; override it with `-PnreaderSigningKeyAlias=...`.
The release build names the minApi28 APK `NReader-<version>.apk` and the
minApi26 APK `NReader-<version>-minApi26.apk`. The release workflow publishes
both APKs, the minApi28 bundle as `NReader-<version>.aab`, and checksums.
GitHub release notes start with Android-version-specific APK links followed by
the changelog. The update manifest includes only the changelog as release notes.
See [the workflow](../.github/workflows/release.yml) for the current trigger and
signing requirements.

## Release package size

The [Android Release Check](../.github/workflows/android-release-check.yml) runs
on pull requests and pushes to `main` that touch Gradle or dependency
configuration, the Gradle wrapper, R8 rules, resource-name configuration, or
Android build workflows and tooling. It runs `assembleRelease` without release
signing credentials, verifies that both flavor APKs were produced, and reports
their sizes in the run summary. The APKs stay on the runner.

Both release APKs use ZIP-compressed DEX.

R8 can remove unused NReader code and optimize reachable code while retaining
the names covered by the app keep rule. Android-generated and library consumer
rules retain entry points such as manifest components, XML-inflated views,
and WorkManager worker constructors.

Release APKs and bundles omit PDFBox and FontBox assets used for fonts and
text processing. NReader exports local images as PDF pages using RGB images
and grayscale transparency masks. Recheck offline PDF export when updating
the PDFBox dependency or adding a PDF feature.

All variants filter Android resource locales to the languages NReader supports.
When adding an interface translation, update `androidResources.localeFilters`
in [app/build.gradle.kts](../app/build.gradle.kts) with its Android resource
qualifier. Check the generated locale configuration and the language picker
in the packaged app.

Release APKs run through AAPT2 resource-name collapsing and entry-value
deduplication after Android packaging, then are signed with the configured
release key. The transform automatically preserves all linked `id` names
because helpers such as ConstraintLayout's Flow and Barrier can resolve
views by name. The build checks that those names and their numeric IDs
survive optimization. List other resources that must retain their runtime
names in [app/resource-names.cfg](../app/resource-names.cfg), which already
exempts the generated locale configuration. The release AAB remains on
the standard bundle packaging path.

Release APKs and bundles generate the offline tag seed from the canonical
`data/tags.json`. The generator preserves every row and `tagsVersion`, and
the Android decoder validates the compact encoding before installing it.

## Update and tag feeds

`UPDATE_REPOSITORY` in [app/build.gradle.kts](../app/build.gradle.kts) identifies
the NReader GitHub Releases repository. `ISSUE_TRACKER_URL` is independent and
an empty value disables the in-app issue link. Release builds first check
`feed/app-updates.json` and fall back to the GitHub Releases API when the feed is
unavailable or invalid. A failed check retains the previous result and successful
check time. The release workflow updates the feed after uploading the release;
rerun it after resolving a publication failure. A stale CDN response can delay
discovery. `nreaderUpdateEndpoint` supplies an API-shaped fixture for debug builds.

The startup update prompt starts the selected APK download directly. It shows
progress and lets the user continue in the background or cancel the download.
Closing the prompt during a download leaves the WorkManager task running.
The download notification and the update center in Settings show the same task.
When the APK is ready, installation still starts from an explicit user action.

The tag catalog is bundled and updated independently of the app. Debug and
release builds default to the signed catalog and Simplified Chinese translation
feeds. `nreaderTagCatalogManifestUrl` overrides the catalog URL; an empty value
uses the legacy upstream feed. `nreaderTagTranslationManifestUrl` overrides the
translation URL; an empty value disables online translation downloads. Other
build types default to an empty translation URL. The app rejects unsigned
manifests; local translation packs remain available without an online feed.
See [catalog distribution](tag-distribution.md),
[translation distribution](tag-translation-distribution.md), and
[signed feeds](tag-feed-signatures.md).
