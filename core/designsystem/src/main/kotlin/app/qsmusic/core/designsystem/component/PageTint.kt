package app.qsmusic.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.Color

object PageTint {
    private class Entry(val color: Color)
    private val stack = mutableStateListOf<Entry>()

    val current: Color? get() = stack.lastOrNull()?.color

    @Composable
    fun Register(color: Color) {
        DisposableEffect(color) {
            val entry = Entry(color)
            stack.add(entry)
            onDispose { stack.remove(entry) }
        }
    }
}
