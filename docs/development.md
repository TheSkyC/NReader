# Build, test, and release

NReader is a single-module Android project. Use JDK 17 or newer, Android SDK
platform 36, and the checked-in Gradle wrapper. Set `JAVA_HOME` and either
`ANDROID_HOME` or an ignored `local.properties` file. Commands below use Windows
PowerShell from the repository root.

## Build variants

```powershell
.\gradlew.bat assembleDebug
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

```powershell
.\gradlew.bat :app:testMinApi26DebugUnitTest :app:testMinApi28DebugUnitTest
.\gradlew.bat assembleDebug bundleDebug :app:lintMinApi26Debug :app:lintMinApi28Debug
```

CI runs both debug unit-test variants, builds instrumentation APKs, and publishes
test and lint reports. Lint uses the existing [baseline](../app/lint-baseline.xml);
review warnings in the report as well. Instrumentation tests require a device;
process-death scenarios also require the host scripts in `scripts/` and are not
run by CI. See the [device validation reports](README.md#device-validation).

## Release signing

Debug builds do not require `keystore.properties`. To sign release builds, copy
[keystore.properties.example](../keystore.properties.example) to
`keystore.properties`, supply your own keystore and credentials, and run:

```powershell
.\gradlew.bat assembleRelease
```

Without signing configuration, release APKs are unsigned and must be signed
before installation or distribution. Keep the same private key for future
updates. Never commit keystores, passwords, or local SDK configuration.

Alternatively, keep `nreader-release.jks`, `store-password.txt`, and
`key-password.txt` outside the checkout and pass the directory to Gradle:

```powershell
.\gradlew.bat :app:assembleMinApi28Release -PnreaderSigningDir=C:/path/to/signing
```

The default alias is `nreader`; override it with `-PnreaderSigningKeyAlias=...`.
The release workflow publishes flavor APKs, the minApi28 AAB, and checksums.
See [the workflow](../.github/workflows/release.yml) for the current trigger and
signing requirements.

## Update and tag feeds

`UPDATE_REPOSITORY` in [app/build.gradle.kts](../app/build.gradle.kts) identifies
the NReader GitHub Releases repository. `ISSUE_TRACKER_URL` is independent and
an empty value disables the in-app issue link. Release builds first check
`feed/app-updates.json` and fall back to the GitHub Releases API when the feed is
unavailable or invalid. A failed check retains the previous result and successful
check time. The release workflow updates the feed after uploading the release;
rerun it after resolving a publication failure. A stale CDN response can delay
discovery. `nreaderUpdateEndpoint` supplies an API-shaped fixture for debug builds.

The tag catalog is bundled and updated independently of the app. Debug and
release builds default to the signed catalog and Simplified Chinese translation
feeds. `nreaderTagCatalogManifestUrl` overrides the catalog URL; an empty value
uses the legacy upstream feed. `nreaderTagTranslationManifestUrl` overrides the
translation URL; an empty value disables online translation downloads. Other
build types default to an empty translation URL. Unsigned v1 feeds require
`nreaderEnableUnsignedTagFeeds=true`; local translation packs remain available
without an online feed. See [catalog distribution](tag-distribution.md),
[translation distribution](tag-translation-distribution.md), and
[signed feeds](tag-feed-signatures.md).
