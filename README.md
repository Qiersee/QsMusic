# QsMusic

<details>
<summary>🌐 简体中文 · 选择语言 / Languages</summary>

**简体中文** · [繁體中文](docs/readme/zh-Hant.md) · [English](docs/readme/en.md) · [日本語](docs/readme/ja.md) · [한국어](docs/readme/ko.md) · [Français](docs/readme/fr.md) · [Deutsch](docs/readme/de.md) · [Español](docs/readme/es.md) · [Русский](docs/readme/ru.md) · [Português](docs/readme/pt.md)

</details>

此项目的开发时间很短，尚在进步，仍有不成熟的地方。

喜欢的歌散落在不同平台，听歌时却只想打开一个播放器。QsMusic 把搜索、歌单、收藏和播放放在同一个 Android 应用里。

## 界面预览

| 首页 | 正在播放 | 双语歌词 | 跨平台收藏 |
| :---: | :---: | :---: | :---: |
| ![首页：聆听今日精选、漫游与时下流行](screenshots/home.png) | ![全屏播放与专辑封面](screenshots/player.png) | ![同步滚动的歌词与译文](screenshots/lyrics.png) | ![长按星标查看各平台的收藏状态](screenshots/favorites.png) |
| **艺人主页** | **专辑曲目** | **听歌统计** | **设置** |
| ![艺人主页与热门歌曲](screenshots/artist.png) | ![专辑信息与曲目列表](screenshots/album.png) | ![听歌时长与各平台占比](screenshots/listening-stats.png) | ![播放偏好与平台设置](screenshots/settings.png) |

## 听歌

- **跨平台搜索**　按歌曲、专辑或艺人查找，也可以指定音源。
- **个人资料库**　浏览歌单、收藏和最近播放，按自己的习惯调整首页内容。
- **播放与歌词**　查看同步歌词、调整歌词时间、管理待播队列，或设置睡眠定时。
- **发现音乐**　通过听歌识曲查找正在播放的歌曲，结合本地收听记录获取推荐。

默认支持接入网易云音乐、QQ 音乐、酷狗音乐、Apple Music 和 YouTube Music。截图包含可选的 Spotify 集成。各平台的登录、搜索、播放与资料库功能有所不同，可用范围取决于账号权限、订阅、地区和设备环境。

## 界面语言

支持十种界面语言，默认跟随系统，也可以在「我的 → 设置 → 应用语言」中单独选择。切换界面语言不会翻译歌名、艺人名、用户创建的歌单或歌词原文。

## 运行环境

需要 Android 13 或更高版本。部分平台的登录和播放依赖系统 WebView。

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
4. 点按 Spotify 左侧复选框并确认停用，可清除本机应用保存的 Client ID 和登录令牌。更换 ID 时先停用，再重新配置。仅退出账号会保留 Client ID。

## 数据与权限

应用会在设备上保存登录状态、偏好、听歌记录和部分资料库缓存。登录后，应用可能在后台同步歌单和收藏。搜索、播放、歌词及封面请求会访问相应的外部服务，部分查询会向其他平台发送歌曲和艺人信息。

听歌识曲会按所选方式请求麦克风或系统音频采集权限，在设备上计算音频签名并发送给 Shazam。请仅采集有权使用的音频。分享问题截图或日志前，请移除账号、登录二维码、Cookie 和令牌。

## 免责声明

QsMusic 是独立的非官方客户端，与所接入的音乐平台没有隶属、代理或背书关系。项目不提供音乐版权、会员资格或付费内容的访问授权。音乐、歌词、封面、商标及其他第三方内容的权利由各自权利人保留。

请仅使用有权访问的账号和内容，遵守适用法律及相关平台的服务条款。保存封面等功能不授予再次发布、商用或转授权的权利。

部分功能依赖第三方接口和网页行为。服务调整可能导致登录失效、播放中断、账号访问受限或资料库同步异常。收藏和歌单操作可能直接修改平台账户中的数据，重要内容请另行备份。

本软件按现状提供。在适用法律允许的范围内，作者及贡献者不保证服务持续可用、结果准确或适合特定用途，也不承担因使用或无法使用本软件产生的损失。依法不得排除或限制的责任仍然适用。

## 许可

QsMusic 自有代码采用 [MIT 许可证](LICENSE)。截图仅用于展示产品界面，其中的封面、歌词、艺人照片及平台标识不属于 MIT 授权范围。第三方组件和素材保留各自的许可，详见[第三方声明](THIRD_PARTY_NOTICES.md)。

本项目中有大量内容由 AI 参与创作，权利由创作者保留。
