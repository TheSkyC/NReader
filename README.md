# NReader

English | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md)

NReader is an Android reader that currently supports nhentai. Browse and collect
galleries, then read online or offline with a customizable reader. An offline
tag directory and optional translation packs help you explore your collection.

## What you can do

- **Find galleries:** browse, search by query or tag, and filter or hide tags.
  An offline tag directory and optional translation packs help with discovery.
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

Open [NReader releases](https://github.com/TheSkyC/NReader/releases) and download
the APK for your device from the release's **Assets**:

| APK | Android version |
| --- | --- |
| `minApi28` | Android 9 or newer (recommended) |
| `minApi26` | Android 8 or newer |

## Build

Use JDK 17 or newer, Android SDK platform 36, and the included Gradle wrapper.
Configure `JAVA_HOME` and `ANDROID_HOME` or an ignored `local.properties` file.
On Windows, build both debug variants with:

```powershell
.\gradlew.bat assembleDebug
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
