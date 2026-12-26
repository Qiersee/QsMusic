package app.qsmusic.core.designsystem.component

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback

// Leave hardware, intensity and the user's touch feedback preference to Android.
fun HapticFeedback.qsTap() = performHapticFeedback(HapticFeedbackType.ContextClick)
fun HapticFeedback.qsCommit() = performHapticFeedback(HapticFeedbackType.Confirm)
fun HapticFeedback.qsTick() = performHapticFeedback(HapticFeedbackType.SegmentTick)

internal val LocalReducedMotion = staticCompositionLocalOf<Boolean?> { null }

/** One observer for the phone window. No settings reads in drag/draw callbacks. */
@Composable
fun PhoneFeedback(content: @Composable () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val system = LocalHapticFeedback.current
    val scale = Settings.Global.ANIMATOR_DURATION_SCALE
    @Suppress("DEPRECATION")
    val touch = Settings.System.HAPTIC_FEEDBACK_ENABLED
    fun reduced() = Settings.Global.getFloat(resolver, scale, 1f) == 0f
    fun haptics() = Settings.System.getInt(resolver, touch, 1) != 0
    var quiet by remember(resolver) { mutableStateOf(reduced()) }
    val enabled = remember(resolver) { mutableStateOf(haptics()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                quiet = reduced()
                enabled.value = haptics()
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(scale), false, observer)
        resolver.registerContentObserver(Settings.System.getUriFor(touch), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    val feedback = remember(system, enabled) {
        object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                if (enabled.value) system.performHapticFeedback(hapticFeedbackType)
            }
        }
    }
    CompositionLocalProvider(LocalReducedMotion provides quiet, LocalHapticFeedback provides feedback, content = content)
}
