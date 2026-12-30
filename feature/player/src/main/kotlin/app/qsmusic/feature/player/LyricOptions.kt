package app.qsmusic.feature.player

import app.qsmusic.core.data.lyrics.convertedScript
import app.qsmusic.core.designsystem.component.liquidGlass
import app.qsmusic.core.designsystem.theme.LocalQsColors
import app.qsmusic.core.designsystem.theme.qsColorsForSurface
import com.kyant.backdrop.Backdrop
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import app.qsmusic.core.data.alignment.supportsKanaReadings
import app.qsmusic.core.designsystem.component.liquid.InteractiveHighlight
import kotlin.math.abs
import kotlin.math.tanh
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import app.qsmusic.core.designsystem.R as Icons
import app.qsmusic.core.designsystem.component.MenuItemRole
import app.qsmusic.core.designsystem.component.MorphAnchor
import app.qsmusic.core.designsystem.component.MorphMenuItem
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.UiText

// Apply the lyric multiplier after the system's accessible font conversion. Passing it
// as the Android font scale instead can leave a 29 sp lyric unchanged at 135%.
internal data class LyricDensity(private val base: Density, private val multiplier: Float) : Density {
    override val density = base.density
    override val fontScale = base.fontScale * multiplier
    override fun TextUnit.toDp(): Dp = with(base) { this@toDp.toDp() } * multiplier
    override fun Dp.toSp(): TextUnit = with(base) { (this@toSp / multiplier).toSp() }
}

internal fun Lyrics?.kanaAvailable(installed: Boolean): Boolean =
    installed && this?.supportsKanaReadings() == true

internal fun Lyrics.hasTranslation() = lines.any { !it.translation.isNullOrBlank() }

@Composable
internal fun rememberLyricScript(source: Lyrics?, script: String?, onError: () -> Unit): Lyrics? {
    var result by remember(source) { mutableStateOf<Lyrics?>(null) }
    LaunchedEffect(source, script) {
        if (source == null || script == null) {
            result = null
            return@LaunchedEffect
        }
        result = source.convertedScript(script)
        if (result == null) onError()
    }
    return if (script == null) source else result ?: source
}

@Composable
internal fun LyricOptionsButton(
    modifier: Modifier, backdrop: Backdrop, anchor: MorphAnchor, enabled: Boolean, hasLyrics: Boolean,
    script: String?, converting: Boolean, hasTranslation: Boolean, showTranslation: Boolean,
    motion: Boolean, kanaChecked: Boolean?, toggleKana: () -> Unit,
    openVocals: () -> Unit, toggleScript: () -> Unit, toggleTranslation: () -> Unit,
) {
    val title = stringResource(R.string.lyric_options)
    val convert = stringResource(R.string.lyric_convert)
    val translation = stringResource(R.string.lyric_translation)
    val hint = stringResource(R.string.lyric_language_hint).takeIf { converting && script == null }
    val kana = androidx.compose.ui.res.stringArrayResource(app.qsmusic.core.data.R.array.lyric_extras)[0]
    val scope = rememberCoroutineScope()
    val press = remember(scope) { InteractiveHighlight(scope) }
    val gesture = if (enabled && motion) press.gestureModifier else Modifier
    Box(modifier.size(48.dp).then(gesture).clickable(
        interactionSource = null, indication = null,
        enabled = enabled, onClickLabel = title, role = Role.Button,
    ) {
        anchor.open(buildList {
            add(MorphMenuItem(UiText.VocalSeparation(), Icons.drawable.ic_vocal_sing, onClick = openVocals))
            if (hasLyrics) {
                add(MorphMenuItem(convert, Icons.drawable.ic_lyrics, checked = converting,
                    role = MenuItemRole.Toggle, value = hint, onClick = toggleScript))
            }
            if (kanaChecked != null) {
                add(MorphMenuItem(kana, R.drawable.ic_lyric_kana, checked = kanaChecked,
                    role = MenuItemRole.Toggle, onClick = toggleKana))
            }
            if (hasTranslation) {
                add(MorphMenuItem(translation, R.drawable.ic_lyric_options, checked = showTranslation,
                    role = MenuItemRole.Toggle, onClick = toggleTranslation))
            }
        }, width = 248.dp, bare = true) {
            Icon(painterResource(R.drawable.ic_lyric_options), null, Modifier.size(19.dp), tint = Color.White)
        }
    }, contentAlignment = Alignment.Center) {
        val glass = qsColorsForSurface(isDark = true).copy(glassTint = Color(0x5293939B))
        CompositionLocalProvider(LocalQsColors provides glass) {
            Box(Modifier.size(32.dp).then(anchor.modifier).graphicsLayer {
                if (motion) {
                    val x = tanh(press.offset.x / size.width)
                    val y = tanh(press.offset.y / size.height)
                    translationX = x * 6.dp.toPx()
                    translationY = y * 6.dp.toPx()
                    val scale = 1f + press.pressProgress * .10f
                    scaleX = scale + .14f * abs(x) - .045f * abs(y)
                    scaleY = scale + .14f * abs(y) - .045f * abs(x)
                }
            }.liquidGlass(backdrop, liquid = true),
                contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_lyric_options), title, Modifier.size(19.dp), tint = Color.White)
            }
        }
    }
}
