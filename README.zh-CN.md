# NReader

[English](README.md) | 简体中文 | [繁體中文](README.zh-TW.md)

NReader 是一款 Android 阅读器，目前支持 nhentai。你可以浏览和收藏画廊，
使用可自定义的阅读器在线或离线阅读，并借助离线标签目录和可选翻译包探索内容。

## 功能

- **发现画廊：** 浏览画廊，按关键词或标签搜索，并筛选或隐藏标签。离线标签目录和
  可选翻译包可以帮助你查找内容。
- **按喜好阅读：** 使用分页、双页或连续阅读模式，调整显示效果、保存书签，
  并从上次的位置继续阅读。
- **管理收藏：** 下载画廊，管理本地收藏和自定义状态，并在设备上保存阅读历史。
- **使用账号：** 切换多个账号，管理在线收藏和账号标签，阅读或参与画廊评论。
  部分操作需要账号会话或 API 密钥。
- **个性化设置：** 选择浅色、深色或纯黑主题，配置阅读器，并使用 PIN 保护应用访问。

## 安装

打开 [NReader 发布页面](https://github.com/TheSkyC/NReader/releases)，在对应版本的
**Assets** 中下载适合设备的 APK：

| APK | Android 版本 |
| --- | --- |
| `minApi28` | Android 9 或更高版本（推荐） |
| `minApi26` | Android 8 或更高版本 |

## 构建

使用 JDK 17 或更高版本、Android SDK 平台 36 和仓库附带的 Gradle Wrapper。
配置 `JAVA_HOME`，并通过 `ANDROID_HOME` 或已忽略的 `local.properties` 配置 SDK。
在 Windows 上，可使用以下命令构建两个调试版本：

```powershell
.\gradlew.bat assembleDebug
```

调试行为、签名、测试和发布配置请参阅[开发指南](docs/development.md)。

## 文档与贡献

- [文档索引](docs/README.md) — 技术约定、分发、本地化和设备验证。
- [标签翻译指南](docs/tag-translation-contributions.md) — 通过 Pull Request 贡献翻译。
- [更新日志](CHANGELOG.md) — NReader 的版本历史。
- [安全政策](SECURITY.md) — 私下报告安全漏洞。

以上文档目前为英文。

## 致谢与许可

NReader 独立维护，衍生自 maxwai 的
[NClientV3](https://github.com/maxwai/NClientV3)；NClientV3 基于 Dar9586 的
[NClientV2](https://github.com/Dar9586/NClientV2)。上游贡献者和使用的库见
[致谢](docs/credits.md)。

NReader 的修改部分版权所有 © 2026 TheSkyC，原作者保留其作品的版权。
本项目以 [Apache License 2.0](LICENSE) 发布；署名和第三方声明见 [NOTICE](NOTICE)。
