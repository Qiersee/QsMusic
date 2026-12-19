package app.qsmusic.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import app.qsmusic.core.designsystem.R as Icons
import app.qsmusic.core.designsystem.component.*
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText
import kotlinx.coroutines.launch

internal class DirectoryRow(val terms: String, val draw: @Composable () -> Unit)
internal class DirectorySection(val title: String, val rows: List<DirectoryRow>)

@Composable
internal fun SettingsDirectory(
    padding: PaddingValues, back: () -> Unit, sections: List<DirectorySection>,
    extra: @Composable (String) -> Unit = {},
    extraTerms: String = "",
) {
    var search by rememberSaveable { mutableStateOf("") }
    val query = search.trim()
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val main = rememberScrollState()
    val results = rememberScrollState()
    val scroll = if (query.isEmpty()) main else results
    val accountTitle = UiText.Accounts()
    var accountsY by remember { mutableIntStateOf(0) }
    fun clear() { search = ""; focus.clearFocus() }
    BackHandler(search.isNotEmpty()) { clear() }
    OnScrollToTop { scroll.animateScrollTo(0) }
    LaunchedEffect(query) { results.scrollTo(0) }
    GlassPage({ if (search.isNotEmpty()) clear() else back() }, padding, title = UiText.Settings(),
        background = Qs.colors.groupedBackground, actions = { backdrop ->
            if (search.isEmpty()) GlassIconButton(backdrop, Icons.drawable.ic_person, accountTitle, {
                focus.clearFocus()
                scope.launch { main.animateScrollTo(accountsY) }
            }) else GlassIconButton(backdrop, Icons.drawable.ic_close, UiText.Clear(), { clear() })
        }) { inner ->
        val keyboard = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
        Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 620.dp).fillMaxSize().verticalScroll(scroll)
                .padding(horizontal = 16.dp)
                .padding(top = inner.calculateTopPadding(),
                    bottom = if (keyboard) 16.dp else inner.calculateBottomPadding() +
                        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
                BasicTextField(search, { search = it }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                        .background(Qs.colors.label.copy(.065f), RoundedCornerShape(16.dp)),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Qs.colors.label),
                    visualTransformation = app.qsmusic.core.designsystem.theme.inputFonts(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    cursorBrush = SolidColor(Qs.colors.accent),
                    decorationBox = { field ->
                        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(painterResource(Icons.drawable.ic_search), null, Modifier.size(19.dp), tint = Qs.colors.secondaryLabel)
                            Box(Modifier.weight(1f)) {
                                if (search.isEmpty()) Text(UiText.Search(), color = Qs.colors.secondaryLabel, fontSize = 16.sp)
                                field()
                            }
                        }
                    })
                var found = false
                sections.forEach { section ->
                    val rows = if (section.title.contains(query, true)) section.rows
                        else section.rows.filter { it.terms.contains(query, true) }
                    if (rows.isNotEmpty()) key(section.title) {
                        found = true
                        Column(if (section.title == accountTitle && query.isEmpty())
                            Modifier.onPlaced { accountsY = it.positionInParent().y.toInt() } else Modifier) {
                            Text(section.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Qs.colors.label,
                                modifier = Modifier.padding(start = 5.dp, top = 20.dp, bottom = 8.dp))
                            SettingsGroup {
                                rows.forEachIndexed { i, row -> key(row.terms) {
                                    if (i > 0) SettingsDivider()
                                    row.draw()
                                } }
                            }
                        }
                    }
                }
                if (extraTerms.isNotEmpty() && extraTerms.contains(query, true)) {
                    found = true
                    Spacer(Modifier.height(20.dp))
                    extra(query)
                }
                if (!found) Box(Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) {
                    Text(UiText.NoResults(), color = Qs.colors.secondaryLabel)
                }
            }
            if (!keyboard) SettingsBottomFade(Modifier.align(Alignment.BottomCenter), inner.calculateBottomPadding())
        }
    }
}

@Composable
internal fun SettingsBottomFade(modifier: Modifier, reserved: Dp) {
    val color = Qs.colors.groupedBackground
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(modifier.fillMaxWidth().height((reserved - 22.dp).coerceAtLeast(0.dp) + nav)
        .background(androidx.compose.ui.graphics.Brush.verticalGradient(
            0f to color.copy(alpha = 0f), .32f to color.copy(alpha = .63f), 1f to color)))
}
