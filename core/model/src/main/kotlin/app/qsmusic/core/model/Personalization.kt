package app.qsmusic.core.model

enum class PlayerAction { Lyrics, Tools, Queue }
enum class PlayerBackground { Flow, Still, Accent, Black }
enum class ArtworkShape { Rounded, Square, Soft, Circle }

data class PlayerStyle(
    val shape: ArtworkShape = ArtworkShape.Rounded,
    val background: PlayerBackground = PlayerBackground.Flow,
    val lyricSize: Int = 100,
    val lineGap: Int = 11,
    val shrink: Boolean = true,
    val volume: Boolean = true,
    val actions: List<PlayerAction> = PlayerAction.entries,
    val compactCover: Boolean = false,
    val trackBlur: Boolean = true,
) {
    fun move(action: PlayerAction, shift: Int): PlayerStyle {
        val from = actions.indexOf(action)
        val to = (from + shift).coerceIn(actions.indices)
        return copy(actions = actions.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun encode() = listOf(shape.name, background.name, lyricSize, lineGap, shrink, volume,
        actions.joinToString(",") { it.name }, compactCover, trackBlur).joinToString("|")

    companion object {
        val sizes = listOf(80, 90, 100, 110, 120, 135)
        val gaps = 2..36

        fun decode(raw: String?): PlayerStyle {
            val parts = raw.orEmpty().split('|')
            val keys = PlayerAction.entries.associateBy { it.name }
            val order = parts.getOrNull(6).orEmpty().split(',').mapNotNull(keys::get)
            return PlayerStyle(
                ArtworkShape.entries.find { it.name == parts.first() } ?: ArtworkShape.Rounded,
                PlayerBackground.entries.find { it.name == parts.getOrNull(1) } ?: PlayerBackground.Flow,
                parts.getOrNull(2)?.toIntOrNull()?.takeIf { it in sizes } ?: 100,
                parts.getOrNull(3)?.toIntOrNull()?.takeIf { it in gaps } ?: 11,
                parts.getOrNull(4) != "false",
                parts.getOrNull(5) != "false",
                (order + PlayerAction.entries).distinct(),
                parts.getOrNull(7) == "true",
                parts.getOrNull(8) != "false",
            )
        }
    }
}

enum class MiniAction { Previous, PlayPause, Next }

data class MiniControls(
    val order: List<MiniAction> = MiniAction.entries,
    val hidden: Set<MiniAction> = setOf(MiniAction.Previous),
) {
    fun move(action: MiniAction, shift: Int): MiniControls {
        val from = order.indexOf(action)
        val to = (from + shift).coerceIn(order.indices)
        return copy(order = order.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun encode() = order.joinToString(",") { (if (it in hidden) "-" else "") + it.name }

    companion object {
        fun decode(raw: String?): MiniControls {
            val items = raw.orEmpty().split(',').mapNotNull { value ->
                MiniAction.entries.find { it.name == value.removePrefix("-") }?.let { it to value.startsWith("-") }
            }.distinctBy { it.first }
            if (items.isEmpty()) return MiniControls()
            return MiniControls((items.map { it.first } + MiniAction.entries).distinct(),
                items.filter { it.second }.map { it.first }.toSet())
        }
    }
}

enum class NavigationTab(val title: UiText) {
    Home(UiText.Home), Platforms(UiText.Platforms), Library(UiText.Library), Search(UiText.Search), Me(UiText.Me),
}

enum class HomeTheme { System, Light, Dark }

enum class HomeSection(val title: UiText) {
    Today(UiText.PicksForYouToday),
    Roam(UiText.RoamAllFavorites),
    ForYou(UiText.ForYou),
    Charts(UiText.TrendingNow),
    Recent(UiText.RecentlyPlayed),
}

data class Personalization(
    val accent: String = "",
    val order: List<HomeSection> = HomeSection.entries,
    val hidden: Set<HomeSection> = emptySet(),
    val tabs: List<NavigationTab> = NavigationTab.entries,
    val mini: MiniControls = MiniControls(),
    val startup: NavigationTab = NavigationTab.Home,
    val player: PlayerStyle = PlayerStyle(),
    val display: DisplayOptions = DisplayOptions(),
    val hiddenTabs: Set<NavigationTab> = emptySet(),
    val homeTheme: HomeTheme = HomeTheme.Dark,
    val playlistTheme: HomeTheme = HomeTheme.Dark,
    val highlightTrackRow: Boolean = true,
    val lightRoamMotion: Boolean = false,
    val softenDarkAccent: Boolean = false,
) {
    val visibleTabs get() = tabs.filter { it == NavigationTab.Me || it !in hiddenTabs }

    fun showTab(tab: NavigationTab, show: Boolean): Personalization {
        if (tab == NavigationTab.Me) return this
        val updated = copy(hiddenTabs = if (show) hiddenTabs - tab else hiddenTabs + tab)
        return updated.withVisibleStartup()
    }

    private fun withVisibleStartup() =
        if (startup in visibleTabs) this else copy(startup = visibleTabs.first())

    fun encodeTabs() = tabs.joinToString(",") {
        (if (it != NavigationTab.Me && it in hiddenTabs) "-" else "") + it.name
    }

    fun moveTab(tab: NavigationTab, delta: Int): Personalization {
        val from = tabs.indexOf(tab)
        if (from < 0) return this
        val to = (from + delta).coerceIn(tabs.indices)
        return copy(tabs = tabs.toMutableList().apply { add(to, removeAt(from)) })
    }

    val visible get() = order.filterNot { it in hidden }

    fun show(section: HomeSection, show: Boolean): Personalization = when {
        show -> copy(hidden = hidden - section)
        visible.size <= 1 -> this
        else -> copy(hidden = hidden + section)
    }

    fun move(section: HomeSection, delta: Int): Personalization {
        val from = order.indexOf(section)
        if (from <= 0) return this
        val to = (from + delta).coerceIn(1, order.lastIndex)
        return copy(order = order.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun encode() = order.joinToString(",") { (if (it in hidden) "-" else "") + it.name }

    companion object {
        const val COVER = "cover"
        fun decode(color: String?, layout: String?, navigation: String? = null, start: String? = null, mini: String? = null, player: String? = null, homeTheme: String? = null): Personalization {
            val accent = color?.takeIf { it == COVER || it.matches(Regex("[0-9a-fA-F]{6}")) }.orEmpty()
            val known = layout.orEmpty().split(',').mapNotNull { token ->
                HomeSection.entries.find { it.name == token.removePrefix("-") }?.let { it to token.startsWith("-") }
            }.distinctBy { it.first }
            val order = (listOf(HomeSection.Today) + known.map { it.first } + HomeSection.entries).distinct()
            val hidden = known.filter { it.second }.map { it.first }.toSet()
            val byName = NavigationTab.entries.associateBy { it.name }
            val configured = navigation.orEmpty().split(',').mapNotNull { token ->
                byName[token.removePrefix("-")]?.let { it to token.startsWith("-") }
            }.distinctBy { it.first }
            val tabs = (configured.map { it.first } + NavigationTab.entries).distinct()
            val hiddenTabs = configured.filter { it.second && it.first != NavigationTab.Me }.map { it.first }.toSet()
            val resolvedHomeTheme = HomeTheme.entries.find { it.name == homeTheme } ?: HomeTheme.Dark
            return Personalization(accent, order, if (hidden.size == order.size) emptySet() else hidden,
                tabs, MiniControls.decode(mini), byName[start] ?: NavigationTab.Home, PlayerStyle.decode(player),
                hiddenTabs = hiddenTabs, homeTheme = resolvedHomeTheme).withVisibleStartup()
        }
    }
}
