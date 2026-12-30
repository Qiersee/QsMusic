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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.res.stringResource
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

internal class DirectoryRow(
    val terms: String,
    val pageTitle: String? = null,
    val pageIcon: Int? = null,
    val open: (() -> Unit)? = null,
    val draw: @Composable () -> Unit)
internal class DirectorySection(val title: String, val rows: List<DirectoryRow>)

@Composable
internal fun SettingsDirectory(
    padding: PaddingValues, back: () -> Unit, sections: List<DirectorySection>,
    onLocate: (SearchPage, String, Int) -> Unit,
    extra: @Composable (String) -> Unit = {},
    extraTerms: String = "",
    openAccounts: Boolean = false,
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
    var jumpPending by rememberSaveable { mutableStateOf(openAccounts) }
    LaunchedEffect(accountsY, jumpPending) {
        if (jumpPending && accountsY > 0) {
            main.scrollTo(accountsY)
            jumpPending = false
        }
    }
    fun clear() { search = ""; focus.clearFocus() }
    BackHandler(search.isNotEmpty()) { clear() }
    OnScrollToTop { scroll.animateScrollTo(0) }
    var previous by rememberSaveable { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (previous != query) {
            results.scrollTo(0)
            previous = query
        }
    }
    val words = remember(query) { searchTokens(query) }
    val options = if (query.isNotEmpty()) settingsIndex() else emptyList()
    val matches = remember(options, words) { searchOptions(options, words) }
    GlassPage({ if (search.isNotEmpty()) clear() else back() }, padding, title = UiText.Settings(),
        background = Qs.colors.groupedBackground, actions = { backdrop ->
            if (search.isEmpty()) GlassIconButton(backdrop, Icons.drawable.ic_person, accountTitle, {
                focus.clearFocus()
                scope.launch { main.animateScrollTo(accountsY) }
            })
        }) { inner ->
        val keyboard = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
        Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 620.dp).fillMaxSize().verticalScroll(scroll)
                .padding(horizontal = 16.dp)
                .padding(top = inner.calculateTopPadding(),
                    bottom = if (keyboard) 16.dp else inner.calculateBottomPadding() +
                        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
                QsSearchField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = UiText.Search(),
                    containerColor = Qs.colors.surface,
                    refocusOnClear = true,
                    onClear = { search = "" },
                    onSearch = { focus.clearFocus() },
                    modifier = Modifier.padding(top = 12.dp),
                )
                var found = matches.isNotEmpty()
                if (found) {
                    SearchHeading(stringResource(R.string.search_options))
                    SettingsGroup {
                        matches.forEachIndexed { index, hit ->
                            key(hit.option.key) {
                                if (index != 0) SettingsDivider()
                                OptionResult(hit, words) {
                                    focus.clearFocus()
                                    onLocate(hit.path.page, hit.option.key, hit.path.tab)
                                }
                            }
                        }
                    }
                }
                var directoryShown = false
                sections.forEach { section ->
                    val rows = if (query.isEmpty() || section.title.contains(query, true)) section.rows
                        else section.rows.filter { row -> words.all { row.terms.contains(it, true) } }
                    if (rows.isNotEmpty()) key(section.title) {
                        found = true
                        Column(if (section.title == accountTitle && query.isEmpty())
                            Modifier.onPlaced { accountsY = it.positionInParent().y.toInt() } else Modifier) {
                            if (query.isEmpty()) SearchHeading(section.title)
                            else if (!directoryShown) SearchHeading(stringResource(R.string.search_related))
                            SettingsGroup {
                                rows.forEachIndexed { i, row -> key(row.terms) {
                                    if (i > 0) SettingsDivider()
                                    if (words.isNotEmpty() && row.pageTitle != null && row.open != null) {
                                        Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) {
                                            focus.clearFocus()
                                            row.open.invoke()
                                        }.heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            row.pageIcon?.let { Icon(painterResource(it), null, Modifier.size(20.dp), tint = Qs.colors.label) }
                                            Text(highlight(row.pageTitle, words), Modifier.weight(1f), fontSize = 16.sp, color = Qs.colors.label)
                                            Icon(painterResource(Icons.drawable.ic_chevron_right), null,
                                                Modifier.size(18.dp), tint = Qs.colors.secondaryLabel)
                                        }
                                    } else row.draw()
                                } }
                            }
                        }
                        directoryShown = true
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

@Composable
private fun SearchHeading(text: String) {
    Text(text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Qs.colors.label,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp))
}

private fun highlight(label: String, words: List<String>) = buildAnnotatedString {
    append(label)
    for (range in matchedRanges(label, words)) {
        addStyle(SpanStyle(fontWeight = FontWeight.Bold), range.first, range.last + 1)
    }
}

@Composable
private fun OptionResult(hit: SearchHit, words: List<String>, open: () -> Unit) {
    val icon = when (hit.path.page) {
        SearchPage.Lyrics, SearchPage.Overlay -> Icons.drawable.ic_lyrics
        SearchPage.Font -> R.drawable.pref_font
        SearchPage.Audio -> Icons.drawable.ic_music_note
        SearchPage.Model, SearchPage.Offline -> Icons.drawable.ic_download
        SearchPage.Style -> Icons.drawable.ic_palette
        SearchPage.Player -> Icons.drawable.ic_play
        SearchPage.Motion -> R.drawable.pref_motion
        SearchPage.About -> Icons.drawable.ic_info
    }
    val label = hit.alias?.let { hit.path.label + " · " + it } ?: hit.path.label
    Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = open)
        .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(painterResource(icon), null, Modifier.size(20.dp), tint = Qs.colors.label)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(remember(hit.option.title, words) { highlight(hit.option.title, words) },
                fontSize = 16.sp, lineHeight = 21.sp, color = Qs.colors.label)
            Text(remember(label, words) { highlight(label, words) },
                fontSize = 13.sp, lineHeight = 18.sp, color = Qs.colors.secondaryLabel)
        }
        Icon(painterResource(Icons.drawable.ic_chevron_right), null, Modifier.size(18.dp), tint = Qs.colors.secondaryLabel)
    }
}
