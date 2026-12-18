# QsMusic

<details>
<summary>🌐 한국어 · 언어 선택 / Languages</summary>

[简体中文](../../README.md) · [繁體中文](zh-Hant.md) · [English](en.md) · [日本語](ja.md) · **한국어** · [Français](fr.md) · [Deutsch](de.md) · [Español](es.md) · [Русский](ru.md) · [Português](pt.md)

</details>

좋아하는 노래가 여러 서비스에 흩어져 있어도 하나의 앱에서 들을 수 있습니다. QsMusic은 검색, 플레이리스트, 즐겨찾기와 재생을 한곳에 모은 Android 음악 플레이어입니다.

**[APK 다운로드](https://qsmusic.qiersee.com/)** · [GitHub Releases](https://github.com/Qiersee/QsMusic/releases/latest) · [출시 기록](https://github.com/Qiersee/QsMusic/releases) · Android 13 이상

개발을 시작한 지 얼마 되지 않아 아직 부족한 부분이 있습니다. 계속 개선하고 있습니다.

## 화면 미리 보기

| 홈 | 지금 재생 중 | 가사와 번역 | 서비스별 즐겨찾기 |
| :---: | :---: | :---: | :---: |
| ![홈](../../screenshots/home.png) | ![지금 재생 중](../../screenshots/player.png) | ![가사와 번역](../../screenshots/lyrics.png) | ![서비스별 즐겨찾기](../../screenshots/favorites.png) |
| **아티스트** | **앨범 수록곡** | **청취 통계** | **설정** |
| ![아티스트](../../screenshots/artist.png) | ![앨범 수록곡](../../screenshots/album.png) | ![청취 통계](../../screenshots/listening-stats.png) | ![설정](../../screenshots/settings.png) |

## 음악 듣기

- **통합 검색** — 곡, 앨범, 아티스트를 검색하거나 특정 서비스로 결과를 좁힐 수 있습니다.
- **서비스별 탐색** — 미리보기 단계인 ‘플랫폼’ 탭에서 서비스별 추천, 차트, 내 플레이리스트를 살펴보세요.
- **내 보관함** — 플레이리스트, 즐겨찾기, 최근 재생 목록을 확인하고 홈에 표시할 항목과 순서를 정하세요.
- **재생 대기열** — 재생 순서를 바꾸거나 원하는 시간에 음악이 멈추도록 취침 타이머를 설정하세요.
- **재생과 음향** — 기기의 곡을 대기열에 추가하고 이퀄라이저와 음량 평준화를 설정하세요. 미니 플레이어의 유리 질감도 따로 선택할 수 있습니다.
- **가사 따라가기** — 플레이어 하단의 가사 버튼을 길게 눌러 출처를 바꾸세요. 가사 시간 조정과 플로팅 가사를 지원하며, 단어별 시간 정보가 있는 로마자 가사는 한 글자씩 강조할 수 있습니다.
- **오프라인 감상** — 자동 캐시와 용량 한도를 설정하세요. 다운로드를 지원하는 서비스에서는 저장 폴더를 선택해 여러 곡을 한 번에 받을 수 있습니다.
- **음악 발견** — 주변에서 들리는 곡을 찾거나 기기의 청취 기록을 바탕으로 추천을 받으세요.

기본으로 NetEase Cloud Music, QQ Music, KuGou Music, Bilibili, Soda Music, Apple Music, YouTube Music을 지원합니다. 화면 예시에는 선택 사항인 Spotify도 포함됩니다. 로그인, 검색, 재생, 보관함 기능은 서비스, 계정 권한, 구독, 지역과 기기에 따라 다릅니다.

ZIP 백업으로 설정, 재생 및 검색 기록, 감상 통계와 가사 설정을 옮길 수 있습니다. 백업은 암호화되지 않으며 로그인 정보, 음악 파일, 클라우드 플레이리스트는 포함하지 않습니다. 가져오면 해당 기기 데이터가 덮어써집니다.

## QsmCore로 플레이어 만들기

QsMusic에서 분리한 Kotlin/JVM 라이브러리인 [QsmCore](https://github.com/Qiersee/QsmCore)는 여러 음원 서비스 검색, 재생 대기열, 음원 전환 시 재생 위치 유지, 동기화 가사를 지원합니다. Android 어댑터와 오프라인 데모 음원 두 개를 제공합니다. 상용 서비스 클라이언트와 로그인, 권한 부여는 직접 구현해야 합니다.

[시작하기](https://github.com/Qiersee/QsmCore) · [API](https://github.com/Qiersee/QsmCore/blob/main/docs/api.md) · [Android](https://github.com/Qiersee/QsmCore/blob/main/docs/android.md) · [음원 제공자 추가](https://github.com/Qiersee/QsmCore/blob/main/docs/provider.md)

## 화면 언어

10개 언어를 지원하며 기본값은 시스템 언어입니다. **내 정보 → 설정 → 앱 언어**에서 변경할 수 있습니다. 곡명, 아티스트 이름, 사용자가 만든 플레이리스트와 가사 원문은 번역되지 않습니다.

## 사용 환경

Android 13 이상이 필요합니다. 일부 서비스는 로그인과 재생에 시스템 WebView를 사용합니다.

### 소스에서 빌드하기

JDK 21과 Android SDK Platform 37.2를 설치하세요. Android Studio에서 프로젝트 루트를 열거나 `ANDROID_HOME` 에 SDK 경로를 지정하고 루트에서 다음 명령을 실행하세요.

```sh
./gradlew :app:assembleDebug
```

Windows에서는 `.\gradlew.bat :app:assembleDebug` 을 실행하세요. APK는 `app/build/outputs/apk/debug/app-debug.apk` 에 생성됩니다.

### Spotify 연동(기본값 꺼짐)

1. **내 정보 → 설정 → 계정**에서 Spotify를 선택해 주의사항을 읽으세요. [Spotify 개발자 정책](https://developer.spotify.com/policy)은 다른 음악 서비스 및 가사와의 통합을 제한합니다. 개인 Client ID만으로는 연동이나 배포 권한을 얻을 수 없습니다.
2. [Spotify 개발자 대시보드](https://developer.spotify.com/dashboard)에서 본인의 앱에 리디렉션 URI `http://127.0.0.1:8989/login` 를 등록하세요.
3. 필요한 허가를 받은 경우에만 본인의 32자 Client ID를 입력하고 확인란을 선택해 활성화한 뒤 Spotify 인증 페이지에서 로그인하세요. ID 입력란에는 Client Secret, 토큰, 비밀번호를 입력하지 마세요.
4. Spotify 왼쪽의 체크박스를 누르고 비활성화를 확인하면 기기에서 ID와 로그인 토큰이 삭제됩니다. ID를 바꾸려면 먼저 비활성화하세요. 로그아웃만 하면 ID는 유지됩니다.

## 데이터와 권한

로그인 상태, 환경설정, 청취 기록과 보관함 캐시 일부를 기기에 저장합니다. 로그인 후 플레이리스트와 즐겨찾기가 백그라운드에서 동기화될 수 있습니다. 검색, 재생, 가사 및 표지 요청은 외부 서비스를 사용하며 일부 요청은 곡명과 아티스트 정보를 다른 서비스에 전송합니다.

음악 인식 방식에 따라 마이크 또는 시스템 오디오 캡처 권한을 요청합니다. 기기에서 오디오 지문을 생성해 Shazam에 보냅니다. 사용 권한이 있는 오디오만 캡처하세요. 화면이나 로그를 공유하기 전에 계정 정보, 로그인 QR 코드, 쿠키와 토큰을 지우세요.

## 면책 조항

QsMusic은 독립적인 비공식 클라이언트이며 각 서비스를 대리하거나 제휴 또는 보증을 받지 않습니다. 음악 저작권, 구독이나 유료 콘텐츠 접근 권한을 제공하지 않습니다. 음악, 가사, 앨범 표지, 상표 등은 각 권리자에게 귀속됩니다.

사용 권한이 있는 계정과 콘텐츠만 이용하고 관련 법률과 서비스 약관을 준수하세요. 표지를 저장해도 재배포, 상업적 이용이나 재허가 권리가 생기지 않습니다.

외부 API나 웹사이트 변경으로 로그인, 재생, 동기화에 문제가 생기거나 계정이 제한될 수 있습니다. 즐겨찾기와 플레이리스트 변경은 서비스 계정에 직접 반영될 수 있으므로 중요한 자료는 백업하세요.

소프트웨어는 있는 그대로 제공됩니다. 법이 허용하는 범위에서 작성자와 기여자는 지속적인 이용 가능성, 정확성이나 특정 목적 적합성을 보증하지 않으며 이용 또는 이용 불가로 인한 손해에 책임지지 않습니다. 법으로 배제할 수 없는 권리와 책임은 유지됩니다.

## 라이선스

QsMusic 자체 코드에는 [MIT 라이선스](../../LICENSE)가 적용됩니다. 화면 예시의 표지, 가사, 아티스트 사진과 로고는 제외됩니다. 타사 구성 요소와 자료에는 각각의 라이선스가 적용됩니다. [타사 고지](../../THIRD_PARTY_NOTICES.md)를 참조하세요.

이 프로젝트의 많은 부분을 만드는 데 AI가 참여했습니다.
