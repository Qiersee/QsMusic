package app.qsmusic.core.designsystem.component

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.kyant.backdrop.Backdrop
import kotlin.math.ceil

/** Keep the source separate from the control. Only its padded footprint is rasterized. */
@Composable
fun rememberFrostedBackdrop(source: Backdrop, liquid: Boolean = false): Backdrop {
    if (Build.VERSION.SDK_INT >= 31) return source
    val sample = rememberGraphicsLayer()
    val horizontal = rememberGraphicsLayer()
    val vertical = rememberGraphicsLayer()
    return remember(source, liquid, sample, horizontal, vertical) {
        FrostedBackdrop(source, liquid, sample, horizontal, vertical)
    }
}

private class FrostedBackdrop(
    val source: Backdrop,
    val liquid: Boolean,
    val sample: GraphicsLayer,
    val horizontal: GraphicsLayer,
    val vertical: GraphicsLayer,
) : Backdrop {
    override val isCoordinatesDependent = true

    init {
        // Accumulate equal weights only inside isolated, low-resolution layers.
        for (layer in listOf(sample, horizontal)) {
            layer.compositingStrategy = CompositingStrategy.Offscreen
            layer.blendMode = BlendMode.Plus
            layer.alpha = 0.2f
        }
        vertical.compositingStrategy = CompositingStrategy.Offscreen
    }

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        if (size.isEmpty() || coordinates?.isAttached != true || !drawContext.canvas.nativeCanvas.isHardwareAccelerated) return
        val step = (density.density * if (liquid) 3.2f else 5f).coerceAtLeast(4f)
        val width = ceil(size.width / step).toInt()
        val height = ceil(size.height / step).toInt()
        // Two extra texels on each side keep the kernel away from transparent edges.
        sample.record(IntSize(width + 4, height + 4)) {
            translate(2f, 2f) {
                scale(1f / step, 1f / step, Offset.Zero) {
                    with(source) { drawBackdrop(density, coordinates, layerBlock) }
                }
            }
        }
        horizontal.record(IntSize(width, height + 4)) {
            repeat(5) { i -> translate(-i.toFloat(), 0f) { drawLayer(sample) } }
        }
        vertical.record(IntSize(width, height)) {
            repeat(5) { i -> translate(0f, -i.toFloat()) { drawLayer(horizontal) } }
        }
        clipRect { scale(step, step, Offset.Zero) { drawLayer(vertical) } }
    }
}

internal fun DrawScope.drawFrostedTint(base: Color, liquid: Boolean = false, level: Int = 1) {
    val dark = base.red + base.green + base.blue < 1.5f
    drawRect(base.copy(alpha = if (liquid) 0.57f else 0.73f).glassTone(level))
    drawRect(Brush.verticalGradient(
        0f to Color.White.copy(alpha = if (dark) 0.14f else 0.42f),
        0.42f to Color.White.copy(alpha = if (dark) 0.035f else 0.06f),
        1f to Color.Black.copy(alpha = if (dark) 0.12f else 0.035f),
    ))
}
