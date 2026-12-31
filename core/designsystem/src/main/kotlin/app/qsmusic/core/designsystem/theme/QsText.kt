package app.qsmusic.core.designsystem.theme

import android.graphics.Typeface
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import app.qsmusic.core.model.DisplayOptions
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val LocalDisplay = staticCompositionLocalOf { DisplayOptions() }
val LocalPage = staticCompositionLocalOf { "home" }
val LocalFontScope = compositionLocalOf { "global" }
private val LocalFaces = staticCompositionLocalOf<Map<String, FontFamily>> { emptyMap() }

@Composable
fun DisplayProvider(options: DisplayOptions, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val window = rememberUiWindow(options.uiDensity, options.size, options.scale)
    val effective = remember(density, window.density, options.size) {
        AppDensity(density, window.density, options.size / 100f)
    }
    val platform = androidx.compose.ui.platform.LocalViewConfiguration.current
    val touch = remember(platform, effective) {
        val minSize = platform.minimumTouchTargetSize
        val factor = (density.density / effective.density).coerceAtLeast(1f)
        object : androidx.compose.ui.platform.ViewConfiguration by platform {
            override val minimumTouchTargetSize = DpSize(minSize.width * factor, minSize.height * factor)
        }
    }
    val files = LocalContext.current.filesDir
    val faces by produceState<Map<String, FontFamily>>(emptyMap(), options.fonts) {
        value = withContext(Dispatchers.IO) {
            options.fonts.values.flatMap { listOf(it.chinese, it.latin) }.distinct().mapNotNull { key ->
                val family = when (key) {
                    "" -> null
                    "system" -> FontFamily.Default
                    "sans" -> FontFamily.SansSerif
                    "serif" -> FontFamily.Serif
                    "mono" -> FontFamily.Monospace
                    "script" -> FontFamily.Cursive
                    else -> if (key.matches(Regex("[a-zA-Z0-9_-]{1,60}"))) runCatching {
                        FontFamily(Typeface.createFromFile(File(files, "fonts/" + key)))
                    }.getOrNull() else null
                }
                family?.let { key to it }
            }.toMap()
        }
    }
    val navText = remember(faces, options.fonts, options.weight) {
        val pair = options.fontFor("global")
        return@remember { label: String, weight: FontWeight ->
            val styled = styledText(label, faces[pair.chinese], faces[pair.latin])
            if (options.weight == 0) styled else buildAnnotatedString {
                append(styled)
                addStyle(SpanStyle(fontWeight = FontWeight((weight.weight + options.weight).coerceIn(1, 1000))), 0, length)
            }
        }
    }
    CompositionLocalProvider(
        io.github.neoruaa.glasmio.ui.LocalNavigationText provides navText,
        LocalDisplay provides options,
        LocalFaces provides faces,
        LocalUiWindow provides window,
        androidx.compose.ui.platform.LocalViewConfiguration provides touch,
        LocalDensity provides effective,
        content = content,
    )
}

private fun eastern(code: Int) = code in 0x2E80..0x9FFF || code in 0xF900..0xFAFF ||
    code in 0xFF01..0xFFEF || code in 0x20000..0x323AF

/** Resolved faces for native text drawing. Follows the same scoped font pair and weight as QsText. */
data class ResolvedTextFaces(val east: Typeface, val west: Typeface) {
    fun faceAt(codePoint: Int): Typeface = if (eastern(codePoint)) east else west
}

@Composable
fun rememberTextFaces(weight: FontWeight, scope: String = LocalFontScope.current): ResolvedTextFaces {
    val options = LocalDisplay.current
    val fonts = options.fontFor(scope)
    val faces = LocalFaces.current
    val resolver = androidx.compose.ui.platform.LocalFontFamilyResolver.current
    val adjusted = FontWeight((weight.weight + options.weight).coerceIn(1, 1000))
    val chinese = faces[fonts.chinese]
    val latin = faces[fonts.latin]
    val east = remember(resolver, chinese, adjusted) { resolver.resolve(chinese, adjusted) }
    val west = remember(resolver, latin, adjusted) { resolver.resolve(latin, adjusted) }
    return remember(east.value, west.value) {
        ResolvedTextFaces(east.value as Typeface, west.value as Typeface)
    }
}

@Composable
fun QsText(
    text: CharSequence,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
    inlineContent: Map<String, androidx.compose.foundation.text.InlineTextContent> = emptyMap(),
    pageTitle: Boolean = false,
    scope: String = LocalFontScope.current,
) {
    val options = LocalDisplay.current
    val fonts = options.fontFor(if (pageTitle) "title/" + LocalPage.current else scope)
    val families = LocalFaces.current
    val east = families[fonts.chinese]
    val west = families[fonts.latin]
    val weight = if (options.weight == 0) fontWeight else
        FontWeight(((fontWeight ?: style.fontWeight ?: FontWeight.Normal).weight + options.weight).coerceIn(1, 1000))
    val value = remember(text, east, west) {
        if (east == null && west == null) text else styledText(text, east, west)
    }
    if (value is AnnotatedString) {
        androidx.compose.material3.Text(value, modifier, color = color, fontSize = fontSize, fontStyle = fontStyle,
            fontWeight = weight, fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration,
            textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap,
            maxLines = maxLines, minLines = minLines,
            inlineContent = inlineContent, onTextLayout = onTextLayout ?: {}, style = style)
    } else {
        androidx.compose.material3.Text(value.toString(), modifier, color = color, fontSize = fontSize, fontStyle = fontStyle,
            fontWeight = weight, fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration,
            textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap,
            maxLines = maxLines, minLines = minLines,
            onTextLayout = onTextLayout, style = style)
    }
}

private fun styledText(text: CharSequence, east: FontFamily?, west: FontFamily?): AnnotatedString =
    buildAnnotatedString {
        if (text is AnnotatedString) append(text) else append(text.toString())
        var from = 0
        while (from < text.length) {
            val chinese = eastern(Character.codePointAt(text, from))
            var end = from
            do {
                end += Character.charCount(Character.codePointAt(text, end))
            } while (end < text.length && eastern(Character.codePointAt(text, end)) == chinese)
            val face = if (chinese) east else west
            if (face != null) addStyle(SpanStyle(fontFamily = face), from, end)
            from = end
        }
    }

@Composable
fun inputFonts(): androidx.compose.ui.text.input.VisualTransformation {
    val options = LocalDisplay.current
    val pair = options.fontFor("global")
    val faces = LocalFaces.current
    val east = faces[pair.chinese]
    val west = faces[pair.latin]
    val weight = options.weight
    return remember(east, west, weight) {
        if (east == null && west == null && weight == 0) androidx.compose.ui.text.input.VisualTransformation.None
        else androidx.compose.ui.text.input.VisualTransformation { text ->
            val result = styledText(text, east, west)
            val styled = if (weight == 0) result else buildAnnotatedString {
                append(result)
                addStyle(SpanStyle(fontWeight = FontWeight(400 + weight)), 0, length)
            }
            androidx.compose.ui.text.input.TransformedText(styled, androidx.compose.ui.text.input.OffsetMapping.Identity)
        }
    }
}
