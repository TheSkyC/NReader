<p align="center">
  <img src="docs/images/nreader-banner.svg" alt="NReader" width="100%">
</p>

<p align="center">
  <a href="https://github.com/TheSkyC/NReader/actions/workflows/android.yml"><img src="https://img.shields.io/github/actions/workflow/status/TheSkyC/NReader/android.yml?branch=main&label=CI&style=flat-square" alt="CI"></a>
  <a href="https://github.com/TheSkyC/NReader/releases/latest"><img src="https://img.shields.io/github/v/release/TheSkyC/NReader?include_prereleases&label=release&style=flat-square" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0 or newer">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-blue?style=flat-square" alt="Apache License 2.0"></a>
</p>

<p align="center">
  <strong>English</strong> · <a href="README.zh-CN.md">简体中文</a> · <a href="README.zh-TW.md">繁體中文</a>
</p>

NReader is an Android reader that currently supports nhentai. Browse and collect
galleries, then read online or offline with a customizable reader.

<p align="center">
  <a href="https://github.com/TheSkyC/NReader/releases/latest"><strong>Download APK from Releases →</strong></a>
</p>

## What you can do

- **Find galleries:** search by query or tag, filter or hide tags, and use the
  offline tag directory and optional translation packs for discovery. An advanced
  search with one exact included tag and no other search conditions uses the
  site's tag ID listing and applies automatic local exclusions on the device.
  Other searches send those exclusions to the site. Search history saves the
  submitted conditions and uses current local exclusions when replayed.
- **Read your way:** use paged, double-page, or continuous reading; adjust the
  display, save bookmarks, and continue from your last position.
- **Build a collection:** download galleries, manage local favorites and custom
  statuses, and keep reading history on your device.
- **Use your account:** switch between accounts, manage online favorites and
  account tags, and read or participate in gallery comments. Some actions require
  an account session or API key.
- **Make it yours:** choose light, dark, or black themes, configure the reader,
  and protect app access with a PIN.

## Install

In the [NReader releases](https://github.com/TheSkyC/NReader/releases) **Assets**,
download the APK that matches your device's Android version:

| APK | Android version |
| --- | --- |
| `NReader-<version>.apk` | Android 9 or newer (recommended) |
| `NReader-<version>-minApi26.apk` | Android 8.0 and 8.1 |

## Build

Use JDK 17 or newer, Android SDK platform 36, and the included Gradle wrapper.
Configure `JAVA_HOME` and `ANDROID_HOME` or an ignored `local.properties` file.
Build both debug variants:

**Windows (PowerShell)**

```powershell
.\gradlew.bat assembleDebug
```

**Linux**

```sh
./gradlew assembleDebug
```

APKs are saved under `app/build/outputs/apk/`. Debug builds mask gallery covers
and reader images by default; see the [development guide](docs/development.md)
for debug behavior, signing, tests, and release configuration.

## Documentation and contributions

- [Documentation index](docs/README.md) — technical contracts, distribution,
  localization, and device validation.
- [Tag translation guide](docs/tag-translation-contributions.md) — contribute
  translations through a pull request.
- [Changelog](CHANGELOG.md) — NReader release history.
- [Security policy](SECURITY.md) — report vulnerabilities privately.

## Acknowledgments and license

NReader is independently maintained and derives from
[NClientV3](https://github.com/maxwai/NClientV3) by maxwai, which is based on
[NClientV2](https://github.com/Dar9586/NClientV2) by Dar9586. See the
[credits](docs/credits.md) for upstream contributors and libraries.

NReader modifications are copyright 2026 TheSkyC. Original authors retain
copyright in their work. The project is distributed under the
[Apache License 2.0](LICENSE); see [NOTICE](NOTICE) for attribution and
third-party notices.
