package app.qsmusic.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.designsystem.theme.inputFonts
import app.qsmusic.core.designsystem.theme.qsColorsForSurface
import app.qsmusic.core.model.UiText

enum class ExpandableSearchTrailingAction {
    Clear,
    Collapse,
}

fun resolveExpandableSearchTrailingAction(query: String): ExpandableSearchTrailingAction =
    if (query.isNotEmpty()) ExpandableSearchTrailingAction.Clear else ExpandableSearchTrailingAction.Collapse

@Composable
fun QsSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onDarkSurface: Boolean? = null,
    containerColor: Color? = null,
    focusRequester: FocusRequester = remember { FocusRequester() },
    canFocus: Boolean = true,
    refocusOnClear: Boolean = true,
    onClear: () -> Unit = { onValueChange("") },
    onSearch: () -> Unit = {},
) {
    val palette = when (onDarkSurface) {
        true -> qsColorsForSurface(isDark = true)
        false -> qsColorsForSurface(isDark = false)
        null -> Qs.colors
    }
    val darkSurface = onDarkSurface ?: palette.isDark
    val bg = containerColor ?: palette.surfaceAlt
    val textColor = palette.label
    val hintColor = palette.secondaryLabel
    val textStyle = if (compact) {
        MaterialTheme.typography.bodyMedium
    } else {
        MaterialTheme.typography.bodyLarge
    }
    val shape = RoundedCornerShape(16.dp)
    val clearLabel = UiText.Clear()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(bg)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = canFocus,
            ) {
                runCatching { focusRequester.requestFocus() }
            }
            .padding(start = 12.dp, end = if (value.isNotEmpty()) 0.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_search),
            contentDescription = null,
            tint = hintColor,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = hintColor,
                    style = textStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                visualTransformation = inputFonts(),
                textStyle = textStyle.copy(color = textColor),
                cursorBrush = SolidColor(palette.action),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusProperties { this.canFocus = canFocus }
                    .focusRequester(focusRequester),
            )
        }
        if (value.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .qsFocusRing(CircleShape, onDark = darkSurface)
                    .focusProperties { this.canFocus = canFocus }
                    .clickable(enabled = canFocus, role = Role.Button) {
                        onClear()
                        if (refocusOnClear) {
                            runCatching { focusRequester.requestFocus() }
                        }
                    }
                    .semantics { contentDescription = clearLabel },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = null,
                    tint = hintColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
