# QsMusic

<details>
<summary>🌐 English · Choose language</summary>

[简体中文](../../README.md) · [繁體中文](zh-Hant.md) · **English** · [日本語](ja.md) · [한국어](ko.md) · [Français](fr.md) · [Deutsch](de.md) · [Español](es.md) · [Русский](ru.md) · [Português](pt.md)

</details>

Your favorite songs may live on different services. With QsMusic you can search, manage playlists, save favorites and play music in one Android app.

**[Download APK](https://qsmusic.qiersee.com/)** · [GitHub Releases](https://github.com/Qiersee/QsMusic/releases/latest) · [Release notes](https://github.com/Qiersee/QsMusic/releases) · Android 10 or later

For most devices, download the smaller ARM64 APK.

QsMusic is still young. We’re improving it, and some features may feel unfinished.

<img src="1000-downloads.png" width="280" alt="QsMusic reached 1,000 downloads across GitHub and the official website on December 31, 2026">

## Screenshots

| Home | Now playing | Bilingual lyrics | Favorites across services |
| :---: | :---: | :---: | :---: |
| ![Home](../../screenshots/home.png) | ![Now playing](../../screenshots/player.png) | ![Bilingual lyrics](../../screenshots/lyrics.png) | ![Favorites across services](../../screenshots/favorites.png) |
| **Artist** | **Album tracks** | **Listening stats** | **Settings** |
| ![Artist](../../screenshots/artist.png) | ![Album tracks](../../screenshots/album.png) | ![Listening stats](../../screenshots/listening-stats.png) | ![Settings](../../screenshots/settings.png) |

## Listening

- **Search across services** — Find songs, albums or artists, or narrow results to one service.
- **Explore one service** — Open the Platforms tab to browse recommendations, charts or personal playlists. This tab is in preview.
- **Your library** — Browse playlists, favorites and recent plays, pull to refresh, and edit playlist titles and covers (synced to the service or saved locally, with one-tap restore). Choose Light, Dark or Follow app appearance for Home and customize section order.
- **Up next** — Reorder the queue, tap directly to cycle playback modes, or set a custom sleep timer.
- **Playback and sound** — Queue local tracks, tune the equalizer, enable peak-aligned loudness normalization and choose a separate glass style for the mini player. Spotify also supports an on-demand Soloist playback engine with audio-reactive backgrounds and roam waveforms.
- **Follow the lyrics** — Hold the lyrics button at the bottom of the player to switch sources, with word-aware line wrapping. Adjust timing with live word-by-word preview, import lyrics or timelines from manual match, show floating lyrics, or highlight Latin letters in sequence when word timings are available.
- **Listen offline** — Turn on automatic caching and set a size limit. Where downloads are available, save tracks in batches to a folder you choose.
- **Discover music** — Identify a song playing nearby and get recommendations based on your local listening history.

NetEase Cloud Music, QQ Music, KuGou Music, Bilibili, Soda Music, Apple Music and YouTube Music are available by default. The screenshots also show the optional Spotify integration. Sign-in, search, playback and library features vary by service, account permissions, subscription, region and device.

Move settings, listening and search history, listening stats and lyric preferences with a ZIP backup. The archive is unencrypted and excludes credentials, music files and cloud playlists. Importing replaces the corresponding local data.

## Build a player with QsmCore

[QsmCore](https://github.com/Qiersee/QsmCore) is a Kotlin/JVM library extracted from QsMusic. Search multiple catalogs, manage a queue, keep your position when switching sources and display timed lyrics. Try the two demo sources offline or use the Android adapters. You supply the clients, sign-in and authorization for commercial services.

[Get started](https://github.com/Qiersee/QsmCore) · [API](https://github.com/Qiersee/QsmCore/blob/main/docs/api.md) · [Android](https://github.com/Qiersee/QsmCore/blob/main/docs/android.md) · [Add a provider](https://github.com/Qiersee/QsmCore/blob/main/docs/provider.md)

## App language

QsMusic supports ten languages and follows your system by default. To override it, go to **Me → Settings → App language**. This does not translate song titles, artist names, user playlists or lyrics.

## Requirements

Android 10 or later. Some services use the system WebView for sign-in and playback.

Android 10 and 11 use a lightweight frosted effect for navigation, the mini player and menus. Android 12 uses native blur. Android 13 and later also support glass refraction.

### Build from source

Install JDK 21 and Android SDK Platform 37.2. Open the project root in Android Studio or set `ANDROID_HOME` to your SDK directory and run the following command from the project root.

```sh
./gradlew :app:assembleDebug
```

On Windows, run `.\gradlew.bat :app:assembleDebug`. The APK is saved to `app/build/outputs/apk/debug/app-debug.apk`.

### Spotify integration (off by default)

1. Open **Me → Settings → Accounts → Spotify** and read the warning. [Spotify’s developer policy](https://developer.spotify.com/policy) restricts integration with other music services and lyrics. A personal Client ID does not grant permission to integrate or distribute.
2. Register `http://127.0.0.1:8989/login` as the redirect URI for your app in the [Spotify Developer Dashboard](https://developer.spotify.com/dashboard).
3. Only proceed if you have the necessary permissions. Enter your 32-character Client ID, check the confirmation box, enable Spotify and sign in on the authorization page. Never enter a client secret, token or password in the ID field.
4. Once signed in, you can choose between WebView and **Spotify Soloist** (ARM64, Android 10+). The official Soloist archive is downloaded on demand directly from Spotify and never redistributed in this repo or APK; if automatic download fails, import the signed `.qsm` manifest attached to the release. See [soloist/README.md](../../soloist/README.md).
5. To remove the stored ID and tokens, tap the checkbox next to Spotify and confirm. Disable Spotify before changing IDs. Signing out alone keeps the ID.

## Data and permissions

QsMusic stores your session, preferences, listening history and parts of your library on the device. After sign-in, playlists and favorites may sync in the background. Searches, playback, lyrics and artwork requests contact external services. Some queries share song and artist names with other platforms.

Song recognition requests microphone or system audio access, depending on the capture mode. QsMusic computes an audio fingerprint locally and sends it to Shazam. Only capture audio you have permission to use. Remove account details, sign-in QR codes, cookies and tokens before sharing screenshots or logs.

Send anonymous feedback from About QsMusic. Your message and any screenshot, device details or diagnostic summary you choose to include go to feedback.qiersee.com. Delete records in My feedback. Uninstalling or clearing app data removes access but leaves server records intact.

## Disclaimer

QsMusic is an independent, unofficial client. It is not affiliated with, endorsed by or acting on behalf of any music service. It grants no music rights, subscriptions or access to paid content. Music, lyrics, artwork, trademarks and other third-party content belong to their respective owners.

Only use accounts and content you are authorized to access. Follow applicable law and each service’s terms. Saving artwork does not grant rights to republish, commercialize or sublicense it.

Changes to third-party APIs or websites may disrupt sign-in, playback and library sync or restrict account access. Editing favorites and playlists may change your account on the service. Back up important data.

The software is provided as is. To the extent permitted by law, the authors and contributors do not guarantee availability, accuracy or fitness for a particular purpose and accept no liability for losses from use or inability to use it. Mandatory rights and liabilities remain unaffected.

## License

Original QsMusic code is available under the [MIT License](../../LICENSE). The optional `:soloist` compatibility module uses [Lelonio/Square](https://github.com/Lelonio/Square) (GPL-3.0) and Debian glibc/libgcc (LGPL-2.1-or-later / GPL-3.0 with GCC Runtime Library Exception), so combined binaries built with `:soloist` are distributed under GPL-3.0 (pass `-PqsSoloist=false` to build without it). Screenshots illustrate the interface; the license excludes third-party artwork, lyrics, artist photos and service logos. Other components and assets retain their own licenses. See [third-party notices](../../THIRD_PARTY_NOTICES.md) and [soloist/README.md](../../soloist/README.md).

AI contributed to a substantial part of this project.
