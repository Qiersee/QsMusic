package app.qsmusic.core.data.player

import android.app.AppOpsManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import app.qsmusic.core.model.floatingColors
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout

import app.qsmusic.core.data.di.AppScope
import app.qsmusic.core.data.log.AppLogger
import app.qsmusic.core.data.lyrics.LyricsRepository
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.model.LyricAlignment
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.PlaybackState
import kotlinx.coroutines.flow.MutableStateFlow
import app.qsmusic.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import app.qsmusic.core.data.lyrics.convertedScript
import app.qsmusic.core.data.lyrics.lyricScript
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.roundToInt

@Singleton
class DesktopLyricsOverlay @Inject constructor(
    @ApplicationContext private val context: Context,
    private val player: PlayerController,
    private val lyricsRepo: LyricsRepository,
    private val alignment: app.qsmusic.core.data.alignment.LyricAlignment,
    private val settings: SettingsRepository,
    @AppScope private val scope: CoroutineScope,
) {
    private val prefs = context.getSharedPreferences("desktop_lyrics_prefs", Context.MODE_PRIVATE)
    private val wm: WindowManager? by lazy { context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager }

    private var watchJob: Job? = null
    private var lyricsJob: Job? = null

    private var rootView: LinearLayout? = null
    private var mainText: OverlayLyricText? = null
    private var subText: OverlayLyricText? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    // The settings sample spans the page. Only update its exclusion band on layout or drag.
    private val windowRows = MutableStateFlow<IntRange?>(null)
    val occupiedRows: kotlinx.coroutines.flow.StateFlow<IntRange?> = windowRows

    private fun publishRows() {
        val top = layoutParams?.y ?: return
        val height = rootView?.height ?: return
        if (height > 0) windowRows.value = top until top + height
    }

    @Volatile private var currentTrackKey: String? = null
    private val loadedLyrics = MutableStateFlow<Pair<String, Lyrics>?>(null)
    @Volatile private var currentStyle: OverlayStyle? = null
    @Volatile private var lastDisplayedMain: String = ""
    @Volatile private var lastDisplayedSub: String = ""

    private data class OverlayStyle(
        val enabled: Boolean,
        val locked: Boolean,
        val showTranslation: Boolean,
        val color: Int,
        val background: Int,
        val edge: Int,
        val bgAlpha: Float,
        val widthFrac: Float,
        val fontSp: Float,
        val paddingV: Int,
        val align: LyricAlignment,
        val wordSync: Boolean,
        val wordGlow: Boolean,
        val shadow: Boolean,
        val shadowColor: Int,
        val stroke: Boolean,
        val strokeColor: Int,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        if (watchJob?.isActive == true) return
        watchJob = scope.launch {
            launch {
                settings.settings.map { it.desktopLyrics }.distinctUntilChanged().flatMapLatest { enabled ->
                    if (!enabled) {
                        lyricsJob?.cancel()
                        currentTrackKey = null
                        loadedLyrics.value = null
                        emptyFlow()
                    } else {
                        combine(
                            player.state.map { it.track?.let { t -> Triple(t.key, t.title, t) } }
                                .distinctUntilChanged { a, b -> a?.first == b?.first && a?.second == b?.second },
                            lyricsRepo.preferredProviders,
                            combine(lyricsRepo.customVersion, alignment.version) { custom, generated -> custom to generated },
                        ) { trackTriple, _, _ -> trackTriple?.third }
                    }
                }.collect { track ->
                    lyricsJob?.cancel()
                    if (track == null) {
                        currentTrackKey = null
                        loadedLyrics.value = null
                        return@collect
                    }
                    currentTrackKey = track.key
                    if (loadedLyrics.value?.first != track.key) loadedLyrics.value = null
                    lyricsJob = launch(Dispatchers.IO) {
                        val loaded = runCatching {
                            alignment.show(track, lyricsRepo.customEditTime(track.key), overlayOnly = true) {
                                lyricsRepo.lyricsFor(track)
                            }
                        }.getOrDefault(Lyrics.Empty)
                        if (isActive && currentTrackKey == track.key) {
                            loadedLyrics.value = track.key to loaded
                        }
                    }
                }
            }

            // Convert from the original data once per input/target change, never on a playback tick.
            val target = settings.settings.map { prefs ->
                prefs.lyricScriptTarget.takeIf { prefs.convertLyricScript }
            }.distinctUntilChanged()
            val selectedScript = combine(target, PhoneVisibility.surface) { preference, _ ->
                preference?.let {
                    val locale = app.qsmusic.core.data.AppLanguage.localized(context).resources.configuration.locales[0]
                    lyricScript(locale, it)
                }
            }.distinctUntilChanged()
            val displayLyrics = combine(loadedLyrics, selectedScript) { loaded, script ->
                loaded to script
            }.mapLatest { (loaded, script) ->
                if (loaded == null || script == null) loaded
                else loaded.first to (loaded.second.convertedScript(script) ?: loaded.second)
            }

            // Keep the current lyric loaded, but stop collecting playback ticks and release the
            // window while hidden. A null emission also replaces the last tick in combine below.
            combine(settings.settings, PhoneVisibility.surface) { prefs, surface ->
                prefs.showLyricsWindow(surface)
            }.distinctUntilChanged().flatMapLatest { show ->
                if (!show) {
                    kotlinx.coroutines.flow.flowOf(null)
                } else {
                    combine(
                        combine(settings.settings, systemDarkMode()) { it, dark ->
                            val palette = it.floatingColors(dark)
                            OverlayStyle(
                                enabled = it.desktopLyrics,
                                locked = it.desktopLyricsLocked,
                                showTranslation = it.showTranslation,
                                color = palette.text,
                                background = palette.background,
                                edge = palette.edge,
                                bgAlpha = it.floatingLyricBgAlpha,
                                widthFrac = it.floatingLyricWidthFrac,
                                fontSp = it.floatingLyricFontSp,
                                paddingV = it.floatingLyricPaddingV,
                                align = it.floatingLyricAlign,
                                wordSync = it.floatingWordSync,
                                wordGlow = it.floatingWordGlow,
                                shadow = it.floatingLyricShadow,
                                shadowColor = palette.shadow,
                                stroke = it.floatingLyricStroke,
                                strokeColor = it.floatingLyricStrokeColor,
                            )
                        }.distinctUntilChanged(),
                        player.state,
                        lyricsRepo.offsets,
                        AudioOutputTiming.current,
                        overlayPermission(),
                    ) { style, state, offsets, device, grant ->
                        if (!(grant ?: hasOverlayPermission())) return@combine null
                        OverlayTick(style, state, (offsets[state.track?.key] ?: 0L) + (device?.offsetMs ?: 0L))
                    }
                }
            }.combine(displayLyrics) { tick, loaded -> tick to loaded }.collectLatest { (tick, loaded) ->
                val track = tick?.state?.track
                if (tick == null || !tick.style.enabled || track == null) {
                    detach()
                    return@collectLatest
                }
                ensureAttached(tick.style)
                applyStyleIfChanged(tick.style)
                val lyrics = loaded?.takeIf { it.first == track.key }?.second ?: Lyrics.Empty
                val clock = tick.state
                while (isActive) {
                    val now = clock.overlayPosition(tick.offsetMs)
                    val index = lyrics.leadIndexAt(now)
                    val (line, trans) = resolveLine(track, lyrics, index, tick.style.showTranslation)
                    val timed = if (tick.style.wordSync) lyrics.lines.getOrNull(index) else null
                    withContext(Dispatchers.Main.immediate) {
                        updateText(line, trans, clock.isPlaying)
                        mainText?.sync(timed, clock, tick.offsetMs, tick.style.wordGlow)
                    }
                    if (!clock.isPlaying || clock.isBuffering || lyrics.untimed) break
                    val current = lyrics.indexAt(now)
                    val next = lyrics.lines.getOrNull(current + 1)?.startMs
                    val leadEnd = if (index != current) lyrics.lines.getOrNull(index)?.let { lead ->
                        lead.words.maxOfOrNull { it.startMs + it.durationMs } ?: lead.endMs
                    }?.takeIf { it > now } else null
                    val boundary = minOf(next ?: Long.MAX_VALUE, leadEnd ?: Long.MAX_VALUE)
                    if (boundary == Long.MAX_VALUE || boundary <= now ||
                        clock.durationMs > 0L && boundary > clock.durationMs + tick.offsetMs) break
                    val wait = overlayDelay(clock.overlayPosition(tick.offsetMs), boundary, clock.playbackSpeed)
                    kotlinx.coroutines.delay(wait ?: 1L)
                }
            }
        }
    }

    fun stop() {
        watchJob?.cancel(); watchJob = null
        lyricsJob?.cancel(); lyricsJob = null
        scope.launch(Dispatchers.Main.immediate) { detach() }
    }

    // A paused track may never emit a new tick after the user changes the system grant.
    // Watch only while opted in. On restricted ROMs keep the previous per-tick check.
    private fun overlayPermission() = callbackFlow<Boolean?> {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val listener = AppOpsManager.OnOpChangedListener { _, pkg ->
            if (pkg == null || pkg == context.packageName) trySend(hasOverlayPermission())
        }
        val watching = ops != null && runCatching {
            ops.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, context.packageName, listener)
        }.isSuccess
        trySend(if (watching) hasOverlayPermission() else null)
        awaitClose {
            if (watching) {
                try {
                    ops.stopWatchingMode(listener)
                } catch (e: SecurityException) {
                    AppLogger.w("DesktopLyrics", "Cannot remove overlay listener: ${e.message}")
                }
            }
        }
    }.distinctUntilChanged()

    private fun systemDarkMode() = callbackFlow {
        fun publish(config: Configuration) {
            trySend(config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
        }
        val callbacks = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = publish(newConfig)
            override fun onLowMemory() = Unit
        }
        context.registerComponentCallbacks(callbacks)
        publish(context.resources.configuration)
        awaitClose { context.unregisterComponentCallbacks(callbacks) }
    }.distinctUntilChanged()

    private fun hasOverlayPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    private fun resolveLine(track: Track?, l: Lyrics, idx: Int, showTranslation: Boolean): Pair<String, String?> {
        if (l.untimed || l.lines.isEmpty()) {
            val title = track?.title.orEmpty()
            val artist = track?.artistText.orEmpty()
            return title to artist.takeIf { it.isNotBlank() }
        }

        if (idx < 0) {
            return (track?.title.orEmpty()) to l.lines.firstOrNull()?.text?.takeIf { it.isNotBlank() }
        }
        val active = l.lines[idx]
        val sub = if (showTranslation && !active.translation.isNullOrBlank()) active.translation else null
        return active.text to sub
    }

    private fun alignGravity(align: LyricAlignment): Int = when (align) {
        LyricAlignment.Start -> Gravity.START
        LyricAlignment.Center -> Gravity.CENTER_HORIZONTAL
        LyricAlignment.End -> Gravity.END
    }

    private suspend fun ensureAttached(style: OverlayStyle) = withContext(Dispatchers.Main.immediate) {
        if (rootView != null) return@withContext
        val windowManager = wm ?: return@withContext
        val density = context.resources.displayMetrics.density
        val screenW = context.resources.displayMetrics.widthPixels

        val container = object : LinearLayout(context) {
            private var previousWidth = screenW
            override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
                super.onConfigurationChanged(newConfig)
                val metrics = resources.displayMetrics
                if (metrics.widthPixels == previousWidth || rootView !== this) return
                previousWidth = metrics.widthPixels
                val params = this@DesktopLyricsOverlay.layoutParams ?: return
                val fraction = currentStyle?.widthFrac ?: style.widthFrac
                params.width = (previousWidth * fraction.coerceIn(.45f, .98f)).roundToInt()
                params.x = ((previousWidth - params.width) / 2).coerceAtLeast(0)
                params.y = params.y.coerceIn(-(36 * metrics.density).toInt(),
                    (metrics.heightPixels - (48 * metrics.density).toInt()).coerceAtLeast(0))
                runCatching { windowManager.updateViewLayout(this, params) }
                publishRows()
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> publishRows() }
        }
        val primary = OverlayLyricText(context).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val secondary = OverlayLyricText(context).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
            setPadding(0, (2 * density).toInt(), 0, 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        container.addView(primary)
        container.addView(secondary)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val widthPx = (screenW * style.widthFrac).roundToInt()
        val defaultX = ((screenW - widthPx) / 2).coerceAtLeast(0)
        val defaultY = (86 * density).toInt()
        val savedX = if (prefs.contains("x_offset")) prefs.getInt("x_offset", defaultX) else defaultX
        val savedY = prefs.getInt("y_offset", defaultY)
        val params = WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            buildFlags(style.locked),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX.coerceIn(0, (screenW - widthPx).coerceAtLeast(0))
            y = savedY.coerceIn(-(36 * density).toInt(), (context.resources.displayMetrics.heightPixels - (48 * density).toInt()).coerceAtLeast(0))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var dragging = false
        container.setOnTouchListener { _, event ->
            if (currentStyle?.locked == true) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > (4 * density) || abs(dy) > (4 * density)) dragging = true
                    if (dragging) {
                        val maxX = (context.resources.displayMetrics.widthPixels - params.width).coerceAtLeast(0)
                        val minY = -(36 * density).toInt()
                        val maxY = (context.resources.displayMetrics.heightPixels - (48 * density).toInt()).coerceAtLeast(0)
                        params.x = (initialX + dx).coerceIn(0, maxX)
                        params.y = (initialY + dy).coerceIn(minY, maxY)
                        runCatching { windowManager.updateViewLayout(container, params) }
                        publishRows()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        prefs.edit()
                            .putInt("x_offset", params.x)
                            .putInt("y_offset", params.y)
                            .apply()
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager.addView(container, params)
            rootView = container
            mainText = primary
            subText = secondary
            layoutParams = params
            currentStyle = null
            lastDisplayedMain = ""
            lastDisplayedSub = ""
        }.onFailure { e ->
            AppLogger.w("DesktopLyrics", "addView failed: ${e.message}")
        }
    }

    private suspend fun applyStyleIfChanged(style: OverlayStyle) {
        if (currentStyle == style) return
        currentStyle = style
        withContext(Dispatchers.Main.immediate) {
            val container = rootView ?: return@withContext
            val p = layoutParams ?: return@withContext
            val density = context.resources.displayMetrics.density
            val screenW = context.resources.displayMetrics.widthPixels

            val padH = (16 * density).roundToInt()
            val padV = (style.paddingV * density).roundToInt()
            container.setPadding(padH, padV, padH, padV)

            val bgA = (style.bgAlpha.coerceIn(0f, 1f) * 255f).roundToInt()
            val strokeA = (style.bgAlpha.coerceIn(0f, 1f) * 72f).roundToInt()
            container.background = GradientDrawable().apply {
                setColor((bgA shl 24) or (style.background and 0xffffff))
                cornerRadius = 18f * density
                if (strokeA > 0) setStroke((0.8f * density).toInt().coerceAtLeast(1), (strokeA shl 24) or (style.edge and 0xffffff))
            }

            val grav = alignGravity(style.align)
            container.gravity = grav
            mainText?.apply {
                setTextColor(style.color)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, style.fontSp)
                gravity = grav
                strokeEnabled = style.stroke
                strokeColor = style.strokeColor
                strokeWidthPx = 2.4f * density
                if (style.shadow) {
                    setShadowLayer(4.5f, 0f, 1.5f, style.shadowColor)
                } else {
                    setShadowLayer(0f, 0f, 0f, 0)
                }
                invalidate()
            }
            val subColor = Color.argb(Color.alpha(style.color) * 205 / 255, Color.red(style.color), Color.green(style.color), Color.blue(style.color))
            subText?.apply {
                setTextColor(subColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, (style.fontSp * 0.78f).coerceAtLeast(10f))
                gravity = grav
                strokeEnabled = style.stroke
                strokeColor = style.strokeColor
                strokeWidthPx = 1.8f * density
                if (style.shadow) {
                    setShadowLayer(3.5f, 0f, 1f, style.shadowColor)
                } else {
                    setShadowLayer(0f, 0f, 0f, 0)
                }
                invalidate()
            }

            val nextW = (screenW * style.widthFrac.coerceIn(0.45f, 0.98f)).roundToInt()
            p.width = nextW
            p.x = p.x.coerceIn(0, (screenW - nextW).coerceAtLeast(0))
            p.flags = buildFlags(style.locked)
            runCatching { wm?.updateViewLayout(container, p) }
            publishRows()
        }
    }

    /** Shared with the overlay drag bounds. This never changes the touch-through flag or styling. */
    fun movePosition(dx: Int, dy: Int, widthFraction: Float) {
        val metrics = context.resources.displayMetrics
        val p = layoutParams
        val width = p?.width ?: (metrics.widthPixels * widthFraction.coerceIn(.45f, .98f)).roundToInt()
        val maxX = (metrics.widthPixels - width).coerceAtLeast(0)
        val x = p?.x ?: prefs.getInt("x_offset", maxX / 2)
        val y = p?.y ?: prefs.getInt("y_offset", (86 * metrics.density).toInt())
        val nextX = (x + (dx * metrics.density).roundToInt()).coerceIn(0, maxX)
        val nextY = (y + (dy * metrics.density).roundToInt()).coerceIn(
            -(36 * metrics.density).toInt(), (metrics.heightPixels - 48 * metrics.density).toInt().coerceAtLeast(0),
        )
        prefs.edit().putInt("x_offset", nextX).putInt("y_offset", nextY).apply()
        val container = rootView ?: return
        if (p != null) {
            p.x = nextX
            p.y = nextY
            runCatching { wm?.updateViewLayout(container, p) }
            publishRows()
        }
    }

    /** Resets floating lyrics position back to default top-center. */
    fun resetPosition() {
        prefs.edit().remove("x_offset").remove("y_offset").apply()
        scope.launch(Dispatchers.Main.immediate) {
            val container = rootView ?: return@launch
            val p = layoutParams ?: return@launch
            val density = context.resources.displayMetrics.density
            val screenW = context.resources.displayMetrics.widthPixels
            p.x = ((screenW - p.width) / 2).coerceAtLeast(0)
            p.y = (86 * density).toInt()
            runCatching { wm?.updateViewLayout(container, p) }
            publishRows()
        }
    }

    private fun buildFlags(locked: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (locked) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return flags
    }

    private suspend fun updateText(main: String, sub: String?, playing: Boolean) {
        val targetMain = main.ifBlank { "♪" }
        val targetSub = sub.orEmpty()
        if (targetMain == lastDisplayedMain && targetSub == lastDisplayedSub && rootView != null) {
            withContext(Dispatchers.Main.immediate) {
                rootView?.alpha = if (playing) 1f else 0.86f
            }
            return
        }
        lastDisplayedMain = targetMain
        lastDisplayedSub = targetSub
        withContext(Dispatchers.Main.immediate) {
            mainText?.text = targetMain
            subText?.apply {
                text = targetSub
                visibility = if (targetSub.isNotBlank()) View.VISIBLE else View.GONE
            }
            rootView?.alpha = if (playing) 1f else 0.86f
        }
    }

    private suspend fun detach() = withContext(Dispatchers.Main.immediate) {
        val v = rootView ?: return@withContext
        runCatching { wm?.removeViewImmediate(v) }
        rootView = null
        windowRows.value = null
        mainText = null
        subText = null
        layoutParams = null
        currentStyle = null
        lastDisplayedMain = ""
        lastDisplayedSub = ""
    }

    private data class OverlayTick(
        val style: OverlayStyle,
        val state: PlaybackState,
        val offsetMs: Long,
    )
}
