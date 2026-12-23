package app.qsmusic.core.data.settings

import app.qsmusic.core.model.Personalization
import app.qsmusic.core.model.DisplayOptions
import kotlinx.serialization.json.Json
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.LibraryLayout
import app.qsmusic.core.model.LyricAlignment
import app.qsmusic.core.model.PlatformFeature
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.NavStyle
import app.qsmusic.core.model.TabReselect
import app.qsmusic.core.model.ThemeMode
import app.qsmusic.core.model.supportedFeatures
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "settings")

@Singleton
class SettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val spotify: app.qsmusic.core.data.spotify.SpotifyAuth,
) {
    private val accentKey = stringPreferencesKey("accent_rgb")
    private val tabsKey = stringPreferencesKey("navigation_tabs")
    private val displayKey = stringPreferencesKey("display_options")
    private val displayJson = Json { ignoreUnknownKeys = true }
    private fun readDisplay(raw: String?) = raw?.let {
        runCatching { displayJson.decodeFromString(DisplayOptions.serializer(), it).normalized() }.getOrNull()
    } ?: DisplayOptions()

    private val playerStyleKey = stringPreferencesKey("full_player_style")
    private val miniControlsKey = stringPreferencesKey("mini_controls")
    private val startKey = stringPreferencesKey("startup_tab")
    private val homeLayoutKey = stringPreferencesKey("home_sections")
    private val homeThemeKey = stringPreferencesKey("home_theme")
    private val themeKey = stringPreferencesKey("theme_mode")
    private val lyricsKey = booleanPreferencesKey("show_lyrics_by_default")
    private val translationKey = booleanPreferencesKey("show_translation")
    private val libraryLayoutKey = stringPreferencesKey("library_layout")
    private val tabReselectKey = stringPreferencesKey("tab_reselect")
    private val navStyleKey = stringPreferencesKey("nav_style")
    private val miniKey = stringPreferencesKey("mini_material")
    private val letterKey = booleanPreferencesKey("letter_lyrics")
    private val lyricEffectsKey = booleanPreferencesKey("lyric_effects")
    private val lyricSweepKey = booleanPreferencesKey("lyric_sweep")
    private val lyricReboundKey = booleanPreferencesKey("lyric_rebound")
    private val navBarMaterialKey = stringPreferencesKey("nav_bar_material")
    private val lyricAlignmentKey = stringPreferencesKey("lyric_alignment")
    private val inlineLyricKey = booleanPreferencesKey("inline_lyric")
    private val animatedArtworkKey = booleanPreferencesKey("animated_artwork")
    private val wifiQualityKey = stringPreferencesKey("wifi_quality")
    private val cellularQualityKey = stringPreferencesKey("cellular_quality")
    private val searchPriorityKey = stringPreferencesKey("search_priority")
    private val playbackPriorityKey = stringPreferencesKey("playback_priority")
    private val recommendationOrderKey = stringPreferencesKey("recommendation_order")
    private val hiddenRecommendationsKey = stringPreferencesKey("hidden_recommendations")
    private val chartOrderKey = stringPreferencesKey("chart_order")
    private val hiddenChartsKey = stringPreferencesKey("hidden_charts")
    private val hiddenPlaylistsKey = stringPreferencesKey("hidden_playlists")
    private val pinnedSourcesKey = stringPreferencesKey("pinned_sources")
    private val cacheEnabledKey = booleanPreferencesKey("cache_enabled")
    private val cacheLimitKey = stringPreferencesKey("cache_limit")
    private val cacheQualityKey = stringPreferencesKey("cache_quality")
    private val downloadFormatKey = stringPreferencesKey("download_format")
    private val downloadQualityKey = stringPreferencesKey("download_quality")
    private val downloadDirKey = stringPreferencesKey("download_dir")
    private val biliSponsorBlockKey = booleanPreferencesKey("bili_sponsor_block")
    private val biliReportHistoryKey = booleanPreferencesKey("bili_report_history")
    private val skipUnavailableKey = booleanPreferencesKey("skip_unavailable")
    private val autoSwitchKey = booleanPreferencesKey("auto_switch_source")
    private val loudnessNormKey = booleanPreferencesKey("loudness_normalization")
    private val bluetoothKey = intPreferencesKey("bluetooth_delay")
    private val mixKey = booleanPreferencesKey("simultaneous_playback")
    private val volumeKey = intPreferencesKey("app_volume")
    private val powerKey = booleanPreferencesKey("power_audio")
    private val splitKey = booleanPreferencesKey("split_player")
    private val crossfadeKey = intPreferencesKey("crossfade_sec")
    private val fadeDurationSecKey = intPreferencesKey("fade_duration_sec")
    private val eqEnabledKey = booleanPreferencesKey("eq_enabled")
    private val eqPresetKey = stringPreferencesKey("eq_preset")
    private val eqBandsKey = stringPreferencesKey("eq_bands")
    private val glassLevelKey = intPreferencesKey("glass_level")
    private val keepScreenOnKey = booleanPreferencesKey("player_keep_screen_on")
    private val desktopLyricsKey = booleanPreferencesKey("desktop_lyrics")
    private val desktopLyricsLockedKey = booleanPreferencesKey("desktop_lyrics_locked")
    private val floatingLyricColorKey = intPreferencesKey("floating_lyric_color")
    private val floatingLyricBgAlphaKey = androidx.datastore.preferences.core.floatPreferencesKey("floating_lyric_bg_alpha")
    private val floatingLyricWidthFracKey = androidx.datastore.preferences.core.floatPreferencesKey("floating_lyric_width_frac")
    private val floatingLyricFontSpKey = androidx.datastore.preferences.core.floatPreferencesKey("floating_lyric_font_sp")
    private val floatingLyricPaddingVKey = intPreferencesKey("floating_lyric_padding_v")
    private val floatingLyricAlignKey = stringPreferencesKey("floating_lyric_align")
    private val floatingLyricShadowKey = booleanPreferencesKey("floating_lyric_shadow")
    private val floatingLyricShadowColorKey = intPreferencesKey("floating_lyric_shadow_color")
    private val floatingLyricStrokeKey = booleanPreferencesKey("floating_lyric_stroke")
    private val floatingLyricStrokeColorKey = intPreferencesKey("floating_lyric_stroke_color")
    private val autoCheckUpdatesKey = booleanPreferencesKey("auto_check_updates")
    private fun parseEqBands(raw: String?): List<Float> {
        val parsed = raw?.split(",")?.mapNotNull { it.toFloatOrNull()?.takeIf(Float::isFinite)?.coerceIn(-12f, 12f) }.orEmpty()
        return if (parsed.size == 10) parsed else List(10) { 0f }
    }
    private fun parseHidden(raw: String?): List<app.qsmusic.core.model.HiddenPlaylist> =
        raw.orEmpty().split('\u0002').mapNotNull { row ->
            val p = row.split('\u0001')
            if (p.size < 2 || p[0].isBlank()) null else app.qsmusic.core.model.HiddenPlaylist(p[0], p[1], p.getOrNull(2)?.takeIf { it.isNotBlank() })
        }
    private fun parsePriority(raw: String?, spotifyEnabled: Boolean): List<Source> =
        app.qsmusic.core.model.normalizePriority(raw?.split(",")?.mapNotNull { runCatching { Source.valueOf(it) }.getOrNull() }.orEmpty())
            .filter { it != Source.Spotify || spotifyEnabled }
    private fun platformKey(source: Source) = stringPreferencesKey("platform_features_${source.name}")
    private fun seenKey(source: Source) = stringPreferencesKey("platform_features_seen_${source.name}")

    /** 播放页手动切换的临时音质覆盖；null 时按当前网络类型取默认音质。 */
    private val previewGain = MutableStateFlow<Int?>(null)
    internal val volumePreview = previewGain.asStateFlow()
    fun previewAppVolume(value: Int?) { previewGain.value = value?.coerceIn(0, 100) }

    private val _sessionQuality = MutableStateFlow<AudioQuality?>(null)
    val sessionQuality: StateFlow<AudioQuality?> = _sessionQuality.asStateFlow()

    val settings: Flow<AppSettings> = combine(context.dataStore.data, spotify.client) { prefs, client ->
        val spotifyEnabled = client.isNotBlank()
        val features = Source.entries.associateWith { source ->
            if (source == Source.Spotify && !spotifyEnabled) return@associateWith emptySet()
            val raw = prefs[platformKey(source)]
            when {
                raw == null -> source.supportedFeatures().toSet()
                raw == "NONE" || raw.isBlank() -> emptySet()
                else -> {
                    // 存设置之后才新支持的功能默认打开（例如 QQ / Apple / YouTube 的「歌单与收藏」）。
                    val seen = prefs[seenKey(source)]?.split(",")?.mapNotNull { runCatching { PlatformFeature.valueOf(it) }.getOrNull() }?.toSet()
                        ?: if (source == Source.Netease || source == Source.Spotify) PlatformFeature.entries.toSet()
                        else setOf(PlatformFeature.Search, PlatformFeature.Playback, PlatformFeature.Lyrics)
                    val stored = raw.split(",").mapNotNull { runCatching { PlatformFeature.valueOf(it) }.getOrNull() }.toSet()
                    (stored + source.supportedFeatures().filter { it !in seen }).filter { it in source.supportedFeatures() }.toSet()
                }
            }
        }
        AppSettings(
            personalization = Personalization.decode(prefs[accentKey], prefs[homeLayoutKey], prefs[tabsKey], prefs[startKey], prefs[miniControlsKey], prefs[playerStyleKey], prefs[homeThemeKey]).copy(display = readDisplay(prefs[displayKey])),
            themeMode = prefs[themeKey]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.System,
            showLyricsByDefault = prefs[lyricsKey] ?: true,
            showTranslation = prefs[translationKey] ?: true,
            libraryLayout = prefs[libraryLayoutKey]?.let { runCatching { LibraryLayout.valueOf(it) }.getOrNull() } ?: LibraryLayout.Grid,
            tabReselect = prefs[tabReselectKey]?.let { runCatching { TabReselect.valueOf(it) }.getOrNull() } ?: TabReselect.Root,
            navStyle = prefs[navStyleKey]?.let { runCatching { NavStyle.valueOf(it) }.getOrNull() } ?: NavStyle.Default,
            miniMaterial = app.qsmusic.core.model.NavBarMaterial.entries.firstOrNull { it.name == prefs[miniKey] } ?: app.qsmusic.core.model.NavBarMaterial.Frosted,
            letterLyrics = prefs[letterKey] ?: false,
            lyricEffects = prefs[lyricEffectsKey] ?: true,
            lyricSweep = prefs[lyricSweepKey] ?: true,
            lyricRebound = prefs[lyricReboundKey] ?: true,
            navBarMaterial = prefs[navBarMaterialKey]?.let { runCatching { app.qsmusic.core.model.NavBarMaterial.valueOf(it) }.getOrNull() } ?: app.qsmusic.core.model.NavBarMaterial.Frosted,
            lyricAlignment = prefs[lyricAlignmentKey]?.let { runCatching { LyricAlignment.valueOf(it) }.getOrNull() } ?: LyricAlignment.Start,
            inlineLyric = prefs[inlineLyricKey] ?: true,
            animatedArtwork = prefs[animatedArtworkKey] ?: true,
            wifiQuality = prefs[wifiQualityKey]?.let { runCatching { AudioQuality.valueOf(it) }.getOrNull() } ?: AudioQuality.Lossless,
            cellularQuality = prefs[cellularQualityKey]?.let { runCatching { AudioQuality.valueOf(it) }.getOrNull() } ?: AudioQuality.Exhigh,
            platformFeatures = features,
            searchPriority = parsePriority(prefs[searchPriorityKey], spotifyEnabled),
            playbackPriority = parsePriority(prefs[playbackPriorityKey], spotifyEnabled),
            recommendationOrder = parsePriority(prefs[recommendationOrderKey] ?: prefs[playbackPriorityKey], spotifyEnabled),
            hiddenRecommendations = Source.entries.filter { it.name in prefs[hiddenRecommendationsKey].orEmpty().split(",") }.toSet(),
            chartOrder = parsePriority(prefs[chartOrderKey], spotifyEnabled),
            hiddenCharts = Source.entries.filter { it.name in prefs[hiddenChartsKey].orEmpty().split(",") }.toSet(),
            hiddenPlaylists = parseHidden(prefs[hiddenPlaylistsKey]),
            pinnedSources = prefs[pinnedSourcesKey].orEmpty().split(",").mapNotNull { runCatching { Source.valueOf(it) }.getOrNull() }.toSet(),
            cacheEnabled = prefs[cacheEnabledKey] ?: false,
            cacheLimit = prefs[cacheLimitKey]?.let { runCatching { app.qsmusic.core.model.CacheLimit.valueOf(it) }.getOrNull() } ?: app.qsmusic.core.model.CacheLimit.Gb2,
            cacheQuality = prefs[cacheQualityKey]?.let { runCatching { AudioQuality.valueOf(it) }.getOrNull() },
            downloadFormat = prefs[downloadFormatKey]?.let { runCatching { app.qsmusic.core.model.DownloadFormat.valueOf(it) }.getOrNull() } ?: app.qsmusic.core.model.DownloadFormat.Mp3,
            downloadQuality = prefs[downloadQualityKey]?.let { runCatching { AudioQuality.valueOf(it) }.getOrNull() } ?: AudioQuality.Lossless,
            downloadDir = prefs[downloadDirKey]?.takeIf { it.isNotBlank() },
            biliSponsorBlock = prefs[biliSponsorBlockKey] ?: false,
            biliReportHistory = prefs[biliReportHistoryKey] ?: false,
            autoSwitchSource = prefs[autoSwitchKey] ?: false,
            autoSkipUnavailable = prefs[skipUnavailableKey] ?: false,
            loudnessNormalization = prefs[loudnessNormKey] ?: false,
            bluetoothDelay = (prefs[bluetoothKey] ?: 0).coerceIn(0, 500),
            simultaneousPlayback = prefs[mixKey] ?: false,
            appVolume = prefs[volumeKey]?.coerceIn(0, 100) ?: 100,
            powerSaving = prefs[powerKey] ?: false,
            splitPlayer = prefs[splitKey] ?: false,
            crossfadeSec = (prefs[crossfadeKey] ?: 0).coerceIn(0, 8),
            fadeDurationSec = (prefs[fadeDurationSecKey] ?: 0).coerceIn(0, 6),
            eqEnabled = prefs[eqEnabledKey] ?: false,
            eqPreset = prefs[eqPresetKey] ?: "Flat",
            eqBands = parseEqBands(prefs[eqBandsKey]),
            glassLevel = prefs[glassLevelKey]?.coerceIn(0, 2) ?: 1,
            keepScreenOn = prefs[keepScreenOnKey] ?: true,
            desktopLyrics = prefs[desktopLyricsKey] ?: false,
            desktopLyricsLocked = prefs[desktopLyricsLockedKey] ?: false,
            floatingLyricColor = prefs[floatingLyricColorKey] ?: 0xFFFFFFFF.toInt(),
            floatingLyricBgAlpha = (prefs[floatingLyricBgAlphaKey] ?: 0.68f).coerceIn(0f, 1f),
            floatingLyricWidthFrac = (prefs[floatingLyricWidthFracKey] ?: 0.84f).coerceIn(0.45f, 0.98f),
            floatingLyricFontSp = (prefs[floatingLyricFontSpKey] ?: 15f).coerceIn(11f, 24f),
            floatingLyricPaddingV = (prefs[floatingLyricPaddingVKey] ?: 8).coerceIn(2, 22),
            floatingLyricAlign = prefs[floatingLyricAlignKey]?.let { runCatching { LyricAlignment.valueOf(it) }.getOrNull() } ?: LyricAlignment.Center,
            floatingLyricShadow = prefs[floatingLyricShadowKey] ?: true,
            floatingLyricShadowColor = prefs[floatingLyricShadowColorKey] ?: 0xB8000000.toInt(),
            floatingLyricStroke = prefs[floatingLyricStrokeKey] ?: false,
            floatingLyricStrokeColor = prefs[floatingLyricStrokeColorKey] ?: 0xFF000000.toInt(),
            autoCheckUpdates = prefs[autoCheckUpdatesKey] ?: true,
        )
    }

    private val backupBooleans = listOf(letterKey, eqEnabledKey, autoSwitchKey, loudnessNormKey, autoCheckUpdatesKey, cacheEnabledKey, lyricsKey, translationKey, inlineLyricKey, animatedArtworkKey)
    private val backupStrings = listOf(
        miniKey, eqPresetKey, eqBandsKey,
        cacheLimitKey, cacheQualityKey, downloadFormatKey, downloadQualityKey,
        themeKey, libraryLayoutKey, tabReselectKey, navStyleKey, navBarMaterialKey, lyricAlignmentKey,
        wifiQualityKey, cellularQualityKey, searchPriorityKey, playbackPriorityKey,
        recommendationOrderKey, hiddenRecommendationsKey, chartOrderKey, hiddenChartsKey, hiddenPlaylistsKey, pinnedSourcesKey,
    ) + Source.entries.flatMap { listOf(platformKey(it), seenKey(it)) }

    internal suspend fun backupPreferences(): Map<String, String> {
        val values = context.dataStore.data.first()
        return buildMap {
            backupBooleans.forEach { k -> values[k]?.let { put(k.name, it.toString()) } }
            backupStrings.forEach { k -> values[k]?.let { put(k.name, it) } }
        }
    }

    internal suspend fun restorePreferences(values: Map<String, String>) {
        require(values.keys.all { name -> backupBooleans.any { it.name == name } || backupStrings.any { it.name == name } })
        context.dataStore.edit { prefs ->
            backupBooleans.forEach { k ->
                prefs.remove(k)
                values[k.name]?.let { prefs[k] = it.toBooleanStrict() }
            }
            backupStrings.forEach { k ->
                prefs.remove(k)
                values[k.name]?.let { prefs[k] = it }
            }
        }
    }

    suspend fun currentSettings(): AppSettings = settings.first()

    fun isWifi(): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return true
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }.getOrDefault(true)

    fun effectiveQuality(s: AppSettings): AudioQuality =
        _sessionQuality.value ?: if (isWifi()) s.wifiQuality else s.cellularQuality

    suspend fun currentQuality(): AudioQuality = effectiveQuality(settings.first())

    /** 播放页切换音质直接持久化记忆到当前网络类型（Wi-Fi / 移动网络），重开 App 无需再选。 */
    suspend fun rememberQualityForCurrentNetwork(quality: AudioQuality) {
        _sessionQuality.value = quality
        val key = if (isWifi()) wifiQualityKey else cellularQualityKey
        context.dataStore.edit { it[key] = quality.name }
    }

    fun setSessionQuality(quality: AudioQuality) { _sessionQuality.value = quality }

    suspend fun setWifiQuality(quality: AudioQuality) {
        _sessionQuality.value = null
        context.dataStore.edit { it[wifiQualityKey] = quality.name }
    }

    suspend fun setCellularQuality(quality: AudioQuality) {
        _sessionQuality.value = null
        context.dataStore.edit { it[cellularQualityKey] = quality.name }
    }

    suspend fun customize(change: (Personalization) -> Personalization) {
        context.dataStore.edit { prefs ->
            val next = change(Personalization.decode(prefs[accentKey], prefs[homeLayoutKey], prefs[tabsKey], prefs[startKey], prefs[miniControlsKey], prefs[playerStyleKey], prefs[homeThemeKey]).copy(display = readDisplay(prefs[displayKey])))
            prefs[accentKey] = next.accent
            prefs[homeLayoutKey] = next.encode()
            prefs[homeThemeKey] = next.homeTheme.name
            prefs[tabsKey] = next.encodeTabs()
            prefs[startKey] = next.startup.name
            prefs[miniControlsKey] = next.mini.encode()
            prefs[playerStyleKey] = next.player.encode()
            prefs[displayKey] = displayJson.encodeToString(DisplayOptions.serializer(), next.display.normalized())
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[themeKey] = mode.name }
    }

    suspend fun setShowLyricsByDefault(value: Boolean) {
        context.dataStore.edit { it[lyricsKey] = value }
    }

    suspend fun setShowTranslation(value: Boolean) {
        context.dataStore.edit { it[translationKey] = value }
    }

    suspend fun setLibraryLayout(layout: LibraryLayout) {
        context.dataStore.edit { it[libraryLayoutKey] = layout.name }
    }

    suspend fun setTabReselect(value: TabReselect) {
        context.dataStore.edit { it[tabReselectKey] = value.name }
    }

    suspend fun setNavStyle(value: NavStyle) {
        context.dataStore.edit { it[navStyleKey] = value.name }
    }

    suspend fun setMiniMaterial(value: app.qsmusic.core.model.NavBarMaterial) { context.dataStore.edit { it[miniKey] = value.name } }
    suspend fun setLyricEffects(value: Boolean) { context.dataStore.edit { it[lyricEffectsKey] = value } }
    suspend fun setLyricSweep(value: Boolean) { context.dataStore.edit { it[lyricSweepKey] = value } }
    suspend fun setLyricRebound(value: Boolean) { context.dataStore.edit { it[lyricReboundKey] = value } }
    suspend fun setLetterLyrics(value: Boolean) { context.dataStore.edit { it[letterKey] = value } }
    suspend fun setNavBarMaterial(value: app.qsmusic.core.model.NavBarMaterial) {
        context.dataStore.edit { it[navBarMaterialKey] = value.name }
    }

    suspend fun setLyricAlignment(value: LyricAlignment) {
        context.dataStore.edit { it[lyricAlignmentKey] = value.name }
    }

    suspend fun setInlineLyric(value: Boolean) {
        context.dataStore.edit { it[inlineLyricKey] = value }
    }

    suspend fun setAnimatedArtwork(value: Boolean) {
        context.dataStore.edit { it[animatedArtworkKey] = value }
    }

    suspend fun setRecommendationOrder(list: List<Source>) {
        context.dataStore.edit { it[recommendationOrderKey] = list.joinToString(",") { s -> s.name } }
    }
    suspend fun toggleRecommendation(src: Source) {
        context.dataStore.edit { prefs ->
            val hidden = prefs[hiddenRecommendationsKey].orEmpty().split(",").filter { it.isNotBlank() }.toMutableSet()
            if (!hidden.add(src.name)) hidden.remove(src.name)
            prefs[hiddenRecommendationsKey] = hidden.joinToString(",")
        }
    }

    suspend fun setChartOrder(list: List<Source>) {
        context.dataStore.edit { it[chartOrderKey] = list.joinToString(",") { s -> s.name } }
    }
    suspend fun toggleChart(src: Source) {
        context.dataStore.edit { prefs ->
            val hidden = prefs[hiddenChartsKey].orEmpty().split(",").filter { it.isNotBlank() }.toMutableSet()
            if (!hidden.add(src.name)) hidden.remove(src.name)
            prefs[hiddenChartsKey] = hidden.joinToString(",")
        }
    }

    suspend fun setSearchPriority(list: List<Source>) {
        context.dataStore.edit { it[searchPriorityKey] = list.joinToString(",") { s -> s.name } }
    }

    suspend fun setPlaybackPriority(list: List<Source>) {
        context.dataStore.edit { it[playbackPriorityKey] = list.joinToString(",") { s -> s.name } }
    }

    suspend fun setPlaylistHidden(playlist: app.qsmusic.core.model.HiddenPlaylist, hidden: Boolean) {
        context.dataStore.edit { prefs ->
            val cur = parseHidden(prefs[hiddenPlaylistsKey]).filterNot { it.id == playlist.id }
            val next = if (hidden) cur + playlist else cur
            prefs[hiddenPlaylistsKey] = next.joinToString("\u0002") { listOf(it.id, it.name.replace("\u0001", " ").replace("\u0002", " "), it.coverUrl.orEmpty()).joinToString("\u0001") }
        }
    }

    suspend fun setCacheEnabled(value: Boolean) { context.dataStore.edit { it[cacheEnabledKey] = value } }
    suspend fun setCacheLimit(value: app.qsmusic.core.model.CacheLimit) { context.dataStore.edit { it[cacheLimitKey] = value.name } }
    suspend fun setCacheQuality(value: AudioQuality?) { context.dataStore.edit { if (value == null) it.remove(cacheQualityKey) else it[cacheQualityKey] = value.name } }
    suspend fun setDownloadFormat(value: app.qsmusic.core.model.DownloadFormat) { context.dataStore.edit { it[downloadFormatKey] = value.name } }
    suspend fun setDownloadQuality(value: AudioQuality) { context.dataStore.edit { it[downloadQualityKey] = value.name } }
    suspend fun setDownloadDir(value: String?) { context.dataStore.edit { if (value == null) it.remove(downloadDirKey) else it[downloadDirKey] = value } }
    suspend fun setBiliSponsorBlock(value: Boolean) { context.dataStore.edit { it[biliSponsorBlockKey] = value } }
    suspend fun setBiliReportHistory(value: Boolean) { context.dataStore.edit { it[biliReportHistoryKey] = value } }
    suspend fun setAutoSkipUnavailable(value: Boolean) { context.dataStore.edit { it[skipUnavailableKey] = value } }
    suspend fun setAutoSwitchSource(value: Boolean) { context.dataStore.edit { it[autoSwitchKey] = value } }
    suspend fun setLoudnessNormalization(value: Boolean) { context.dataStore.edit { it[loudnessNormKey] = value } }
    suspend fun setSimultaneousPlayback(enabled: Boolean) { context.dataStore.edit { it[mixKey] = enabled } }
    suspend fun setAppVolume(percent: Int) {
        context.dataStore.edit { it[volumeKey] = percent.coerceIn(0, 100) }
        previewGain.compareAndSet(percent, null)
    }
    suspend fun setPowerSaving(value: Boolean) { context.dataStore.edit { it[powerKey] = value } }
    suspend fun setSplitPlayer(value: Boolean) { context.dataStore.edit { it[splitKey] = value } }
    suspend fun setCrossfade(value: Int) { context.dataStore.edit { it[crossfadeKey] = value.coerceIn(0, 8) } }
    suspend fun setFadeDurationSec(value: Int) { context.dataStore.edit { it[fadeDurationSecKey] = value.coerceIn(0, 6) } }
    suspend fun setEqEnabled(value: Boolean) { context.dataStore.edit { it[eqEnabledKey] = value } }
    suspend fun setEqPresetAndBands(preset: String, bands: List<Float>) {
        val safe = (bands + List(10) { 0f }).take(10).map { it.coerceIn(-12f, 12f) }
        context.dataStore.edit {
            it[eqPresetKey] = preset
            it[eqBandsKey] = safe.joinToString(",")
        }
    }
    suspend fun setGlassLevel(value: Int) { context.dataStore.edit { it[glassLevelKey] = value.coerceIn(0, 2) } }
    suspend fun setKeepScreenOn(value: Boolean) { context.dataStore.edit { it[keepScreenOnKey] = value } }
    suspend fun setDesktopLyrics(value: Boolean) { context.dataStore.edit { it[desktopLyricsKey] = value } }
    suspend fun setDesktopLyricsLocked(value: Boolean) { context.dataStore.edit { it[desktopLyricsLockedKey] = value } }
    suspend fun setFloatingLyricColor(argb: Int) { context.dataStore.edit { it[floatingLyricColorKey] = argb } }
    suspend fun setFloatingLyricBgAlpha(alpha: Float) { context.dataStore.edit { it[floatingLyricBgAlphaKey] = alpha.coerceIn(0f, 1f) } }
    suspend fun setFloatingLyricWidthFrac(frac: Float) { context.dataStore.edit { it[floatingLyricWidthFracKey] = frac.coerceIn(0.45f, 0.98f) } }
    suspend fun setFloatingLyricFontSp(sp: Float) { context.dataStore.edit { it[floatingLyricFontSpKey] = sp.coerceIn(11f, 24f) } }
    suspend fun setFloatingLyricPaddingV(dp: Int) { context.dataStore.edit { it[floatingLyricPaddingVKey] = dp.coerceIn(2, 22) } }
    suspend fun setFloatingLyricAlign(align: LyricAlignment) { context.dataStore.edit { it[floatingLyricAlignKey] = align.name } }
    suspend fun setFloatingLyricShadow(enabled: Boolean) { context.dataStore.edit { it[floatingLyricShadowKey] = enabled } }
    suspend fun setFloatingLyricShadowColor(argb: Int) { context.dataStore.edit { it[floatingLyricShadowColorKey] = argb } }
    suspend fun setFloatingLyricStroke(enabled: Boolean) { context.dataStore.edit { it[floatingLyricStrokeKey] = enabled } }
    suspend fun setFloatingLyricStrokeColor(argb: Int) { context.dataStore.edit { it[floatingLyricStrokeColorKey] = argb } }
    suspend fun setAutoCheckUpdates(value: Boolean) { context.dataStore.edit { it[autoCheckUpdatesKey] = value } }
    suspend fun resetFloatingLyrics() {
        context.dataStore.edit {
            it[desktopLyricsLockedKey] = false
            it[floatingLyricColorKey] = 0xFFFFFFFF.toInt()
            it[floatingLyricBgAlphaKey] = 0.68f
            it[floatingLyricWidthFracKey] = 0.84f
            it[floatingLyricFontSpKey] = 15f
            it[floatingLyricPaddingVKey] = 8
            it[floatingLyricAlignKey] = LyricAlignment.Center.name
            it[floatingLyricShadowKey] = true
            it[floatingLyricShadowColorKey] = 0xB8000000.toInt()
            it[floatingLyricStrokeKey] = false
            it[floatingLyricStrokeColorKey] = 0xFF000000.toInt()
        }
    }

    suspend fun setPinnedSources(sources: Set<Source>) {
        context.dataStore.edit { it[pinnedSourcesKey] = sources.joinToString(",") { s -> s.name } }
    }

    /** 勾选框一键切换平台全部启用 / 全部停用。 */
    suspend fun togglePlatformEnabled(source: Source) {
        val current = currentSettings()
        val next = if (current.isPlatformAllEnabled(source)) emptySet() else source.supportedFeatures().toSet()
        writePlatformFeatures(source, next)
    }

    /** 在「启用内容」页单独开关某个平台的某项功能。 */
    suspend fun setPlatformFeature(source: Source, feature: PlatformFeature, enabled: Boolean) {
        val current = currentSettings().enabledFeatures(source).toMutableSet()
        if (enabled) current.add(feature) else current.remove(feature)
        writePlatformFeatures(source, current)
    }

    private suspend fun writePlatformFeatures(source: Source, features: Set<PlatformFeature>) {
        context.dataStore.edit { prefs ->
            prefs[platformKey(source)] = if (features.isEmpty()) "NONE" else features.joinToString(",") { it.name }
            prefs[seenKey(source)] = source.supportedFeatures().joinToString(",") { it.name }
        }
    }
}
