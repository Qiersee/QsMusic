# QsMusic

<details>
<summary>🌐 繁體中文 · 選擇語言 / Languages</summary>

[简体中文](../../README.md) · **繁體中文** · [English](en.md) · [日本語](ja.md) · [한국어](ko.md) · [Français](fr.md) · [Deutsch](de.md) · [Español](es.md) · [Русский](ru.md) · [Português](pt.md)

</details>

喜歡的歌散落在不同平台，聽歌時卻只想打開一個播放器。QsMusic 讓你在同一個 Android 應用程式裡搜尋、管理歌單、收藏和播放音樂。

**[官網下載 APK](https://qsmusic.qiersee.com/)** · [GitHub Releases](https://github.com/Qiersee/QsMusic/releases/latest) · [版本紀錄](https://github.com/Qiersee/QsMusic/releases) · Android 10 以上

絕大多數裝置只需下載容量較小的 ARM64 版。

這個專案的開發時間很短，還在持續改進，有些地方尚不成熟。

<img src="1000-downloads.png" width="280" alt="截至 2026 年 12 月 31 日，QsMusic 在 GitHub 和官網的累計下載量已達 1,000 次">

## 介面預覽

| 首頁 | 播放中 | 雙語歌詞 | 跨平台收藏 |
| :---: | :---: | :---: | :---: |
| ![首頁](../../screenshots/home.png) | ![播放中](../../screenshots/player.png) | ![雙語歌詞](../../screenshots/lyrics.png) | ![跨平台收藏](../../screenshots/favorites.png) |
| **藝人頁面** | **專輯曲目** | **聆聽統計** | **設定** |
| ![藝人頁面](../../screenshots/artist.png) | ![專輯曲目](../../screenshots/album.png) | ![聆聽統計](../../screenshots/listening-stats.png) | ![設定](../../screenshots/settings.png) |

## 聽音樂

- **跨平台搜尋** — 搜尋歌曲、專輯或藝人，也可以指定音樂來源。
- **瀏覽平台** — 在「平台」頁選擇音樂服務，查看推薦、排行榜或個人歌單。此頁面仍在預覽階段。
- **個人資料庫** — 瀏覽歌單、收藏和最近播放，自訂首頁內容與順序。
- **播放佇列** — 調整接下來要聽的歌曲，或自訂睡眠計時器的時間。
- **播放與音效** — 將本機音樂加入佇列，調整等化器和響度平衡，也能單獨設定迷你播放器的玻璃材質。
- **同步歌詞** — 長按播放器底部的歌詞按鈕切換來源。可調整時間偏移、顯示懸浮歌詞，並讓有逐詞時間標記的西文歌詞逐字母亮起。
- **離線聆聽** — 設定自動快取和容量上限。支援下載的平台還能批次下載歌曲並指定儲存資料夾。
- **探索音樂** — 辨識正在播放的歌曲，依裝置上的聆聽紀錄取得推薦。

預設支援網易雲音樂、QQ 音樂、酷狗音樂、嗶哩嗶哩、汽水音樂、Apple Music 和 YouTube Music。截圖也展示了選用的 Spotify 整合。登入、搜尋、播放和資料庫功能因平台、帳號權限、訂閱、地區及裝置而異。

換手機時，可用 ZIP 移轉設定、播放與搜尋紀錄、聆聽統計及歌詞偏好。備份未加密，不含登入憑證、音樂檔案或雲端歌單。匯入會覆寫對應的本機資料。

## 用 QsmCore 打造播放器

[QsmCore](https://github.com/Qiersee/QsmCore) 是從 QsMusic 獨立出來的 Kotlin/JVM 程式庫，提供跨曲庫搜尋、播放佇列、切換音源時保留進度、同步歌詞與 Android 介接工具。可先用兩個本機範例音源離線試聽。商業平台的用戶端、登入與授權需自行實作。

[中文入門](https://github.com/Qiersee/QsmCore/blob/main/README_CN.md) · [API](https://github.com/Qiersee/QsmCore/blob/main/docs/api.md) · [Android](https://github.com/Qiersee/QsmCore/blob/main/docs/android.md) · [加入音源](https://github.com/Qiersee/QsmCore/blob/main/docs/provider_CN.md)

## 介面語言

支援十種語言，預設跟隨系統。可在「我的 → 設定 → App 語言」切換。歌名、藝人名稱、使用者建立的歌單與歌詞原文不會隨之翻譯。

## 系統需求

需要 Android 10 或更新版本。部分平台的登入與播放需使用系統 WebView。

Android 10 和 11 在底欄、迷你播放器和選單使用輕量霧面效果，Android 12 使用系統模糊效果，Android 13 以上支援液態玻璃折射。

### 從原始碼建置

安裝 JDK 21 和 Android SDK Platform 37.2。用 Android Studio 開啟專案根目錄，或將 `ANDROID_HOME` 指向 Android SDK，再於根目錄執行下列指令。

```sh
./gradlew :app:assembleDebug
```

Windows 請執行 `.\gradlew.bat :app:assembleDebug`。安裝檔位於 `app/build/outputs/apk/debug/app-debug.apk`。

### Spotify 整合（預設關閉）

1. 在「我的 → 設定 → 帳號」點選 Spotify 並閱讀風險說明。[Spotify 開發者政策](https://developer.spotify.com/policy)限制與其他音樂服務及歌詞的整合。個人 Client ID 不代表取得整合或散布授權。
2. 在 [Spotify 開發者控制台](https://developer.spotify.com/dashboard)為自己的應用程式登記重新導向網址 `http://127.0.0.1:8989/login`。
3. 僅在具備必要權限時輸入自己的 32 字元 Client ID，勾選確認並啟用，再到 Spotify 授權頁登入。請勿在 ID 欄位輸入 Client Secret、權杖或密碼。
4. 點選 Spotify 左側核取方塊並確認停用，即可移除本機的 Client ID 與登入權杖。更換 ID 前請先停用。僅登出會保留 ID。

## 資料與權限

應用程式會在裝置上儲存登入狀態、偏好、聆聽紀錄和部分資料庫快取。登入後可能在背景同步歌單與收藏。搜尋、播放、歌詞與封面請求會連線到外部服務，部分查詢會將歌名與藝人資訊傳送到其他平台。

聽歌辨識會依所選模式要求麥克風或系統音訊擷取權限，在本機計算音訊指紋後傳送給 Shazam。請只擷取有權使用的音訊。分享截圖或記錄前請移除帳號資料、登入 QR 碼、Cookie 和權杖。

在「關於 QsMusic」可匿名回饋。訊息和選擇附上的截圖、裝置資訊或診斷摘要會送至 feedback.qiersee.com。可在「我的回饋」刪除紀錄。解除安裝或清除資料後將無法存取，伺服器上的紀錄仍會保留。

## 免責聲明

QsMusic 為獨立的非官方用戶端，與各平台沒有隸屬、代理或背書關係。專案不提供音樂版權、會員資格或付費內容存取權。音樂、歌詞、封面、商標及其他第三方內容的權利歸各權利人所有。

請僅使用有權存取的帳號和內容，並遵守適用法律與各平台的服務條款。儲存封面不代表取得再發布、商用或轉授權的權利。

第三方介面或網頁變動可能導致登入失效、播放中斷、帳號受限或資料庫同步異常。收藏與歌單操作可能直接修改平台帳號內的資料，重要內容請另行備份。

本軟體按現狀提供。在法律允許的範圍內，作者及貢獻者不保證服務持續可用、結果準確或適合特定用途，亦不對使用或無法使用所致的損失負責。依法不得排除或限制的權責仍然適用。

## 授權

QsMusic 自有程式碼採用 [MIT 授權條款](../../LICENSE)。截圖僅供展示，當中的封面、歌詞、藝人照片與平台標誌不在 MIT 授權範圍內。第三方元件與素材保留原有授權，詳見[第三方聲明](../../THIRD_PARTY_NOTICES.md)。

本專案有大量內容由 AI 參與創作。
