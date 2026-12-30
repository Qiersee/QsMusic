package app.qsmusic.navigation

import kotlinx.coroutines.flow.first
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.lazy.LazyColumn
import app.qsmusic.core.designsystem.component.LocalSheetClose
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.saveable.rememberSaveable
import app.qsmusic.core.model.PhoneNotices.Kind
import app.qsmusic.core.model.PlaybackFailure
import app.qsmusic.core.model.FailureKind
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.qsmusic.R
import app.qsmusic.feature.settings.R as SR
import app.qsmusic.core.data.update.ReleaseInfo
import app.qsmusic.core.designsystem.R as Icons
import app.qsmusic.core.designsystem.component.*
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.PhoneNotices
import app.qsmusic.core.model.UiText
import app.qsmusic.feature.settings.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate

private enum class Detail { Logs, Feedback }

private data class Notice(
    val kind: Kind, val title: String, val hint: String? = null,
    val release: ReleaseInfo? = null, val failure: PlaybackFailure? = null,
    val eventId: Long = 0,
)

@Composable
internal fun PhoneNoticeHost(
    source: com.kyant.backdrop.Backdrop?,
    localNotes: Boolean, onLocalNotes: (Boolean) -> Unit,
    onRecord: (Boolean) -> Unit, onExpanded: (Boolean) -> Unit, onDark: Boolean,
    ready: Boolean, feedback: Boolean, update: ReleaseInfo?, failure: PlaybackFailure?,
    dismissFeedback: () -> Unit, dismissUpdate: () -> Unit,
    releaseSheet: ReleaseInfo?, presentRelease: (ReleaseInfo) -> Unit, closeRelease: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    var pendingVersion by remember(context) { mutableStateOf<Long?>(null) }
    LaunchedEffect(context) {
        pendingVersion = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val version = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
            val prefs = context.getSharedPreferences("release_notes", android.content.Context.MODE_PRIVATE)
            pendingChangelog(version, prefs.getLong("displayed", 0L))
        }
    }
    if (localNotes) {
        ReleaseSheet(null) { onLocalNotes(false) }
        // Count a real presentation, never a background launch or a deferred request.
        LaunchedEffect(pendingVersion) {
            val version = pendingVersion?.takeIf { it > 0L } ?: return@LaunchedEffect
            withFrameMillis { }
            context.getSharedPreferences("release_notes", android.content.Context.MODE_PRIVATE)
                .edit().putLong("displayed", version).apply()
            pendingVersion = 0L
        }
    }
    val showingRelease = localNotes || releaseSheet != null
    if (!localNotes && releaseSheet != null) ReleaseSheet(releaseSheet, closeRelease)
    val decision = resolveStartupBanner(feedback, false, update?.url)
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    var current by remember { mutableStateOf<Notice?>(null) }
    var queued by remember { mutableStateOf<PhoneNotices.Message?>(null) }
    var reported by remember { mutableStateOf<PlaybackFailure?>(null) }
    var seen by rememberSaveable { mutableLongStateOf(-1L) }
    LaunchedEffect(failure?.operationId) {
        reported = failure?.takeUnless { it.operationId == seen }
    }
    LaunchedEffect(Unit) {
        PhoneNotices.messages.collect { event ->
            if (resumed && (queued?.kind?.actionable != true || event.kind.actionable)) {
                if (current?.kind?.actionable == false) current = null
                queued = event
            }
        }
    }
    val releaseTitle = stringResource(R.string.update_available_banner).trimEnd(' ', '→')
    val feedbackTitle = stringResource(R.string.feedback_reply_banner).trimEnd(' ', '→')
    val releaseHint = stringResource(SR.string.notice_update)
    val feedbackHint = stringResource(SR.string.notice_reply)
    val actionsHint = stringResource(SR.string.notice_actions)
    val failureTitle = reported?.let { failure ->
        when (failure.detail.errorCode) {
            "ACCOUNT", "SUBSCRIPTION" -> if (failure.source == app.qsmusic.core.model.Source.Spotify)
                UiText.SpotifyPremiumRequiredForPlayback() else UiText.AppleMusicSubscriptionRequired()
            else -> localizedFailureTitle(failure.detail.kind)
        }
    }
    val problem = stringResource(SR.string.notice_problem)
    // Keep the selected content stable throughout opening, nested routes and reverse motion.
    LaunchedEffect(current, resumed, ready, showingRelease, reported, queued, feedback, update, pendingVersion) {
        if (!resumed || current != null || showingRelease) return@LaunchedEffect
        val event = queued
        val failed = reported
        when {
            failed != null -> {
                seen = failed.operationId
                reported = null
                current = Notice(Kind.PlaybackError, failureTitle ?: problem, actionsHint, failure = failed)
                if (event?.kind == Kind.PlaybackError) queued = null
            }
            event != null -> {
                queued = null
                current = when (event.kind) {
                    Kind.Release -> Notice(event.kind, releaseTitle, releaseHint)
                    Kind.Feedback -> Notice(event.kind, feedbackTitle, feedbackHint)
                    Kind.PlaybackError -> Notice(event.kind, event.text, actionsHint)
                    else -> Notice(event.kind, event.text)
                }.copy(eventId = event.id)
            }
            pendingVersion == null -> return@LaunchedEffect
            ready && (pendingVersion ?: 0L) > 0L -> {
                // Let the landing screen settle before animating the sheet.
                delay(360)
                onLocalNotes(true)
            }
            ready && decision?.kind == StartupBannerKind.FeedbackReply ->
                current = Notice(Kind.Feedback, feedbackTitle, feedbackHint)
            ready && decision != null && update != null ->
                current = Notice(Kind.Release, releaseTitle, releaseHint, release = update)
        }
    }
    val shouldRecord = current?.kind?.actionable == true && resumed
    DisposableEffect(shouldRecord) {
        onRecord(shouldRecord)
        onDispose { if (shouldRecord) onRecord(false) }
    }
    val notice = current ?: return
    key(notice) {
        val quiet = rememberReducedMotion()
        var opened by remember { mutableStateOf(false) }
        var closing by remember { mutableStateOf(false) }
        var returned by remember { mutableStateOf(false) }
        var detail by remember { mutableStateOf<Detail?>(null) }
        val expand = remember { Animatable(0f) }
        var origin by remember { mutableStateOf(Rect.Zero) }
        val finish: () -> Unit = {
            when (notice.kind) {
                Kind.Feedback -> dismissFeedback()
                Kind.Release -> if (update == notice.release) dismissUpdate()
                else -> Unit
            }
            current = null
        }
        val close: () -> Unit = {
            if (detail != null) detail = null else closing = true
        }
        if (opened) {
            DisposableEffect(Unit) {
                onExpanded(true)
                onDispose { onExpanded(false) }
            }
            LaunchedEffect(closing, quiet) {
                val end = if (closing) 0f else 1f
                if (quiet) expand.snapTo(end) else expand.animateTo(end,
                    tween(if (closing) 360 else 430, easing = CubicBezierEasing(.22f, .74f, .16f, 1f)))
                if (closing) {
                    returned = true
                    opened = false
                }
            }
            BackHandler(onBack = close)
            Box(Modifier.fillMaxSize().graphicsLayer {
                val f = expand.value
                shape = if (f == 1f) RectangleShape else NoticeShape(origin, f)
                clip = true
                alpha = (f * 4f).coerceIn(0f, 1f)
            }.background(Qs.colors.background).pointerInput(Unit) { detectTapGestures { } }
                .semantics { paneTitle = notice.title }) {
                val padding = WindowInsets.navigationBars.asPaddingValues()
                androidx.compose.animation.Crossfade(detail, animationSpec = tween(if (quiet) 0 else 200),
                    label = "noticeDetails") { route ->
                    when (route) {
                        Detail.Logs -> LogSettingsScreen(padding, close)
                        Detail.Feedback -> FeedbackScreen(padding, close)
                        null -> when {
                            notice.kind == Kind.PlaybackError -> ProblemPage(notice, padding, close) { detail = it }
                            else -> FeedbackScreen(padding, close)
                        }
                    }
                }
            }
        }
        // The same pill remains mounted while the page is open. Back reverses the
        // original blur and lift before a separate, interruptible exit.
        if (notice.kind.actionable) {
            Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = 6.dp), contentAlignment = Alignment.TopCenter) {
                NoticePill(notice, onDark, quiet, resumed && !opened, returned, finish, Modifier
                    .onGloballyPositioned { if (!opened) origin = it.boundsInRoot() }
                    .graphicsLayer {
                        val t = (expand.value / .56f).coerceIn(0f, 1f)
                        scaleX = 1f - .19f * t
                        scaleY = scaleX
                        alpha = 1f - t
                        translationY = -16.dp.toPx() * t
                        soften(t)
                    }, hidden = opened, source = source, retire = showingRelease) {
                    if (notice.kind == Kind.Release) {
                        notice.release?.let(presentRelease)
                    } else if (!opened && !origin.isEmpty) {
                        returned = false
                        closing = false
                        opened = true
                    }
                }
            }
        } else {
            Popup(alignment = Alignment.TopCenter, properties = PopupProperties(focusable = false, clippingEnabled = false)) {
                Box(Modifier.statusBarsPadding().padding(top = 6.dp)) {
                    NoticePill(notice, onDark, quiet, resumed, false, finish)
                }
            }
        }
    }
}

private fun GraphicsLayerScope.soften(amount: Float) {
    val radius = 10.dp.toPx() * amount.coerceIn(0f, 1f)
    renderEffect = if (radius > .1f && android.os.Build.VERSION.SDK_INT >= 31) BlurEffect(radius, radius) else null
}

private val Kind.icon get() = when (this) {
    Kind.Release, Kind.Download -> Icons.drawable.ic_download
    Kind.Feedback -> SR.drawable.ic_feedback
    Kind.PlaybackError -> Icons.drawable.ic_volume_down
    Kind.Done -> Icons.drawable.ic_check
    Kind.Error -> Icons.drawable.ic_info
    Kind.Offline -> Icons.drawable.ic_cache
    Kind.Lyrics -> Icons.drawable.ic_lyrics
    Kind.Favorite -> Icons.drawable.ic_heart
    Kind.Playlist -> Icons.drawable.ic_queue
    Kind.Share -> Icons.drawable.ic_share
    Kind.Skip -> Icons.drawable.ic_next
    Kind.Account -> Icons.drawable.ic_person
    Kind.Music -> Icons.drawable.ic_music_note
    Kind.Settings -> Icons.drawable.ic_settings
    Kind.Log -> Icons.drawable.ic_list
    Kind.Search -> Icons.drawable.ic_recognize
    Kind.Info -> Icons.drawable.ic_info
}

private class NoticeShape(val start: Rect, val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val rect = androidx.compose.ui.geometry.lerp(start, Rect(Offset.Zero, size), progress)
        return Outline.Rounded(RoundRect(rect, CornerRadius(start.height * .5f * (1f - progress))))
    }
}

@Composable
private fun NoticePill(
    notice: Notice, onDark: Boolean, quiet: Boolean, active: Boolean, returned: Boolean, dismiss: () -> Unit,
    modifier: Modifier = Modifier, hidden: Boolean = false, source: com.kyant.backdrop.Backdrop? = null, retire: Boolean = false, open: (() -> Unit)? = null,
) {
    val accessibility = LocalAccessibilityManager.current
    val finish by rememberUpdatedState(dismiss)
    var pressed by remember { mutableStateOf(false) }
    var exiting by remember { mutableStateOf(false) }
    LaunchedEffect(retire) { if (retire) exiting = true }
    var second by remember { mutableStateOf(false) }
    val text = if (second) notice.hint ?: notice.title else notice.title
    val change = remember { Animatable(1f) }
    var visible by remember { mutableStateOf(text) }
    LaunchedEffect(text, quiet) {
        if (visible != text && !quiet) change.animateTo(0f, tween(125))
        visible = text
        if (quiet) change.snapTo(1f) else change.animateTo(1f, tween(200))
    }
    var travel by remember(visible, quiet) { mutableStateOf<Long?>(null) }
    val travelMs = travel ?: 0L
    val baseMs = if (returned) 900L else PhoneNotices.readingMs(text, travelMs)
    val duration = accessibility?.calculateRecommendedTimeoutMillis(baseMs,
        containsIcons = true, containsText = true, containsControls = true)?.coerceAtLeast(baseMs) ?: baseMs
    val phase = remember { Animatable(if (quiet) 1f else 0f) }
    val pressure by animateFloatAsState(if (pressed && !quiet) 1.035f else 1f, spring(.72f, 550f), label = "noticePress")
    var drag by remember { mutableFloatStateOf(0f) }
    val offset by animateFloatAsState(drag, if (pressed || quiet) snap() else spring(.75f, 540f), label = "noticeDrag")
    LaunchedEffect(exiting, quiet) {
        if (exiting) {
            if (!quiet) phase.animateTo(0f, tween(275, easing = CubicBezierEasing(.4f, 0f, .6f, 1f)))
            finish()
        } else if (!quiet) phase.animateTo(1f, spring(.64f, 122f)) else phase.snapTo(1f)
    }
    // A single visible-time clock drives both placement and expiry. Pausing,
    // touching, or opening a detail never silently consumes the remaining text.
    var elapsed by remember(visible, second, travelMs) { mutableLongStateOf(0L) }
    var left by remember(visible, second, returned, duration, travelMs) {
        mutableLongStateOf(if (returned) duration else duration - travelMs)
    }
    LaunchedEffect(active, pressed, second, returned, duration, exiting, travel, visible) {
        if (!active || pressed || exiting || travel == null || visible != text) return@LaunchedEffect
        if (!returned && (notice.hint != null || travelMs > 0)) {
            snapshotFlow { phase.value >= 1f && change.value >= 1f }.first { it }
        }
        if (!returned && travelMs > 0) {
            var previous = withFrameMillis { it }
            while (elapsed < travelMs) {
                val frame = withFrameMillis { it }
                elapsed = minOf(travelMs, elapsed + (frame - previous).coerceIn(0L, 64L))
                previous = frame
            }
            withFrameMillis { }
        }
        val start = android.os.SystemClock.elapsedRealtime()
        try {
            kotlinx.coroutines.coroutineScope {
                val ticker = if (returned || travelMs == 0L) null else launch {
                    var previous = withFrameMillis { it }
                    while (true) {
                        val now = withFrameMillis { it }
                        elapsed += (now - previous).coerceIn(0L, 64L)
                        previous = now
                    }
                }
                try { delay(left) } finally { ticker?.cancel() }
            }
            if (!returned && !second && notice.hint != null) second = true else exiting = true
        } finally {
            left = (left - (android.os.SystemClock.elapsedRealtime() - start)).coerceAtLeast(0L)
        }
    }
    val shape = RoundedCornerShape(27.dp)
    val palette = app.qsmusic.core.designsystem.theme.qsColorsForSurface(onDark)
    val enabled = active && !exiting && !retire
    val gestures = if (hidden) Modifier.clearAndSetSemantics { } else Modifier
        .semantics {
            liveRegion = LiveRegionMode.Polite
            this.dismiss { exiting = true; true }
        }
        .onPreviewKeyEvent { event ->
            if (event.key == Key.Escape && event.type == KeyEventType.KeyUp) { exiting = true; true } else false
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(false, PointerEventPass.Initial)
                pressed = true
                var distance = 0f
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        distance += change.position.y - change.previousPosition.y
                        drag = distance.coerceIn(-96.dp.toPx(), 0f)
                        if (drag < -viewConfiguration.touchSlop) change.consume()
                        if (!change.pressed) {
                            if (drag < -24.dp.toPx()) exiting = true
                            break
                        }
                    }
                } finally { pressed = false; drag = 0f }
            }
        }.then(if (open == null) Modifier else Modifier.qsFocusRing(shape).clickable(enabled = enabled, role = Role.Button,
            onClickLabel = notice.hint, onClick = open))
    Row(Modifier.widthIn(max = 376.dp).padding(horizontal = 16.dp).then(modifier).graphicsLayer {
        val hiddenFraction = 1f - phase.value
        scaleX = (1f - .58f * hiddenFraction) * pressure
        scaleY = (1f + .82f * hiddenFraction) * pressure
        translationY = -(size.height * 1.41f + 52.dp.toPx()) * hiddenFraction + offset
        alpha = phase.value.coerceIn(0f, 1f)
        this.shape = shape
        shadowElevation = 8.dp.toPx()
        soften(hiddenFraction)
    }.clip(shape).frostedNotice(source, shape, if (onDark) palette.surfaceAlt else palette.surface, active && !exiting)
        .then(gestures).animateContentSize(tween(if (quiet) 0 else 305, easing = FastOutSlowInEasing))
        .heightIn(min = 52.dp).padding(start = 15.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(painterResource(notice.kind.icon), null, Modifier.size(21.dp), tint = palette.label)
        // Measure QsText itself so custom faces, font weight and language determine overflow.
        // 46 dp precede the text (15 + 21 + 10), 20 dp follow it.
        val line = if (quiet) visible else visible.replace(Regex("[\\r\\n]+"), " ")
        var textWidth by remember(visible) { mutableIntStateOf(0) }
        val viewport = if (quiet) Modifier else noticeMarquee({ textWidth }, { elapsed }).layout { measurable, constraints ->
            val child = measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
            val width = minOf(child.width, constraints.maxWidth)
            val excess = child.width - width
            textWidth = child.width
            travel = if (excess == 0) 0L else PhoneNotices.travelMs(noticeOrigin(width.toFloat()) + excess / density)
            layout(width, child.height) { child.place(0, 0) }
        }
        if (quiet) SideEffect { travel = 0L }
        Text(line, Modifier.weight(1f, fill = false).padding(vertical = 12.dp).graphicsLayer {
            alpha = change.value
            translationY = (1f - change.value) * (if (visible == text) 5.dp else (-5).dp).toPx()
            soften(1f - change.value)
        }.then(viewport), softWrap = quiet, maxLines = if (quiet) Int.MAX_VALUE else 1,
            color = palette.label, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp)
    }
}

// Start at 40% of the pill width. This value and the reading deadline use the same dp units.
private fun Density.noticeOrigin(width: Float) = ((width / density + 66f) * .4f - 46f).coerceAtLeast(0f)

@Composable
private fun noticeMarquee(textWidth: () -> Int, elapsed: () -> Long): Modifier {
    val frame = rememberGraphicsLayer()
    val soft = rememberGraphicsLayer()
    return Modifier.clipToBounds().graphicsLayer {
        compositingStrategy = if (textWidth() > size.width) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithCache {
        val width = textWidth().toFloat()
        if (width <= size.width || size.width <= 0f) return@drawWithCache onDrawWithContent { drawContent() }
        val start = noticeOrigin(size.width)
        val cycle = width + 24.dp.toPx()
        val edge = minOf(size.width * .18f, 13.dp.toPx())
        val fade = edge / size.width
        val mask = Brush.horizontalGradient(0f to Color.Transparent, fade to Color.Black,
            1f - fade to Color.Black, 1f to Color.Transparent)
        val radius = 1.65.dp.toPx()
        soft.renderEffect = if (android.os.Build.VERSION.SDK_INT >= 31) BlurEffect(radius, radius) else null
        onDrawWithContent {
            val origin = PhoneNotices.marqueeOffset(elapsed(), start, cycle / density) * density
            // Record the visible window only, even for an arbitrarily long message.
            frame.record {
                for (copy in 0..1) {
                    val x = origin + copy * cycle
                    if (x < size.width && x + width > 0f) {
                        translate(if (layoutDirection == LayoutDirection.Ltr) x else size.width - width - x) {
                            this@onDrawWithContent.drawContent()
                        }
                    }
                }
            }
            if (soft.renderEffect != null) {
                soft.record { drawLayer(frame) }
                clipRect(right = edge) { drawLayer(soft) }
                clipRect(left = edge, right = size.width - edge) { drawLayer(frame) }
                clipRect(left = size.width - edge) { drawLayer(soft) }
            } else drawLayer(frame)
            drawRect(mask, blendMode = BlendMode.DstIn)
        }
    }
}

@Composable
private fun ProblemPage(notice: Notice, padding: PaddingValues, close: () -> Unit, show: (Detail) -> Unit) {
    val title = stringResource(SR.string.notice_problem)
    var help by remember { mutableStateOf(false) }
    val reduceMotion = rememberReducedMotion()
    GlassPage(close, padding, title = title) { inner ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(inner).padding(horizontal = 16.dp, vertical = 18.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Icon(painterResource(Kind.PlaybackError.icon), null, Modifier.size(38.dp), tint = Qs.colors.danger)
            Spacer(Modifier.height(12.dp))
            Text(notice.title, color = Qs.colors.label, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            notice.failure?.let { failure ->
                Text(failure.trackTitle.ifBlank { failure.source.label }, Modifier.padding(top = 6.dp),
                    color = Qs.colors.secondaryLabel, fontSize = 15.sp)
                RecoveryDiagnosticDisclosure(listOf(failure.detail), modifier = Modifier.padding(top = 12.dp))
            }
            }
            Spacer(Modifier.height(22.dp))
            SettingsGroup {
                SettingsRow(stringResource(SR.string.notice_help), icon = Icons.drawable.ic_info, showChevron = false,
                    onClick = { help = !help }, trailing = {
                        val angle by animateFloatAsState(if (help) 180f else 0f,
                            tween(if (reduceMotion) 0 else 190), label = "expandHelp")
                        Icon(painterResource(Icons.drawable.ic_chevron_down),
                            stringResource(if (help) Icons.string.recovery_hide_details else Icons.string.recovery_show_details),
                            Modifier.size(16.dp).graphicsLayer { rotationZ = angle }, tint = Qs.colors.secondaryLabel)
                    })
                androidx.compose.animation.AnimatedVisibility(help,
                    enter = if (reduceMotion) androidx.compose.animation.EnterTransition.None else
                        androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                    exit = if (reduceMotion) androidx.compose.animation.ExitTransition.None else
                        androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
                    val advice = stringResource(when (notice.failure?.detail?.kind
                        ?: FailureKind.Unknown) {
                        FailureKind.AuthRequired -> Icons.string.help_auth
                        FailureKind.AuthExpired -> Icons.string.help_expired
                        FailureKind.Network -> Icons.string.help_network
                        FailureKind.Timeout -> Icons.string.help_timeout
                        FailureKind.PermissionRequired -> Icons.string.help_permission
                        FailureKind.RateLimited -> Icons.string.help_limit
                        FailureKind.ServerUnavailable -> Icons.string.help_server
                        FailureKind.NotFound -> Icons.string.help_missing
                        FailureKind.Unsupported -> Icons.string.help_unsupported
                        FailureKind.ParseError -> Icons.string.help_parse
                        FailureKind.Unknown -> Icons.string.help_unknown
                    })
                    val resolution = if (notice.failure?.detail?.errorCode in setOf("ACCOUNT", "SUBSCRIPTION"))
                        UiText.SwitchSource() else advice
                    Text(resolution, Modifier.padding(start = 50.dp, end = 16.dp, bottom = 16.dp),
                        color = Qs.colors.secondaryLabel, fontSize = 15.sp, lineHeight = 22.sp)
                }
                SettingsDivider()
                SettingsRow(stringResource(SR.string.notice_logs), icon = Icons.drawable.ic_list, onClick = { show(Detail.Logs) })
                SettingsDivider()
                SettingsRow(stringResource(SR.string.notice_feedback), icon = SR.drawable.ic_feedback, onClick = { show(Detail.Feedback) })
            }
        }
    }
}

private val noteBullet = Regex("""^(?:-\s*(?=[^0-9-])|[*]\s+)""")
private val noteHeading = Regex("""^#{1,6}\s+""")
private val noteMarkers = setOf("[!IMPORTANT]", "[!NOTE]", "[!TIP]", "[!CAUTION]", "[!WARNING]")

/** Render GitHub callouts as native, selectable text. Never interpret remote HTML as UI. */
@Composable
private fun NoteText(text: String, color: Color, surface: Modifier, bold: Boolean) {
    val accent = Qs.colors.action
    val annotated = androidx.compose.ui.text.buildAnnotatedString {
        var pos = 0
        for (match in noteLink.findAll(text)) {
            append(text.substring(pos, match.range.first))
            val start = length
            append(match.groupValues[1])
            addLink(androidx.compose.ui.text.LinkAnnotation.Url(match.groupValues[2],
                androidx.compose.ui.text.TextLinkStyles(style = androidx.compose.ui.text.SpanStyle(
                    color = accent, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline))),
                start, length)
            pos = match.range.last + 1
        }
        append(text.substring(pos))
    }
    Text(annotated, surface, color = color, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        fontSize = 15.sp, lineHeight = 22.sp)
}

private val noteLink = Regex("""\[([^\]]+)]\((https://[^)\s]+)\)""")

internal fun pendingChangelog(version: Long, displayed: Long): Long =
    if (version > displayed) version else 0L

@Composable
internal fun ReleaseSheet(info: ReleaseInfo?, close: () -> Unit) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val notes = info?.notes ?: remember(resources, androidx.compose.ui.platform.LocalConfiguration.current) {
        resources.openRawResource(R.raw.release_notes).bufferedReader().use { it.readText() }
    }
    val published = if (info == null) stringResource(SR.string.full_changelog) else stringResource(Icons.string.release_published, info.tag)
    val empty = stringResource(Icons.string.release_empty)
    val lines = remember(notes, empty) {
        notes.ifBlank { empty }.lineSequence().map { it.trim() }.map { line ->
            val quote = line.startsWith("> ")
            val text = if (quote) line.drop(2).trimStart() else line
            val heading = noteHeading.containsMatchIn(text) || text.startsWith("**") && text.endsWith("**") ||
                (text.isNotEmpty() && Character.getType(text.codePointAt(0)) == Character.OTHER_SYMBOL.toInt())
            val clean = text.replace(noteHeading, "").replace("**", "").replace(noteBullet, "•  ")
            Triple(quote, heading, if (text == ">" || text in noteMarkers) "" else clean)
        }.filter { it.third.isNotBlank() }.toList()
    }
    QsGlasmioSheet(
        title = published,
        expandable = true,
        onDismissRequest = close,
    ) {
        val dismissSheet = LocalSheetClose.current
        Column(Modifier.fillMaxSize().padding(start = 22.dp, end = 22.dp, bottom = 16.dp)) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(lines.size) { index ->
                    val (quote, heading, text) = lines[index]
                    val surface = if (quote) Modifier.fillMaxWidth().background(Qs.colors.fill, RoundedCornerShape(13.dp)).padding(12.dp)
                        else Modifier.padding(top = if (heading && index > 0) 14.dp else 0.dp, bottom = 7.dp)
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        NoteText(text, Qs.colors.label, surface, heading)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            val shape = RoundedCornerShape(24.dp)
            Box(Modifier.fillMaxWidth().clip(shape).background(Qs.colors.action).qsFocusRing(shape)
                .clickable(role = Role.Button) {
                    if (info == null) dismissSheet() else runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.url))) }
                        .onSuccess { dismissSheet() }
                        .onFailure { PhoneNotices.show(UiText.PageUnavailable(), Kind.Error) }
                }.heightIn(min = 48.dp).padding(12.dp), contentAlignment = Alignment.Center) {
                Text(if (info == null) stringResource(SR.string.close_changelog) else UiText.OpenDownloads(), color = Qs.colors.onAction,
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
