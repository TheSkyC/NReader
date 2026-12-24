<p align="center">
  <img src="docs/images/nreader-banner.svg" alt="NReader" width="100%">
</p>

<p align="center">
  <a href="https://github.com/TheSkyC/NReader/actions/workflows/android.yml"><img src="https://img.shields.io/github/actions/workflow/status/TheSkyC/NReader/android.yml?branch=main&label=CI&style=flat-square" alt="CI"></a>
  <a href="https://github.com/TheSkyC/NReader/releases/latest"><img src="https://img.shields.io/github/v/release/TheSkyC/NReader?include_prereleases&label=release&style=flat-square" alt="最新版本"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0 或更新版本">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-blue?style=flat-square" alt="Apache License 2.0"></a>
</p>

<p align="center">
  <a href="README.md">English</a> · <a href="README.zh-CN.md">简体中文</a> · <strong>繁體中文</strong>
</p>

NReader 是一款 Android 閱讀器，目前支援 nhentai。你可以瀏覽和收藏畫廊，
並使用可自訂的閱讀器線上或離線閱讀。

<p align="center">
  <a href="https://github.com/TheSkyC/NReader/releases/latest"><strong>前往 Releases 下載 APK →</strong></a>
</p>

## 功能

- **探索畫廊：** 依關鍵字或標籤搜尋畫廊，篩選或隱藏標籤，並使用離線標籤目錄和
  選用的翻譯包探索內容。
- **依喜好閱讀：** 使用分頁、雙頁或連續閱讀模式，調整顯示效果、儲存書籤，
  並從上次的位置繼續閱讀。
- **管理收藏：** 下載畫廊，管理本機收藏和自訂狀態，並在裝置上儲存閱讀紀錄。
- **使用帳號：** 切換多個帳號，管理線上收藏和帳號標籤，閱讀或參與畫廊評論。
  部分操作需要帳號工作階段或 API 金鑰。
- **個人化設定：** 選擇淺色、深色或純黑主題，設定閱讀器，並使用 PIN 保護應用程式存取。

## 安裝

在 [NReader 發行頁面](https://github.com/TheSkyC/NReader/releases) 的 **Assets** 中，
根據裝置的 Android 版本下載對應 APK：

| APK | Android 版本 |
| --- | --- |
| `minApi28` | Android 9 或更新版本（建議） |
| `minApi26` | Android 8 或更新版本 |

## 建置

使用 JDK 17 或更新版本、Android SDK 平台 36 和儲存庫附帶的 Gradle Wrapper。
設定 `JAVA_HOME`，並透過 `ANDROID_HOME` 或已忽略的 `local.properties` 設定 SDK。
建置兩個偵錯版本：

**Windows（PowerShell）**

```powershell
.\gradlew.bat assembleDebug
```

**Linux**

```sh
./gradlew assembleDebug
```

APK 儲存在 `app/build/outputs/apk/` 下。偵錯版本預設遮罩畫廊封面和閱讀圖片；
偵錯行為、簽署、測試和發行設定請參閱[開發指南](docs/development.md)。

## 文件與貢獻

- [文件索引](docs/README.md) — 技術約定、分發、在地化和裝置驗證。
- [標籤翻譯指南](docs/tag-translation-contributions.md) — 透過 Pull Request 貢獻翻譯。
- [更新日誌](CHANGELOG.md) — NReader 的版本歷史。
- [安全政策](SECURITY.md) — 私下回報安全漏洞。

## 致謝與授權

NReader 獨立維護，衍生自 maxwai 的
[NClientV3](https://github.com/maxwai/NClientV3)；NClientV3 基於 Dar9586 的
[NClientV2](https://github.com/Dar9586/NClientV2)。上游貢獻者和使用的函式庫見
[致謝](docs/credits.md)。

NReader 的修改部分版權所有 © 2026 TheSkyC，原作者保留其作品的版權。
本專案以 [Apache License 2.0](LICENSE) 發行；署名和第三方聲明見 [NOTICE](NOTICE)。
