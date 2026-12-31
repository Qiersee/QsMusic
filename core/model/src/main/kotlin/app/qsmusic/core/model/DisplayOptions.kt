package app.qsmusic.core.model

import kotlinx.serialization.Serializable

@Serializable
data class FontPair(val chinese: String = "", val latin: String = "")

@Serializable
data class DisplayOptions(
    val fonts: Map<String, FontPair> = emptyMap(),
    val size: Int = 100,
    val scale: Int = 100,
    val weight: Int = 0,
    val intensity: Int = 2,
    val zoom: Int = 100,
    val light: Int = 100,
    val response: Int = 100,
    val speed: Int = 100,
    val drift: Int = 100,
    val breathing: Int = 100,
    val reverse: Boolean = false,
    val tilt: Int = 0,
    val start: Int = 30,
    val curve: Int = 100,
    val densityMode: UiDensityMode? = null,
) {
    // Use the stored scale only in custom mode. Older archives infer a preset.
    val uiDensity: UiDensityMode get() = densityMode ?: when {
        scale < 100 -> UiDensityMode.Compact
        scale > 100 -> UiDensityMode.Relaxed
        else -> UiDensityMode.Standard
    }

    fun normalized() = copy(
        size = size.coerceIn(80, 140), scale = scale.coerceIn(85, 120), weight = weight.coerceIn(-300, 300),
        intensity = intensity.coerceIn(0, 4), zoom = zoom.coerceIn(0, 200), light = light.coerceIn(0, 200),
        response = response.coerceIn(25, 200), speed = speed.coerceIn(0, 200),
        drift = drift.coerceIn(0, 150), breathing = breathing.coerceIn(0, 200),
        tilt = tilt.coerceIn(-12, 12), start = start.coerceIn(0, 90), curve = curve.coerceIn(25, 300),
    )

    fun fontFor(scope: String): FontPair {
        val defaults = fonts["global"] ?: FontPair()
        val base = if (scope.startsWith("title/")) fontFor("titles") else defaults
        val overrides = fonts[scope] ?: return base
        return FontPair(overrides.chinese.ifEmpty { base.chinese }, overrides.latin.ifEmpty { base.latin })
    }

    // Every row opens away from the same edge, even with alternating vocalists.
    val lyricPivot: Float get() = if (tilt < 0) 1f else 0f

    fun angle(position: Float): Float {
        val fraction = ((position * 100f - start) / (100 - start).coerceAtLeast(1)).coerceIn(0f, 1f)
        return tilt * Math.pow(fraction.toDouble(), curve / 100.0).toFloat()
    }

    val gain get() = when (intensity) { 0 -> 0f; 1 -> .5f; 3 -> 1.6f; 4 -> 2.4f; else -> 1f }
}
