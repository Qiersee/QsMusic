package app.qsmusic.navigation

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.draw.drawWithContent
import kotlin.math.hypot
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import app.qsmusic.core.designsystem.component.qsFocusRing
import app.qsmusic.core.designsystem.component.rememberReducedMotion
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.feature.settings.R

internal fun yearEdition(version: Long, today: java.time.LocalDate) =
    version == 79L && withinYearWelcome(today)

internal fun withinYearWelcome(today: java.time.LocalDate) = today <= java.time.LocalDate.of(2027, 1, 7)

private val Berry = Color(0xFFA80F49)
private val Midnight = Color(0xFF071E41)
private val Paper = Color(0xFFFFF8EF)
private val Lime = Color(0xFFDFEF37)
private val Ink = Color(0xFF131313)
private val Sweep = CubicBezierEasing(.22f, .77f, .18f, 1f)

private fun Float.between(start: Float, end: Float) =
    ((this - start) / (end - start)).coerceIn(0f, 1f)

@Composable
internal fun YearWelcome(
    powerSaving: Boolean,
    startOnNotes: Boolean = false,
    onNotesShown: () -> Unit = {},
    includeNotes: Boolean = true,
    close: () -> Unit,
) {
    var reading by rememberSaveable { mutableStateOf(startOnNotes) }
    var finished by rememberSaveable { mutableStateOf(startOnNotes) }
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    val reveal = remember { Animatable(if (finished) 1f else 0f) }
    val shown by rememberUpdatedState(onNotesShown)
    val quiet = rememberReducedMotion() || powerSaving
    val density = LocalDensity.current
    var settled by rememberSaveable { mutableStateOf(quiet || reading) }
    val time = remember { Animatable(if (settled) 1f else 0f) }
    // Finishing the drawing (including Back / reduced motion) never accepts the greeting.
    LaunchedEffect(quiet, settled) {
        if (quiet || settled) time.snapTo(1f)
        else time.animateTo(1f, tween(2450, easing = LinearEasing))
        settled = true
    }
    LaunchedEffect(reading, quiet) {
        if (!reading) return@LaunchedEffect
        if (quiet || finished) reveal.snapTo(1f)
        else reveal.animateTo(1f, tween(800, easing = LinearEasing))
        finished = true
        withFrameMillis { }
        shown()
    }
    Dialog(
        onDismissRequest = {
            if (reading || settled) close() else settled = true
        },
        properties = DialogProperties(
            dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
            val sound = view.isSoundEffectsEnabled
            view.isSoundEffectsEnabled = false
            onDispose { view.isSoundEffectsEnabled = sound }
        }
        CompositionLocalProvider(LocalDensity provides density) {
            Box(Modifier.fillMaxSize()) {
                if (!finished) Poster(time, quiet, { origin = it }) {
                    if (!reading) {
                        if (!includeNotes) return@Poster close()
                        reading = true
                        settled = true
                    }
                }
                if (reading) YearNotes(reveal, origin, finished, quiet, close)
            }
        }
    }
}

@Composable
private fun Poster(
    time: Animatable<Float, AnimationVector1D>,
    quiet: Boolean,
    anchor: (Offset) -> Unit,
    proceed: () -> Unit,
) {
    val welcome = stringResource(R.string.welcome_2027)
    BoxWithConstraints(Modifier.fillMaxSize().drawBehind {
        drawRect(lerp(Midnight, Berry, time.value.between(.27f, .55f)))
    }.windowInsetsPadding(WindowInsets.safeDrawing)) {
        val wide = maxWidth > maxHeight
        val compact = maxHeight < 540.dp || maxWidth < 340.dp
        val margin = if (compact) 16.dp else 23.dp
        val actionWidth = maxWidth * (if (wide) .23f else .46f)
        val poster = Modifier.semantics { contentDescription = "2027" }
        val header: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text(welcome, color = Paper, fontWeight = FontWeight.Bold, fontSize = if (wide) 21.sp else 26.sp,
                    letterSpacing = (-.5).sp, modifier = Modifier.weight(2f, fill = false))
                Spacer(Modifier.width(8.dp))
                Text("QsMusic.", color = Paper.copy(alpha = .78f), fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f, fill = false))
            }
        }
        val footer: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween) {
                val size = if (wide) 23 else if (compact) 30 else 41
                Text(if (wide) "keep playing." else "keep\nplaying.", color = Paper, fontSize = size.sp, lineHeight = (size - 2).sp,
                    fontWeight = FontWeight.Bold, letterSpacing = (-1.6).sp,
                    modifier = Modifier.weight(1f).graphicsLayer {
                        val reveal = Sweep.transform(time.value.between(.53f, .86f))
                        alpha = reveal
                        translationY = (1f - reveal) * 22.dp.toPx()
                    })
                Spacer(Modifier.width(8.dp))
                YearAction(quiet, stringResource(R.string.celebrate_2027), true, Modifier.widthIn(max = actionWidth).onGloballyPositioned { anchor(it.boundsInRoot().center) }, proceed)
            }
        }
        Column(Modifier.fillMaxSize().padding(horizontal = margin, vertical = if (wide) 6.dp else margin)) {
            header()
            YearNumbers(time, poster.fillMaxWidth().weight(1f).padding(vertical = if (wide) 5.dp else margin), wide)
            footer()
        }
    }
}

@Composable
private fun YearAction(quiet: Boolean, action: String, enabled: Boolean, modifier: Modifier, proceed: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && !quiet) .95f else 1f, tween(110), label = "celebrate")
    var accepted by remember { mutableStateOf(false) }
    Row(
        modifier.semantics { contentDescription = action }.graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape)
            .background(Lime).qsFocusRing(CircleShape, onDark = false)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button) {
                if (!accepted) {
                    accepted = true
                    proceed()
                }
            }
            .heightIn(min = 58.dp).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(action, color = Ink, fontSize = 18.sp,
            fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
        Canvas(Modifier.size(20.dp)) {
            val end = Offset(size.width * .87f, size.height * .13f)
            val pen = 2.3.dp.toPx()
            drawLine(Ink, Offset(end.y, end.x), end, pen)
            drawLine(Ink, Offset(end.y, end.y), end, pen, StrokeCap.Square)
            drawLine(Ink, Offset(end.x, end.x), end, pen, StrokeCap.Square)
        }
    }
}

// Poster lettering lives on a 202 × 203 grid. The numerals share a baseline and
// curved overshoots, independent of the fonts used for readable copy and actions.
@Composable
private fun YearNumbers(time: Animatable<Float, AnimationVector1D>, modifier: Modifier, wide: Boolean) {
    Box(modifier.drawWithCache {
        val two = Path().apply {
            moveTo(1f, 36f)
            cubicTo(1f, 12f, 20f, 0f, 49f, 0f)
            cubicTo(80f, 0f, 98f, 11f, 98f, 32f)
            cubicTo(98f, 55f, 76f, 62f, 48f, 75f)
            if (wide) {
                cubicTo(64f, 76f, 86f, 75f, 98f, 72f)
                quadraticTo(103f, 98f, 94f, 98f)
                cubicTo(64f, 101f, 23f, 101f, 4f, 98f)
                quadraticTo(-2f, 97f, 1f, 78f)
            } else {
                lineTo(98f, 75f); lineTo(98f, 99f); lineTo(1f, 99f); lineTo(1f, 78f)
            }
            cubicTo(14f, 56f, 65f, 49f, 65f, 33f)
            cubicTo(65f, 19f, 34f, 18f, 34f, 36f)
            close()
        }
        val zero = Path().apply {
            fillType = PathFillType.EvenOdd
            addOval(Rect(0f, 0f, 100f, 100f))
            addOval(Rect(33f, 23f, 67f, 77f))
        }
        val six = Path().apply {
            fillType = PathFillType.EvenOdd
            moveTo(99f, 30f)
            cubicTo(96f, 9f, 78f, 0f, 52f, 0f)
            cubicTo(18f, 0f, 0f, 17f, 0f, 52f)
            cubicTo(0f, 85f, 19f, 100f, 52f, 100f)
            cubicTo(80f, 100f, 100f, 88f, 100f, 66f)
            cubicTo(100f, 36f, 60f, 27f, 32f, 43f)
            cubicTo(32f, 19f, 61f, 15f, 65f, 30f)
            close()
            addOval(Rect(35f, 56f, 67f, 80f))
        }
        val seven = Path().apply {
            if (wide) {
                moveTo(0f, 4f)
                cubicTo(24f, -2f, 72f, -1f, 95f, 2f)
                quadraticTo(101f, 3f, 100f, 23f)
            } else {
                moveTo(0f, 1f); lineTo(100f, 1f); lineTo(100f, 23f)
            }
            cubicTo(75f, 49f, 58f, 75f, 55f, 99f)
            lineTo(17f, 99f)
            cubicTo(20f, 73f, 39f, 44f, 59f, 27f)
            lineTo(0f, 27f); close()
        }
        val play = Path().apply {
            moveTo(-4f, -6f); lineTo(6f, 0f); lineTo(-4f, 6f); close()
        }
        val sx = if (wide) size.width / 400f else minOf(size.width / 202f, size.height / 194f)
        val sy = if (wide) size.height / 100f else minOf(size.height / 203f, sx * 1.32f)
        onDrawBehind {
            val t = time.value
            val turn = FastOutSlowInEasing.transform(t.between(.27f, .58f))
            val bloom = Sweep.transform(t.between(.52f, .84f))
            if (sx <= 0f || sy <= 0f) return@onDrawBehind
            translate(if (wide) 0f else center.x - 101f * sx, if (wide) 0f else center.y - 101.5f * sy) {
                scale(sx, sy, Offset.Zero) {
                    fun digit(path: Path, x: Float, y: Float, delay: Float) {
                        val rise = Sweep.transform(t.between(delay, delay + .21f))
                        translate(x, y + 24f * (1f - rise)) { drawPath(path, Paper, alpha = rise) }
                    }
                    if (wide) {
                        // The moving seams keep the four letters in contact as pressure passes left.
                        val push = 9f * kotlin.math.sin(turn * Math.PI).toFloat() -
                            3f * kotlin.math.sin(t.between(.57f, .79f) * Math.PI).toFloat()
                        fun cell(left: Float, right: Float, angle: Float, block: DrawScope.() -> Unit) {
                            translate(left, 0f) {
                                scale((right - left) / 100f, .974f, Offset(0f, 50f)) {
                                    rotate(angle, Offset(50f, 50f), block)
                                }
                            }
                        }
                        val a = 102f - push * .24f
                        val b = 199f - push * .6f
                        val c = 301f - push
                        cell(0f, a, -1.1f) { digit(two, 0f, 0f, 0f) }
                        cell(a, b, 2f + push * .35f) { digit(zero, 0f, 0f, .025f) }
                        cell(b, c, -1.4f - push * .16f) { digit(two, 0f, 0f, .05f) }
                        clipRect(c - 1f, 0f, 400f, 100f) {
                            cell(c, 400f, 1f + push * .15f) {
                                if (turn < 1f) digit(six, 0f, -104f * turn, .07f)
                                if (turn > 0f) digit(seven, 0f, 104f * (1f - turn), 0f)
                            }
                        }
                    } else {
                        digit(two, 0f, 0f, 0f)
                        digit(zero, 102f, 0f, .025f)
                        digit(two, 0f, 103f, .05f)
                        clipRect(101f, 102f, 203f, 204f) {
                            if (turn < 1f) digit(six, 102f, 103f - 104f * turn, .07f)
                            if (turn > 0f) digit(seven, 102f, 207f - 104f * turn, 0f)
                        }
                    }
                    if (bloom > 0f) translate(if (wide) 382f else 183f, if (wide) 81f else 182f) {
                        val radius = bloom * .84f * minOf(sx, sy)
                        scale(radius / sx, radius / sy, Offset.Zero) {
                            rotate((bloom - 1f) * 90f, Offset.Zero) {
                                repeat(6) { i ->
                                    rotate(i * 30f, Offset.Zero) {
                                        drawRect(Lime, Offset(-3.4f, -20f), androidx.compose.ui.geometry.Size(6.8f, 40f))
                                    }
                                }
                            }
                            drawCircle(Lime, 11f, Offset.Zero)
                            drawPath(play, Ink)
                        }
                    }
                }
            }
        }
    })
}

@Composable
private fun YearNotes(
    reveal: Animatable<Float, AnimationVector1D>,
    origin: Offset,
    finished: Boolean,
    quiet: Boolean,
    close: () -> Unit,
) {
    val lines = releaseLines(null)
    val title = stringResource(R.string.full_changelog)
    val done = stringResource(R.string.close_changelog)
    val clip = remember { Path() }
    // Two concentric fronts carry the button colour into the new page.
    // Remove the clip completely once the reveal is done.
    val transition = if (finished) Modifier else Modifier.clearAndSetSemantics { }.drawWithContent {
        val start = if (origin.isSpecified) origin else Offset(size.width * .8f, size.height * .87f)
        val reach = hypot(maxOf(start.x, size.width - start.x), maxOf(start.y, size.height - start.y)) + 2f
        val t = reveal.value
        val radius = reach * FastOutSlowInEasing.transform(t.between(.08f, .84f))
        drawCircle(Lime, reach * FastOutSlowInEasing.transform(t.between(0f, .76f)), start)
        if (radius > 0f) {
            clip.reset()
            clip.addOval(Rect(start, radius))
            clipPath(clip) { this@drawWithContent.drawContent() }
        }
    }
    Box(Modifier.fillMaxSize().then(transition).background(Midnight)
        .windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
        BoxWithConstraints(Modifier.widthIn(max = 740.dp).fillMaxSize()) {
            val short = maxHeight < 420.dp
            val inset = if (short) 18.dp else 23.dp
            val buttonWidth = maxWidth * .49f
            Column(Modifier.fillMaxSize().padding(horizontal = inset)) {
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
                    userScrollEnabled = finished,
                ) {
                    items(lines.size) { index ->
                        val (_, section, body) = lines[index]
                        val stagger = if (finished) Modifier else Modifier.graphicsLayer {
                            val start = .35f + minOf(index, 6) * .041f
                            val progress = Sweep.transform(reveal.value.between(start, 1f))
                            translationY = 36.dp.toPx() * (1f - progress)
                            alpha = progress
                        }
                        val intro = index == 0 && body == "新年快乐！🎉"
                        val row = Modifier.fillMaxWidth().then(stagger)
                        when {
                            intro -> Text(body, row.padding(top = 14.dp, bottom = 10.dp),
                                color = Lime, fontWeight = FontWeight.Black,
                                fontSize = if (short) 29.sp else 39.sp, letterSpacing = (-1).sp)
                            section -> Text(body, row.padding(top = 20.dp, bottom = 10.dp).semantics { heading() },
                                color = Paper, fontWeight = FontWeight.Bold, fontSize = 21.sp)
                            else -> Row(row.padding(vertical = 7.dp)) {
                                if (body.startsWith("•")) {
                                    Box(Modifier.padding(top = 9.dp, end = 11.dp).size(5.dp)
                                        .background(Lime, CircleShape))
                                }
                                SelectionContainer {
                                    NoteText(body.removePrefix("•").trimStart(), Paper.copy(alpha = .92f),
                                        Modifier, false, accent = Lime)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.fillMaxWidth().height(1.dp).background(Paper.copy(alpha = .25f)))
                Row(Modifier.fillMaxWidth().padding(vertical = if (short) 6.dp else inset),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(title, color = Paper, fontWeight = FontWeight.Bold, fontSize = 20.sp,
                        modifier = Modifier.weight(1f).semantics { heading() })
                    Spacer(Modifier.width(8.dp))
                    YearAction(quiet, done, finished, Modifier.widthIn(max = buttonWidth), close)
                }
            }
        }
    }
}
