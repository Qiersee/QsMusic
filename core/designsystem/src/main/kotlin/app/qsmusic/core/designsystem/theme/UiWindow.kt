package app.qsmusic.core.designsystem.theme

import android.os.Build
import android.util.DisplayMetrics
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import app.qsmusic.core.model.DisplayWindow
import app.qsmusic.core.model.UiDensityMode
import app.qsmusic.core.model.UiWindow

val LocalUiWindow = staticCompositionLocalOf<UiWindow> { error("DisplayProvider is required") }

@Composable
@Suppress("DEPRECATION")
internal fun rememberUiWindow(mode: UiDensityMode, fontPercent: Int, scale: Int): UiWindow {
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val size = LocalWindowInfo.current.containerSize
    val system = LocalDensity.current
    val activity = LocalActivity.current
    val raw = remember(view, activity, configuration, size, system) {
        val manager = activity?.windowManager
        val display = view.display
        val physical = display?.mode
        val metrics = DisplayMetrics().apply { display?.getRealMetrics(this) }
        val bounds = if (Build.VERSION.SDK_INT >= 30) manager?.maximumWindowMetrics?.bounds else null
        val stable = if (display != null && display.displayId != android.view.Display.DEFAULT_DISPLAY)
            metrics.densityDpi else DisplayMetrics.DENSITY_DEVICE_STABLE
        DisplayWindow(
            size.width, size.height, bounds?.width() ?: metrics.widthPixels, bounds?.height() ?: metrics.heightPixels,
            system.density, configuration.densityDpi, stable, system.fontScale,
            physical?.physicalWidth ?: metrics.widthPixels, physical?.physicalHeight ?: metrics.heightPixels,
        )
    }
    return remember(raw, mode, fontPercent, scale) { raw.resolve(mode, fontPercent, scale) }
}

// Preserve Android's accessible (including nonlinear) font conversion before
// applying the app font slider. LyricDensity applies its own multiplier last.
internal data class AppDensity(
    private val system: Density,
    override val density: Float,
    private val text: Float,
) : Density {
    override val fontScale = system.fontScale * text
    override fun TextUnit.toDp(): Dp = with(system) { this@toDp.toDp() } * text
    override fun Dp.toSp(): TextUnit = with(system) { (this@toSp / text).toSp() }
}
