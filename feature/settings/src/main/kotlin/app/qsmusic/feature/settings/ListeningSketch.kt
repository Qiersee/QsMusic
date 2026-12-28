package app.qsmusic.feature.settings

import android.graphics.PathMeasure
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.core.graphics.PathParser
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.qsmusic.core.designsystem.theme.Qs
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.random.Random

internal enum class Sketch {
    Notice, Lyrics, Radio, Download, Performance, Repairs, Rocket, Navigation,
    Soloist, LightHome, Loudness, LyricWrap, UiPolish,
    Voice, Effects, Model, Search, Library, Network, Touch, Retry, Notes, Tempo, Storage,
}

private val sketches = listOf(
    listOf(
        "M8 46 L8 17 Q8 10 15 10 L48 10 Q55 10 55 18 L55 43 Q55 49 48 49 L27 49 L16 56 L17 49 Q9 50 8 46",
        "M17 21 Q30 20 43 21", "M17 29 Q25 28 36 29", "M17 37 L29 37",
        "M46 27 Q46 34 39 36 Q46 37 47 44 Q48 37 54 35 Q47 34 46 27",
    ),
    listOf(
        "M8 39 C2 0 58 -5 56 38 L56 45 Q56 51 49 51 L44 50 L44 31 L51 29 Q54 30 56 34",
        "M12 32 C12 6 51 4 52 31",
        "M9 34 Q8 30 18 30 L20 50 Q8 55 8 44 L8 34",
        "M14 32 L15 47", "M29 39 L29 24 L39 21 L39 25 L29 28 L29 39 C22 46 19 36 29 37",
    ),
    listOf(
        "M7 44 L6 23 Q6 17 12 17 L52 17 Q58 17 58 23 L58 46 Q58 51 51 51 L12 51 Q7 51 7 44",
        "M11 16 L42 6", "M14 29 Q21 18 30 29 Q37 43 23 45 Q9 46 14 29",
        "M18 29 L14 36 L22 26 L17 41 L26 26 L21 42 L29 30 L25 41",
        "M39 27 L51 27 L44 27 L44 35 Q50 33 50 39 Q48 44 42 41 Q39 38 44 35",
    ),
    listOf(
        "M7 34 L10 49 Q11 54 17 54 L48 54 Q54 54 55 48 L57 34",
        "M10 36 L21 36 L25 42 L40 42 L44 36 L55 36",
        "M8 34 L16 19 L21 19", "M42 19 L48 19 L56 34",
        "M32 6 L32 32 L22 22 L32 32 L42 22",
    ),
    listOf(
        "M12 49 C-2 30 11 10 32 10 C54 10 65 33 52 49 Q32 51 12 49",
        "M13 34 C14 15 39 9 49 27",
        "M20 27 L17 24 L20 27", "M32 22 L32 17 L32 22",
        "M45 25 L35 39 Q30 45 27 39 Q25 36 31 34 L45 25",
    ),
    listOf(
        "M8 39 L38 9 C48 0 65 16 55 27 L26 56 C15 66 -2 49 8 39",
        "M21 29 L35 43 L44 34 L30 20 Z",
        "M14 42 L18 46 L22 49", "M42 14 L46 18 L50 22",
        "M47 41 Q47 50 39 51 Q47 52 47 60 Q48 52 56 51 Q48 50 47 41",
    ),
    listOf(
        "M17 33 C25 17 42 6 57 6 C57 23 46 39 31 47 Q23 41 17 33 Z",
        "M25 22 Q13 20 5 33 L17 32",
        "M41 40 Q43 51 30 59 L31 47",
        "M40 10 Q44 19 53 23",
        "M41 25 C41 32 30 32 30 25 C30 18 41 18 41 25 Z",
        "M35 22 Q33 22 33 25",
        "M18 35 L15 40 L24 49 L29 45",
        "M12 42 Q7 46 5 59 Q18 56 22 51 L14 53 L16 47 L10 50 Z",
    ),
    listOf(
        "M17 19 L47 19 C64 19 64 46 47 46 L17 46 C0 46 0 19 17 19 Z",
        "M29 31 L33 27 L37 31 L33 36 Z",
        "M45 28 C51 26 54 34 47 36 C41 36 40 30 45 28 Z",
        "M10 33 Q10 24 18 24 C29 24 29 41 18 41 Q10 41 10 33 Z",
    ),
    listOf(
        "M32 9 C46 9 55 19 55 32 C55 45 45 55 32 55 C19 55 9 45 9 32 C9 19 19 9 32 9 Z",
        "M21 41 Q31 37 43 42",
        "M18 32 Q31 27 46 33",
        "M16 23 Q31 17 48 24",
    ),
    listOf(
        "M9 37 L31 18 L53 37",
        "M16 35 L16 54 L46 54 L46 35",
        "M26 54 L26 42 Q31 39 36 42 L36 54",
        "M48 7 L48 11",
        "M58 14 L54 17",
        "M59 25 L55 25",
        "M47 14 C54 14 54 26 47 26 C40 26 40 14 47 14 Z",
    ),
    listOf(
        "M12 49 L12 31",
        "M22 49 L22 22",
        "M32 49 L32 21",
        "M42 49 L42 22",
        "M52 49 L52 33",
        "M8 52 Q32 51 56 52",
        "M8 14 Q32 13 56 14",
    ),
    listOf(
        "M9 17 Q27 16 46 17",
        "M9 33 Q24 32 37 33",
        "M9 48 Q22 47 35 48",
        "M48 17 Q57 25 48 33 L41 33 L46 28 L41 33 L46 38",
    ),
    listOf(
        "M9 45 L9 18 Q9 11 16 11 L46 11 Q53 11 53 18 L53 36",
        "M9 45 Q9 51 16 51 L36 51",
        "M16 21 Q29 20 44 21",
        "M16 32 L32 32 C37 32 37 40 32 40 L16 40 C11 40 11 32 16 32 Z",
        "M47 34 Q47 43 39 45 Q47 46 47 55 Q48 46 56 45 Q48 43 47 34",
    ),
    listOf("M24 15 C24 3 40 3 40 15 L40 30 C40 43 24 43 24 30 Z", "M16 27 C15 54 49 54 48 27",
        "M32 47 L32 56 L21 56 L43 56", "M8 18 L8 29", "M55 15 L55 25", "M29 21 L35 21"),
    listOf("M8 17 L55 17", "M8 32 L55 32", "M8 47 L55 47", "M17 13 C25 6 32 24 19 22 Q13 21 17 13",
        "M41 27 C54 25 52 42 41 37 Q36 32 41 27", "M23 43 C34 36 39 55 25 53 Q19 49 23 43"),
    listOf("M10 18 L32 6 L54 18 L54 44 L32 57 L10 44 Z", "M10 18 L32 31 L54 18",
        "M32 31 L32 57", "M22 12 L44 25 L44 35"),
    listOf("M28 8 C0 7 2 48 28 47 C55 47 53 7 28 8", "M42 42 L55 56 L58 53 L45 39",
        "M16 26 Q18 16 26 16", "M28 30 L28 22 L37 19 L37 25 L28 27 L28 33 Q20 39 20 33 Q21 29 28 30"),
    listOf("M7 15 L19 15 L19 51 L7 51 Z", "M22 10 L34 10 L34 51 L22 51 Z",
        "M37 18 L46 14 L57 48 L47 51 Z", "M10 24 L16 24", "M25 42 L31 42", "M41 23 L47 21"),
    listOf("M6 21 Q31 -1 58 21", "M13 30 Q31 13 51 30", "M21 39 Q31 28 43 39",
        "M29 48 Q32 43 36 48 Q37 55 31 54 Q26 53 29 48"),
    listOf("M23 52 L10 38 Q7 31 14 31 L23 37 L23 14 C23 7 31 6 31 14 L32 31 Q35 18 40 28 Q44 22 48 30 Q52 26 54 34 L51 48 L47 56 L25 56 Z",
        "M11 18 Q8 6 19 4", "M36 4 Q45 8 43 17", "M8 24 L15 22"),
    listOf("M12 22 C22 -1 58 4 55 35 C52 58 21 62 12 41", "M10 9 L11 24 L26 23", "M23 32 L30 40 L44 24"),
    listOf("M13 6 L40 6 L52 19 L52 55 L12 56 Z", "M39 6 L39 20 L52 20",
        "M21 28 L43 28", "M21 36 L43 36", "M21 44 L34 44"),
    // Tempo: fast-forward with a pitch note.
    listOf("M7 18 L24 32 L7 46 Z", "M24 18 L41 32 L24 46 Z",
        "M54 42 L54 13 Q55 18 60 22", "M54 42 C48 37 36 45 43 50 Q52 54 54 42"),
    // Storage: stacked disks with an activity light.
    listOf("M10 16 C10 4 54 4 54 16 C54 28 10 28 10 16",
        "M10 16 L10 47 C10 59 54 59 54 47 L54 16", "M10 31 C10 43 54 43 54 31",
        "M44 46 C40 42 37 50 43 49 Q46 49 44 46"),
)

private fun points(data: String, seed: Int): FloatArray {
    val measure = PathMeasure(PathParser.createPathFromPathData(data), false)
    val random = Random(seed)
    val wobble = FloatArray(20) { random.nextFloat() - .5f }
    val point = FloatArray(2)
    val result = FloatArray(144)
    for (i in 0..71) {
        measure.getPosTan(measure.length * i / 71, point, null)
        val section = i / 8 * 2
        val mix = (i % 8) / 8f
        for (axis in 0..1) {
            val p = section + axis
            val drift = wobble[p] * (1f - mix) + wobble[p + 2] * mix
            result[i * 2 + axis] = point[axis] + drift * 1.5f + (random.nextFloat() - .5f) * .48f
        }
    }
    return result
}

private val drawings by lazy {
    sketches.mapIndexed { icon, shape ->
        List(4) { frame -> shape.mapIndexed { i, data -> points(data, icon * 100 + frame * 10 + i) } }
    }
}

@Composable
internal fun rememberPencilFrame(): IntState {
    val owner = LocalLifecycleOwner.current
    val frame = remember { mutableIntStateOf(0) }
    LaunchedEffect(owner) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                delay(145)
                frame.intValue = (frame.intValue + 1) % 4
            }
        }
    }
    return frame
}

@Composable
internal fun ListeningSketch(modifier: Modifier, pencil: IntState, subject: Sketch) {
    val frames = drawings
    val path = remember { Path() }
    val stroke = remember(subject) { Stroke(if (subject == Sketch.Rocket) 1.85f else 2.65f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    val ink = Qs.colors.label
    val accent = Qs.colors.controlTint
    Canvas(modifier) {
        val frame = (pencil.intValue + subject.ordinal) % 4
        val strokes = frames[subject.ordinal][frame]
        scale(size.width / 64f, pivot = Offset.Zero) {
            for (i in strokes.indices) {
                val points = strokes[i]
                path.reset()
                path.moveTo(points[0], points[1])
                for (k in 2 until points.size step 2) path.lineTo(points[k], points[k + 1])
                drawPath(path, if (i == strokes.lastIndex) accent else ink, style = stroke)
            }
        }
    }
}
