# QsMusic

<details>
<summary>🌐 简体中文 · 选择语言 / Languages</summary>

**简体中文** · [繁體中文](docs/readme/zh-Hant.md) · [English](docs/readme/en.md) · [日本語](docs/readme/ja.md) · [한국어](docs/readme/ko.md) · [Français](docs/readme/fr.md) · [Deutsch](docs/readme/de.md) · [Español](docs/readme/es.md) · [Русский](docs/readme/ru.md) · [Português](docs/readme/pt.md)

</details>

喜欢的歌散落在不同平台，听歌时却只想打开一个播放器。用 QsMusic，你可以在 Android 上搜索多个曲库，把手机里的音乐和在线歌曲加入同一条播放队列。

**[官网下载 APK](https://qsmusic.qiersee.com/)** · [GitHub Releases](https://github.com/Qiersee/QsMusic/releases/latest) · [版本记录](https://github.com/Qiersee/QsMusic/releases) · Android 10 及以上

绝大多数设备只需下载体积更小的 ARM64 版。

这个项目的开发时间很短，仍有不成熟的地方。

<img src="docs/readme/1000-downloads.png" width="280" alt="截至 2026 年 12 月 31 日，QsMusic 在 GitHub 和官网的累计下载量已达 1,000 次">

## 界面预览

| 首页 | 正在播放 | 双语歌词 | 跨平台收藏 |
| :---: | :---: | :---: | :---: |
| ![首页：聆听今日精选、漫游与时下流行](screenshots/home.png) | ![全屏播放与专辑封面](screenshots/player.png) | ![同步滚动的歌词与译文](screenshots/lyrics.png) | ![长按星标查看各平台的收藏状态](screenshots/favorites.png) |
| **艺人主页** | **专辑曲目** | **听歌统计** | **设置** |
| ![艺人主页与热门歌曲](screenshots/artist.png) | ![专辑信息与曲目列表](screenshots/album.png) | ![听歌时长与各平台占比](screenshots/listening-stats.png) | ![播放偏好与平台设置](screenshots/settings.png) |

## 听歌

- **跨平台搜索**　按歌曲、专辑或艺人查找，也可以指定音源。
- **浏览平台**　在「平台」页选择一个音乐服务，浏览它的推荐、榜单或个人歌单。这个页面仍在预览中。
- **个人资料库**　浏览歌单、收藏和最近播放，支持下拉刷新与编辑歌单名称和封面（可同步上传平台或本地保存，并可恢复平台原样式）；首页支持独立浅色 / 深色 / 跟随全局外观与模块排序。
- **播放队列**　调整接下来要听的歌曲，直接点击切换顺序 / 循环 / 随机模式，也可以在睡前设定音乐停止播放的时间。
- **播放与音效**　把本地音乐加入队列，调整均衡器和最大响度均衡，为迷你播放器单独选择玻璃材质。Spotify 另支持按需下载安装的 Soloist 播放方式，支持音频响应动态背景与漫游声波。
- **人声分离和单曲音效**　在支持的播放方式下，下载端侧模型即可调节人声与伴奏。全曲、人声和伴奏可分别选择预设与强度，也可以只在当前播放时使用，或为这首歌保存配置。
- **跟着歌词唱**　长按播放器底部的歌词按钮切换来源，按空格与词边界智能换行。支持调整时间偏移并实时逐字预览、在手动匹配页导入歌词或时间轴、显示悬浮歌词，也能让带逐词时间戳的西文歌词逐字母高亮。
- **离线收听**　设置自动缓存和容量上限。在支持下载的平台上，可以批量下载歌曲并选择保存目录。
- **发现音乐**　通过听歌识曲查找正在播放的歌曲，结合本地收听记录获取推荐。

可接入网易云音乐、QQ 音乐、酷狗音乐、哔哩哔哩、汽水音乐、Apple Music 和 YouTube Music。Spotify 默认关闭，需自行配置 Client ID。各平台可用功能取决于账号权限、订阅、地区和设备环境。

换手机时，可以用 ZIP 迁移设置、播放与搜索记录、听歌统计和歌词偏好。备份未加密，不含登录凭据、音乐文件或云端歌单。导入会覆盖对应的本地数据。

## 用 QsmCore 构建播放器

想在自己的播放器里搜索多个曲库、切换音源时保留进度，或同步显示歌词？我们把这些能力从 QsMusic 独立成了 [QsmCore](https://github.com/Qiersee/QsmCore)。这个 Kotlin/JVM 库提供播放队列和 Android 适配器，可先用两个本地示例音源离线体验。接入商业平台时，需自行提供服务客户端、登录和授权逻辑。

[中文入门](https://github.com/Qiersee/QsmCore/blob/main/README_CN.md) · [API](https://github.com/Qiersee/QsmCore/blob/main/docs/api.md) · [Android](https://github.com/Qiersee/QsmCore/blob/main/docs/android.md) · [接入音源](https://github.com/Qiersee/QsmCore/blob/main/docs/provider_CN.md)

## 界面语言

支持十种界面语言，默认跟随系统，也可以在「我的 → 设置 → 应用语言」中单独选择。切换界面语言不会翻译歌名、艺人名、用户创建的歌单或歌词原文。

## 运行环境

需要 Android 10 或更高版本。部分平台的登录和播放依赖系统 WebView。

Android 10 和 11 在底栏、迷你播放器和菜单上使用轻量磨砂效果，Android 12 使用系统模糊，Android 13 及以上支持液态玻璃折射。

### 从源码构建

准备 JDK 21 和 Android SDK Platform 37.2。用 Android Studio 打开项目根目录，或将 `ANDROID_HOME` 指向 Android SDK 后运行以下命令。

```sh
./gradlew :app:assembleDebug
```

Windows 下使用 `.\gradlew.bat :app:assembleDebug`。生成的安装包位于 `app/build/outputs/apk/debug/app-debug.apk`。

### Spotify 集成（默认关闭）

1. 在「我的 → 设置 → 账号」点按 Spotify，阅读风险说明。[Spotify 开发者政策](https://developer.spotify.com/policy)限制与其他音乐服务及歌词的整合。个人 Client ID 不代表获得整合或分发授权。
2. 在 [Spotify 开发者控制台](https://developer.spotify.com/dashboard) 为自己的应用登记回调地址 `http://127.0.0.1:8989/login`。
3. 仅在具备所需权限时输入自己的 32 位 Client ID，勾选确认并启用，然后在 Spotify 授权页登录。请勿在 Client ID 输入框中填写 Client Secret、令牌或密码。
4. 登录成功后，可在 Spotify 账号页选择 WebView 或 **Spotify Soloist** 播放方式（ARM64，Android 10 及以上）。Soloist 官方程序由用户设备按需从 Spotify 下载，不随仓库或安装包分发；如内置下载受网络影响，也可在账号页导入 Release 中附带的 `.qsm` 签名清单。详见 [soloist/README.md](soloist/README.md)。
5. 点按 Spotify 左侧复选框并确认停用，可清除本机应用保存的 Client ID 和登录令牌。更换 ID 时先停用，再重新配置。仅退出账号会保留 Client ID。

## 数据与权限

应用会在设备上保存登录状态、偏好、听歌记录和部分资料库缓存。登录后，应用可能在后台同步歌单和收藏。搜索、播放、歌词及封面请求会访问相应的外部服务，部分查询会向其他平台发送歌曲和艺人信息。

听歌识曲会按所选方式请求麦克风或系统音频采集权限，在设备上计算音频签名并发送给 Shazam。请仅采集有权使用的音频。分享问题截图或日志前，请移除账号、登录二维码、Cookie 和令牌。

在「我的 → 关于 QsMusic → 反馈与建议」中可以匿名反馈。提交时，正文和你选择附带的截图、设备信息或诊断摘要会发送至 feedback.qiersee.com。可在「我的反馈」中删除记录。卸载或清除数据会失去访问权，不会自动删除服务器上的记录。

## 免责声明

QsMusic 是独立的非官方客户端，与所接入的音乐平台没有隶属、代理或背书关系。项目不提供音乐版权、会员资格或付费内容的访问授权。音乐、歌词、封面、商标及其他第三方内容的权利由各自权利人保留。

请仅使用有权访问的账号和内容，遵守适用法律及相关平台的服务条款。保存封面等功能不授予再次发布、商用或转授权的权利。

部分功能依赖第三方接口和网页行为。服务调整可能导致登录失效、播放中断、账号访问受限或资料库同步异常。收藏和歌单操作可能直接修改平台账户中的数据，重要内容请另行备份。

本软件按现状提供。在适用法律允许的范围内，作者及贡献者不保证服务持续可用、结果准确或适合特定用途，也不承担因使用或无法使用本软件产生的损失。依法不得排除或限制的责任仍然适用。

## 许可

QsMusic 自有代码采用 [MIT 许可证](LICENSE)。可选的 `:soloist` 兼容层模块基于 [Lelonio/Square](https://github.com/Lelonio/Square)（GPL-3.0）及 Debian glibc/libgcc（LGPL-2.1-or-later / GPL-3.0 with GCC Runtime Library Exception），启用该模块构建的组合发行包遵循 GPL-3.0；构建时可传入 `-PqsSoloist=false` 排除该模块。截图仅用于展示产品界面，其中的封面、歌词、艺人照片及平台标识不属于开源授权范围。第三方组件和素材保留各自的许可，详见[第三方声明](THIRD_PARTY_NOTICES.md)与 [soloist/README.md](soloist/README.md)。

本项目中有大量内容由 AI 参与创作，权利由创作者保留。
