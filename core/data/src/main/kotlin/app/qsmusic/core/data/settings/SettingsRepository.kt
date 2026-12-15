package app.qsmusic.core.data.settings

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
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
    private val themeKey = stringPreferencesKey("theme_mode")
    private val lyricsKey = booleanPreferencesKey("show_lyrics_by_default")
    private val translationKey = booleanPreferencesKey("show_translation")
    private val libraryLayoutKey = stringPreferencesKey("library_layout")
    private val tabReselectKey = stringPreferencesKey("tab_reselect")
    private val navStyleKey = stringPreferencesKey("nav_style")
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
                    val seen = prefs[seenKey(source)]?.split(",")?.mapNotNull { runCatching { PlatformFeature.valueOf(it) }.getOrNull() }?.toSet()
                        ?: if (source == Source.Netease || source == Source.Spotify) PlatformFeature.entries.toSet()
                        else setOf(PlatformFeature.Search, PlatformFeature.Playback, PlatformFeature.Lyrics)
                    val stored = raw.split(",").mapNotNull { runCatching { PlatformFeature.valueOf(it) }.getOrNull() }.toSet()
                    (stored + source.supportedFeatures().filter { it !in seen }).filter { it in source.supportedFeatures() }.toSet()
                }
            }
        }
        AppSettings(
            themeMode = prefs[themeKey]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.System,
            showLyricsByDefault = prefs[lyricsKey] ?: true,
            showTranslation = prefs[translationKey] ?: true,
            libraryLayout = prefs[libraryLayoutKey]?.let { runCatching { LibraryLayout.valueOf(it) }.getOrNull() } ?: LibraryLayout.Grid,
            tabReselect = prefs[tabReselectKey]?.let { runCatching { TabReselect.valueOf(it) }.getOrNull() } ?: TabReselect.Root,
            navStyle = prefs[navStyleKey]?.let { runCatching { NavStyle.valueOf(it) }.getOrNull() } ?: NavStyle.Default,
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
        )
    }

    private val backupBooleans = listOf(cacheEnabledKey, lyricsKey, translationKey, inlineLyricKey, animatedArtworkKey)
    private val backupStrings = listOf(
        cacheLimitKey, cacheQualityKey, downloadFormatKey, downloadQualityKey,
        themeKey, libraryLayoutKey, tabReselectKey, navStyleKey, lyricAlignmentKey,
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

    suspend fun setPinnedSources(sources: Set<Source>) {
        context.dataStore.edit { it[pinnedSourcesKey] = sources.joinToString(",") { s -> s.name } }
    }

    suspend fun togglePlatformEnabled(source: Source) {
        val current = currentSettings()
        val next = if (current.isPlatformAllEnabled(source)) emptySet() else source.supportedFeatures().toSet()
        writePlatformFeatures(source, next)
    }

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
