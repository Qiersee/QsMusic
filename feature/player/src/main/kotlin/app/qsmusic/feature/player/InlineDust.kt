package app.qsmusic.feature.player

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import kotlin.math.sin

internal const val InlineExitMs = 900

// The last 24% is reserved for the rightmost particles to drift clear.
internal fun inlineSweep(t: Float): Float = (t / .76f).coerceIn(0f, 1f)

internal fun Modifier.lyricDust(layout: TextLayoutResult?, progress: () -> Float): Modifier {
    if (layout == null || layout.lineCount == 0) return this
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
        val left = (0 until layout.lineCount).minOf { layout.getLineLeft(it) }
        val right = (0 until layout.lineCount).maxOf { layout.getLineRight(it) }
        val feather = 19.dp.toPx()
        val span = right - left + 2 * feather
        val text = layout.layoutInput.text.text
        val points = buildList {
            for (row in 0 until layout.lineCount) {
                val end = layout.getLineEnd(row, visibleEnd = true)
                for (i in layout.getLineStart(row) until end) {
                    if (text[i].isWhitespace() || text[i].isLowSurrogate()) continue
                    val box = layout.getBoundingBox(i)
                    if (box.isEmpty) continue
                    repeat(3) { k ->
                        val x = box.left + box.width * (.18f + .32f * k)
                        val y = box.center.y + box.height * (((i * 7 + k * 5) % 11) - 5) * .05f
                        add(Offset(x, y))
                    }
                    if (size >= 180) break
                }
            }
        }
        onDrawWithContent {
            val t = progress()
            if (t >= 1f) return@onDrawWithContent
            val x = left - feather + inlineSweep(t) * span
            drawContent()
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White),
                x - feather, x + feather), blendMode = BlendMode.DstIn)
            // A luminous moving edge and a soft halo, without blurring the unsung side.
            drawText(layout, brush = Brush.horizontalGradient(
                listOf(Color.Transparent, Color.White, Color.Transparent), x - feather, x + feather),
                shadow = Shadow(Color.White.copy(alpha = .95f), Offset.Zero, 5.dp.toPx()))
            points.forEachIndexed { i, point ->
                val age = (t - .76f * (point.x - left + feather) / span) / .24f
                if (age <= 0f || age >= 1f) return@forEachIndexed
                val fade = sin(age * Math.PI).toFloat()
                val center = point + Offset(
                    age * (3 + i * 13 % 15).dp.toPx(),
                    -age * (6 + i * 7 % 16).dp.toPx() + fade * (i % 7 - 3).dp.toPx(),
                )
                val r = (.48f + .16f * (i % 4)).dp.toPx() * (1f - .55f * age)
                drawCircle(Color.White, r * 2.4f, center, alpha = fade * .15f)
                drawCircle(Color.White, r, center, alpha = fade * .9f)
            }
        }
    }
}
