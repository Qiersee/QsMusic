package app.qsmusic.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalConfiguration
import app.qsmusic.core.model.UiText
import app.qsmusic.core.data.R as Data
import app.qsmusic.core.designsystem.R as Icons

@Composable
internal fun settingsIndex(): List<SearchOption> {
    val words = stringArrayResource(R.array.display_options)
    val tabs = stringArrayResource(R.array.editor_sections)
    val listen = stringArrayResource(R.array.listening_options)
    val modelLabels = stringArrayResource(Data.array.alignment_labels)
    val zh = LocalConfiguration.current.locales[0].language == "zh"
    fun path(page: SearchPage, name: String, section: String? = null, tab: Int = 0) =
        SearchPath(page, listOfNotNull(name, section).joinToString(" › "), tab)
    val layout = path(SearchPage.Lyrics, UiText.Lyrics(), stringResource(R.string.lyric_layout))
    val tilt = path(SearchPage.Lyrics, UiText.Lyrics(), words[24], 1)
    val display = path(SearchPage.Lyrics, UiText.Lyrics(), stringResource(R.string.lyric_display), 2)
    val fontLyrics = path(SearchPage.Font, words[0], tabs[8], 1)
    val global = path(SearchPage.Font, words[0], tabs[7])
    val models = path(SearchPage.Model, modelLabels[0], UiText.WordLyrics())
    val audio = path(SearchPage.Audio, stringResource(R.string.audio_settings))
    val quality = path(SearchPage.Audio, audio.label, UiText.DefaultQuality())
    val styleName = stringResource(R.string.personalize_title)
    val style = path(SearchPage.Style, styleName, tabs[0])
    val mini = path(SearchPage.Style, styleName, tabs[1], 1)
    val bar = path(SearchPage.Style, styleName, tabs[2], 2)
    val playerName = stringResource(R.string.player_style_title)
    val art = path(SearchPage.Player, playerName, tabs[4])
    val buttons = path(SearchPage.Player, playerName, tabs[6], 1)
    val beat = path(SearchPage.Motion, words[11], tabs[10])
    val flow = path(SearchPage.Motion, words[11], tabs[11], 1)
    val overlay = path(SearchPage.Overlay, words[31])
    val offline = path(SearchPage.Offline, UiText.CacheAndDownloads())
    val about = path(SearchPage.About, UiText.About())
    fun option(key: String, title: String, vararg paths: SearchPath, synonyms: String = ""): SearchOption {
        val aliases = synonyms.split('|').filter { it.isNotEmpty() && (zh || it.all { c -> c.code < 128 }) }
        return SearchOption(key, title, aliases, paths.toList())
    }
    return listOf(
        option("scale", stringResource(R.string.player_style_size), layout, fontLyrics, synonyms = "歌词大小|歌词字号|放大歌词"),
        option("adaptive", stringResource(R.string.lyric_adaptive_gap), layout, fontLyrics, synonyms = "字距适应歌词大小|行间距|自动间距"),
        option("gap", stringResource(R.string.player_style_gap), layout, fontLyrics, synonyms = "歌词间距|字距"),
        option("alignment", UiText.LyricsAlignment(), layout),
        option("tilt", words[24], tilt),
        option("start", words[25], tilt),
        option("curve", words[26], tilt),
        option("effects", stringResource(Data.string.lyric_effects), display, synonyms = "歌词特效"),
        option("sweep", stringResource(Data.string.lyric_sweep), display, synonyms = "逐字|高亮"),
        option("rebound", stringResource(Data.string.lyric_rebound), display, synonyms = "弹性"),
        option("letters", stringResource(R.string.player_letters), display, synonyms = "英文"),
        option("openLyrics", UiText.OpenPlayerWithLyrics(), display, synonyms = "默认打开歌词"),
        option("browse", stringResource(R.string.lyrics_scroll_hide_controls), display, synonyms = "浏览歌词时不显示播放菜单|隐藏播放菜单"),
        option("pause", stringResource(R.string.lyric_hide_paused), display, synonyms = "暂停隐藏|播放菜单|收起"),
        option("lyricOptions", stringResource(R.string.show_lyric_options), display, synonyms = "歌词选项|快捷菜单|日语注音|假名"),
        option("scriptTarget", stringResource(R.string.lyric_script_target), display,
            synonyms = "简体|繁体|简繁转换|" + stringArrayResource(R.array.lyric_script_targets).joinToString("|")),
        option("translation", UiText.ShowTranslation(), display, synonyms = "译文|双语"),
        option("inlineDust", stringResource(R.string.inline_lyric_dust), display, synonyms = "羽化|粒子|歌词间隙|小歌词"),
        option("inline", UiText.ShowLyricsUnderSongTitle(), display, synonyms = "单行歌词"),
        option("size", words[1], global),
        option("zoom", stringResource(R.string.ui_density), global, synonyms = "${words[2]}|缩放|自定义|custom|显示大小|UI 密度|UI密度|介面密度|UI density|zoom|scale"),
        option("weight", words[3], global),
        option("zoomArt", words[16], beat),
        option("light", words[17], beat),
        option("response", words[18], beat),
        option("speed", words[20], flow),
        option("drift", words[21], flow),
        option("breath", words[22], flow),
        option("reverse", words[23], flow),
        option("background", stringResource(R.string.player_style_background), beat),
        option("eq", UiText.EqTitle(), audio, synonyms = "EQ"),
        option("scenes", stringResource(Icons.string.scene_title), audio, synonyms = "混响|倍速|预设"),
        option("mix", stringResource(R.string.simultaneous_playback), audio, synonyms = "混音"),
        option("volume", stringResource(R.string.app_volume), audio),
        option("source", stringResource(R.string.auto_switch_source), audio, synonyms = "切换平台"),
        option("skip", stringResource(R.string.skip_unavailable), audio, synonyms = "不可播歌曲超时后自动跳过"),
        option("normalize", UiText.NormalizeVolume(), audio, synonyms = "音量均衡|音量一致"),
        option("fade", UiText.PlaybackFade(), audio),
        option("cross", stringResource(R.string.crossfade), audio, synonyms = "切歌过渡|淡入淡出"),
        option("saving", listen[1], audio),
        option("dim", stringResource(R.string.dim_single_track), audio, synonyms = "单曲队列时置灰上一首和下一首"),
        option("shuffle", stringResource(Icons.string.shuffle_queue_once), audio),
        option("wifi", "Wi-Fi", quality),
        option("cell", UiText.MobileData(), quality),
        option("generate", modelLabels[8], models, synonyms = "对齐"),
        option("temporaryWifi", stringResource(Data.string.align_wifi), models, synonyms = "WiFi"),
        option("metered", stringResource(Data.string.align_metered), models, synonyms = "流量"),
        option("remember", stringResource(R.string.lyric_remember), models, synonyms = "记忆逐字歌词配置|匹配"),
        option("memories", stringResource(R.string.lyric_memories), models, synonyms = "对齐记录"),
        option("dark", UiText.DarkMode(), style, synonyms = "夜间模式"),
        option("soft", stringResource(R.string.soften_dark_accent), style),
        option("playing", stringResource(R.string.highlight_track_row), style),
        option("glass", stringResource(R.string.glass_transparency), style, synonyms = "液态玻璃"),
        option("mini", stringResource(R.string.surface_material), mini, synonyms = "迷你播放器|液态玻璃"),
        option("nav", UiText.NavigationBar(), bar),
        option("bar", stringResource(R.string.surface_material), bar, synonyms = "导航栏|液态玻璃"),
        option("retap", UiText.TapActiveTabAgain(), bar),
        option("startup", tabs[13], bar),
        option("showPlayingFrom", stringResource(R.string.player_header_0), art),
        option("showLyricsSource", stringResource(R.string.player_header_1), art),
        option("dimPlayerControls", stringResource(R.string.player_header_2), art),
        option("compact", stringResource(R.string.compact_cover), art),
        option("split", listen[2], art),
        option("shrink", stringResource(R.string.player_style_shrink), art),
        option("blur", stringResource(R.string.track_blur), art),
        option("video", UiText.AnimatedArtwork(), art, synonyms = "动态封面"),
        option("volumeBar", stringResource(R.string.player_style_volume), buttons, synonyms = "音量条"),
        option("floating", UiText.OverlayEnable(), overlay, synonyms = "桌面歌词"),
        option("lock", UiText.OverlayLock(), overlay),
        option("hideInApp", stringResource(R.string.overlay_hide_in_app), overlay, synonyms = "应用内不显示悬浮歌词"),
        option("invert", stringResource(R.string.overlay_invert_text), overlay),
        option("sync", UiText.WordLyrics(), overlay, synonyms = "逐字"),
        option("shadow", UiText.OverlayShadow(), overlay),
        option("stroke", UiText.OverlayStroke(), overlay),
        option("cache", UiText.CacheWhilePlaying(), offline),
        option("autoCache", stringResource(R.string.cache_auto), offline),
        option("used", UiText.CacheUsed(), offline),
        option("format", UiText.DownloadFormat(), offline),
        option("download", UiText.DownloadQuality(), offline),
        option("feedback", words[32], about),
        option("update", UiText.UpdateCheck(), about),
        option("changes", stringResource(R.string.about_changelog), about),
        option("autoUpdate", UiText.AutoUpdates(), about),
        option("skipReleaseNotes", stringResource(R.string.skip_release_notes), about),
        option("skipWelcome", stringResource(R.string.skip_special_welcome), about),
        option("disclaimer", UiText.Disclaimer(), about),
    )
}
