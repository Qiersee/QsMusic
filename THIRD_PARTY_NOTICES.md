# 第三方说明

本项目的 [MIT 许可证](LICENSE) 仅适用于 QsMusic 有权许可的自有代码。下列上游作品保留各自许可与署名。平台上的音乐、封面、歌词、商标及账户访问权不随源码授予。

## 随源码提供的组件

- [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) · Copyright 2025 Kyant · [Apache-2.0](third-party/AndroidLiquidGlass-LICENSE.txt)。`core/designsystem` 的 `component/liquid` 中包含改编的 LiquidBottomTabs、InteractiveHighlight、DragGestureInspector 和 DampedDragAnimation。改动包括适配 QsMusic 包名、底栏尺寸、按压跟踪及手势。GlassControls 也参考了 LiquidButton。原文件头保留出处。
- [jump3r 1.0.5](https://git.iem.at/sciss/jump3r) · [LGPL-2.1-or-later](third-party/LGPL-2.1.txt)。MP3 编码使用未经修改的 jump3r，作者包括 The L.A.M.E. project、Ken Händel、Vadym Vikulin 和 Hanns Holger Rutz。[对应源码](third-party/jump3r-1.0.5-sources.jar)随仓库提供。可将修改后的库作为本地依赖替换 core/data 中的 libs.jump3r 并按 README 重新构建。允许为调试库的修改而进行逆向工程。
- [Glasmio](https://github.com/NEORUAA/Glasmio) · [Apache-2.0](third-party/Glasmio-LICENSE.txt)。`third-party/glasmio-ui` 是 glasmio-ui 0.1.6 的修改副本，改动见该目录 `build.gradle.kts` 头部说明，不含上游的 Apple SF Symbols 与 Tapback 素材。玻璃按键与菜单使用 glasmio-glass 0.1.6。
- [Lelonio / Square (Soloist Runtime)](https://github.com/Lelonio/Square/tree/3a759d325f6b27d9c0ab1e38500118f58faee13b) · GPL-3.0。可选 `:soloist` 模块的兼容运行时改编自 Square，随附 Debian `glibc 2.41-12+deb13u5`（[LGPL-2.1-or-later](third-party/LGPL-2.1.txt)）及 `libgcc_s` / `libatomic`（GPL-3.0 with GCC Runtime Library Exception）。详情与对应源码说明见 [soloist/README.md](soloist/README.md)。Spotify Soloist 官方程序不随仓库或安装包分发。
- [ExecuTorch](https://github.com/pytorch/executorch) · BSD-3-Clause。[ONNX Runtime](https://github.com/microsoft/onnxruntime) · MIT。Android 绑定用于端侧人声分离和歌词处理，原生推理库与模型按需下载。相关 JNI 绑定包括 fbjni 和 SoLoader NativeLoader。
- [NeriPlayer](https://github.com/cwuom/NeriPlayer) · GPL-3.0。人声分离和歌词对齐的相关实现与模型来源见应用内端侧模型页。
- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) · Apache-2.0。端侧歌词对齐运行时的按需加载绑定参考自 sherpa-onnx，运行时库与模型由用户按需下载。
- [Google Material Design Icons](https://github.com/google/material-design-icons) · [Apache-2.0](third-party/Material-Icons-LICENSE.txt)。设计系统中的部分矢量图标沿用 Material Icons 路径，包括首页、搜索、收藏、星标和设置等，已适配 Android 矢量资源格式及主题着色。
- [Gradle Wrapper](https://github.com/gradle/gradle) · [Apache-2.0](third-party/gradle-wrapper-LICENSE.txt)。随附启动脚本和 Wrapper JAR。Gradle 发行包由 Wrapper 单独下载。

## 依赖

[运行时依赖清单](third-party/runtime.csv) 按 Gradle 解析后的模块和版本去重，包含各构建变体、POM 许可及链接。版本声明见 [libs.versions.toml](gradle/libs.versions.toml)。清单包括跨平台元数据和 BOM，不等同于 APK 中打包的文件数。

- AndroidX、Compose、Media3、Hilt、Kotlin、Coroutines、Serialization、Guava、Coil、OkHttp、ZXing、Backdrop 和 Shapes 等依赖声明 Apache-2.0。另见 [Jakarta Inject NOTICE](third-party/jakarta-inject-NOTICE.md)。
- DataStore 的外置 Protobuf 组件采用 [BSD-3-Clause](third-party/datastore-preferences-external-protobuf-1.3.0-LICENSE.txt)，另附 [Protobuf 上游声明](third-party/protobuf-LICENSE.txt)。
- Checker Framework Qualifiers 采用 [MIT](third-party/checker-qual-3.43.0-LICENSE.txt)。
- [JUnit 4](https://github.com/junit-team/junit4) 仅用于测试，POM 声明 EPL-1.0。

## 实现参考和外部服务

以下项目和服务为相关功能提供了技术参考，各自保留原有许可。

| 功能 | 参考项目或服务 |
| --- | --- |
| Spotify 公开页面解析 | [SpotifyScraper](https://pypi.org/project/spotifyscraper/)（[MIT](third-party/SpotifyScraper-LICENSE.txt)）、[OpenWeb](https://github.com/imoonkey/openweb)（[MIT](third-party/OpenWeb-LICENSE.txt)） |
| 网易云音乐 | [NeteaseCloudMusicApiEnhanced](https://github.com/NeteaseCloudMusicApiEnhanced/api-enhanced/blob/main/LICENSE)（MIT，Copyright (c) 2013-2022 Binaryify）。 |
| 酷狗概念版播放与每日领取、歌词长音动效设计参考 | [myMusic](https://github.com/mytv-android/myMusic)（AGPL-3.0） |
| 酷狗音乐 | [KuGouMusicApi](https://github.com/MakcRe/KuGouMusicApi)（[MIT](third-party/KuGouMusicApi-LICENSE.txt)）、[MoeKoeMusic](https://github.com/MoeKoeMusic/MoeKoeMusic)（GPL v2） |
| 音频签名算法 | [ShazamIO](https://github.com/shazamio/ShazamIO)（[MIT](third-party/ShazamIO-LICENSE.txt)）、[SongRec](https://github.com/marin-m/SongRec)（GPL v3） |
| YouTube Music 及推荐 | [Metrolist](https://github.com/MetrolistGroup/Metrolist)、[innertubex](https://github.com/MetrolistGroup/innertubex)、[OuterTune](https://github.com/OuterTune/OuterTune)（GPL v3），以及 OpenTune。 |
| 动态封面与歌词 | [animated-artworks](https://github.com/Batjrgal/animated-artworks) 的查询思路、[LRCLIB](https://lrclib.net) 歌词服务 |
| 哔哩哔哩音源与播放 | [BBPlayer](https://github.com/bbplayer-app/BBPlayer)（GPL-3.0）、[NeriPlayer](https://github.com/cwuom/NeriPlayer)（GPL-3.0） |
| 汽水音乐 | [qsyy](https://github.com/shiaho777/qsyy) |

播放器还会在运行时访问外部网页及 Spotify Web Playback SDK。使用相关服务时需自行满足各平台的账户要求和使用条款。
