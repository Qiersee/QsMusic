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

internal enum class Sketch { Notice, Lyrics, Radio, Download, Performance, Repairs, Rocket, Navigation }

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
    val accent = Qs.colors.accent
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
