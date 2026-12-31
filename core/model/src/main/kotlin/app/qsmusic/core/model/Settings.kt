package app.qsmusic.core.model

enum class ThemeMode(private val titleKey: UiText) {
    System(UiText.SystemDefault),
    Light(UiText.Light),
    Dark(UiText.Dark);

    val label: String get() = titleKey()
}

enum class LibraryLayout(private val titleKey: UiText) {
    Grid(UiText.Grid),
    List(UiText.List);

    val label: String get() = titleKey()
}

enum class NavStyle(private val titleKey: UiText) {
    Default(UiText.Default),
    B(UiText.StyleB);

    val label: String get() = titleKey()
}

enum class LyricAlignment(private val titleKey: UiText) {
    Start(UiText.Left),
    Center(UiText.Center),
    End(UiText.Right);

    val label: String get() = titleKey()
}

enum class TabReselect(private val titleKey: UiText, private val detailKey: UiText) {
    Root(UiText.TabHome, UiText.ReturnToTheFirstPageOfThis),
    Back(UiText.GoBack, UiText.GoBackOnePagePerTap),
    None(UiText.DoNothing, UiText.StayOnThisPage);

    val label: String get() = titleKey()
    val detail: String get() = detailKey()
}

enum class AudioQuality(private val titleKey: UiText, private val badgeKey: UiText, val neteaseLevel: String) {
    Standard(UiText.Standard, UiText.Standard, "standard"),
    Higher(UiText.High, UiText.Hq, "higher"),
    Exhigh(UiText.VeryHigh, UiText.VeryHigh, "exhigh"),
    Lossless(UiText.Lossless, UiText.Lossless, "lossless"),
    HiRes(UiText.HiRes, UiText.HiRes, "hires");

    val label: String get() = titleKey()
    val badge: String get() = badgeKey()
}

enum class PlatformFeature(private val titleKey: UiText) {
    Search(UiText.Search),
    Playback(UiText.PlaybackAndSourceSwitching),
    Lyrics(UiText.Lyrics),
    Library(UiText.PlaylistsAndFavorites);

    val label: String get() = titleKey()
}

fun Source.supportedFeatures(): List<PlatformFeature> = when (this) {
    Source.Netease, Source.Spotify, Source.QQ, Source.AppleMusic, Source.YouTube, Source.Qishui -> listOf(
        PlatformFeature.Search,
        PlatformFeature.Playback,
        PlatformFeature.Lyrics,
        PlatformFeature.Library,
    )
    Source.Kugou -> listOf(
        PlatformFeature.Library,
        PlatformFeature.Search,
        PlatformFeature.Playback,
        PlatformFeature.Lyrics,
    )
    Source.Bilibili -> listOf(
        PlatformFeature.Search,
        PlatformFeature.Playback,
        PlatformFeature.Library,
    )
    Source.Local -> listOf(
        PlatformFeature.Playback,
        PlatformFeature.Library,
    )
}

enum class NavBarMaterial(private val titleKey: UiText) {
    Frosted(UiText.FrostedGlass),
    Liquid(UiText.LiquidGlass);

    val label: String get() = titleKey()
}

enum class LyricScriptTarget {
    Off, Simplified, Traditional, AppLanguage;

    fun toggled() = if (this == Off) AppLanguage else Off
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val showLyricsByDefault: Boolean = true,
    val hideControlsOnLyricScroll: Boolean = true,
    val showTranslation: Boolean = true,
    val libraryLayout: LibraryLayout = LibraryLayout.Grid,
    val tabReselect: TabReselect = TabReselect.Root,
    val navStyle: NavStyle = NavStyle.Default,
    val miniMaterial: NavBarMaterial = NavBarMaterial.Liquid,
    val letterLyrics: Boolean = false,
    val lyricEffects: Boolean = true,
    val lyricSweep: Boolean = true,
    val lyricRebound: Boolean = true,
    val showLyricOptions: Boolean = true,
    val lyricScriptTarget: LyricScriptTarget = LyricScriptTarget.Off,
    val navBarMaterial: NavBarMaterial = NavBarMaterial.Liquid,
    val lyricAlignment: LyricAlignment = LyricAlignment.Start,
    val inlineLyric: Boolean = true,
    val inlineLyricDust: Boolean = true,
    /** Apple Music 式动态封面。 */
    val animatedArtwork: Boolean = true,
    val autoWifiQuality: Boolean = false,
    val autoCellularQuality: Boolean = false,
    val dimSingleTrack: Boolean = false,
    val shuffleQueueOnce: Boolean = false,
    val wifiQuality: AudioQuality = AudioQuality.Lossless,
    val cellularQuality: AudioQuality = AudioQuality.Exhigh,
    val platformFeatures: Map<Source, Set<PlatformFeature>> = Source.entries.associateWith { it.supportedFeatures().toSet() },
    val searchPriority: List<Source> = DefaultSourcePriority,
    val playbackPriority: List<Source> = DefaultSourcePriority,
    val recommendationOrder: List<Source> = DefaultSourcePriority,
    val hiddenRecommendations: Set<Source> = emptySet(),
    val chartOrder: List<Source> = DefaultSourcePriority,
    val hiddenCharts: Set<Source> = emptySet(),
    val hiddenPlaylists: List<HiddenPlaylist> = emptyList(),
    val pinnedSources: Set<Source> = emptySet(),
    val cacheEnabled: Boolean = false,
    val cacheRetentionDays: Int = 30,
    val cacheLimit: CacheLimit = CacheLimit.Gb2,
    val cacheQuality: AudioQuality? = null,
    val downloadFormat: DownloadFormat = DownloadFormat.Mp3,
    val downloadQuality: AudioQuality = AudioQuality.Lossless,
    val downloadDir: String? = null,
    val biliSponsorBlock: Boolean = false,
    val biliReportHistory: Boolean = false,
    val autoSwitchSource: Boolean = false,
    val autoSkipUnavailable: Boolean = false,
    val loudnessNormalization: Boolean = false,
    val bluetoothDelay: Int = 0,
    val simultaneousPlayback: Boolean = false,
    val appVolume: Int = 100,
    val powerSaving: Boolean = false,
    val splitPlayer: Boolean = false,
    val crossfadeSec: Int = 0,
    val fadeDurationSec: Int = 0,
    val soundScenes: SoundScenes = SoundScenes(),
    val eqEnabled: Boolean = false,
    val eqPreset: String = "Flat",
    val eqBands: List<Float> = List(10) { 0f },
    val glassLevel: Int = 1,
    val keepScreenOn: Boolean = true,
    val desktopLyrics: Boolean = false,
    val desktopLyricsLocked: Boolean = false,
    val hideLyricsInApp: Boolean = true,
    val floatingLyricColor: Int = 0xFFFFFFFF.toInt(),
    val floatingLyricBgAlpha: Float = 0.68f,
    val floatingLyricWidthFrac: Float = 0.84f,
    val floatingLyricFontSp: Float = 15f,
    val floatingLyricPaddingV: Int = 8,
    val floatingLyricAlign: LyricAlignment = LyricAlignment.Center,
    val floatingWordSync: Boolean = true,
    val floatingWordGlow: Boolean = true,
    val floatingInvertText: Boolean = false,
    val floatingInvertShadow: Boolean = false,
    val floatingLyricShadow: Boolean = true,
    val floatingLyricShadowColor: Int = 0xB8000000.toInt(),
    val floatingLyricStroke: Boolean = false,
    val floatingLyricStrokeColor: Int = 0xFF000000.toInt(),
    val autoCheckUpdates: Boolean = true,
    val skipReleaseNotes: Boolean = false,
    val skipWelcome: Boolean = false,
    val personalization: Personalization = Personalization(),
) {
    val convertLyricScript: Boolean get() = lyricScriptTarget != LyricScriptTarget.Off

    fun enabledFeatures(source: Source): Set<PlatformFeature> =
        platformFeatures[source] ?: source.supportedFeatures().toSet()

    fun isPlatformEnabled(source: Source): Boolean = enabledFeatures(source).isNotEmpty()

    fun isPlatformAllEnabled(source: Source): Boolean =
        enabledFeatures(source).containsAll(source.supportedFeatures())

    fun isFeatureEnabled(source: Source, feature: PlatformFeature): Boolean =
        feature in enabledFeatures(source)
}

val DefaultSourcePriority: List<Source> = listOf(Source.Netease, Source.QQ, Source.Kugou, Source.Spotify, Source.AppleMusic, Source.YouTube, Source.Bilibili, Source.Qishui)

fun normalizePriority(list: List<Source>): List<Source> = (list.distinct() + DefaultSourcePriority).distinct()

data class HiddenPlaylist(val id: String, val name: String, val coverUrl: String? = null)
