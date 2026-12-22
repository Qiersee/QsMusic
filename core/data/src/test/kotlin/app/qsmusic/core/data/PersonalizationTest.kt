package app.qsmusic.core.data

import app.qsmusic.core.model.HomeSection.*
import app.qsmusic.core.model.Personalization
import org.junit.Assert.assertEquals
import org.junit.Test
import app.qsmusic.core.model.DisplayOptions
import app.qsmusic.core.model.FontPair
import app.qsmusic.core.model.PlayerStyle
import app.qsmusic.core.model.PlayerAction
import app.qsmusic.core.model.ArtworkShape
import app.qsmusic.core.model.PlayerBackground
import app.qsmusic.core.model.MiniAction
import app.qsmusic.core.model.MiniControls
import app.qsmusic.core.model.NavigationTab

class PersonalizationTest {
    @Test fun fontFallbackByScript() {
        val options = DisplayOptions(fonts = mapOf(
            "global" to FontPair("serif", "sans"),
            "titles" to FontPair(latin = "mono"),
            "title/home" to FontPair(chinese = "system"),
            "lyrics" to FontPair(latin = "script"),
        ))
        assertEquals(FontPair("serif", "mono"), options.fontFor("title/search"))
        assertEquals(FontPair("system", "mono"), options.fontFor("title/home"))
        assertEquals(FontPair("serif", "script"), options.fontFor("lyrics"))
        assertEquals(options, kotlinx.serialization.json.Json.decodeFromString(DisplayOptions.serializer(),
            kotlinx.serialization.json.Json.encodeToString(DisplayOptions.serializer(), options)))
    }

    @Test fun responseAndTiltBounds() {
        val options = DisplayOptions(tilt = -8, start = 50, curve = 200)
        assertEquals(0f, options.angle(.45f), .001f)
        assertEquals(-2f, options.angle(.75f), .001f)
        assertEquals(-8f, options.angle(1.2f), .001f)
        assertEquals(0f, options.copy(intensity = 0).gain, .001f)
        assertEquals(1f, options.gain, .001f)
        assertEquals(4, options.copy(intensity = 10).normalized().intensity)
        assertEquals(85, options.copy(scale = -1).normalized().scale)
    }

    @Test fun playerSettingsRoundTrip() {
        val style = PlayerStyle(ArtworkShape.Circle, PlayerBackground.Black, 135, 20, false, false)
            .move(PlayerAction.Queue, -10)
        assertEquals(PlayerAction.Queue, style.actions.first())
        assertEquals(style, Personalization.decode(null, null, player = style.encode()).player)
        assertEquals(PlayerStyle(), PlayerStyle.decode("bad|bad|-3|999|||Lyrics,Lyrics,unavailable"))
    }

    @Test fun navigationVisibilitySurvivesThemeAndOrdering() {
        val initial = Personalization().moveTab(NavigationTab.Search, -3)
        val hidden = initial.showTab(NavigationTab.Home, false)
        assertEquals(NavigationTab.Search, hidden.startup)
        assertEquals(initial.tabs, hidden.showTab(NavigationTab.Home, true).visibleTabs)
        val theme = app.qsmusic.core.data.settings.ThemeFile
        assertEquals(hidden, theme.decode(theme.encode(hidden)))
        assertEquals(hidden, hidden.showTab(NavigationTab.Me, false))
    }

    @Test fun everyCombinationKeepsMeAndAVisibleStart() {
        for (mask in 0 until 32) {
            val order = NavigationTab.entries.reversed()
            val encoded = order.joinToString(",") { (if (mask and (1 shl it.ordinal) != 0) "-" else "") + it.name }
            val expected = order.filter { it == NavigationTab.Me || mask and (1 shl it.ordinal) == 0 }
            for (start in order) {
                val prefs = Personalization.decode(null, null, encoded, start.name)
                assertEquals(expected, prefs.visibleTabs)
                assertEquals(if (start in expected) start else expected.first(), prefs.startup)
                assertEquals(prefs, Personalization.decode(null, null, prefs.encodeTabs(), prefs.startup.name))
            }
        }
    }

    @Test fun navigationRecoveryAndOrder() {
        val prefs = Personalization.decode(null, null, "Search,Search,Old", "Library")
        assertEquals(NavigationTab.Search, prefs.tabs.first())
        assertEquals(NavigationTab.Library, prefs.startup)
        assertEquals(NavigationTab.entries.size, prefs.tabs.size)
        assertEquals(NavigationTab.Search, prefs.moveTab(NavigationTab.Search, 20).tabs.last())
        assertEquals(Personalization(), Personalization.decode(null, null, null, "Unknown"))
    }

    @Test fun pinnedHeroAndMiniControls() {
        val prefs = Personalization.decode(null, "Recent,-Today,Charts")
        assertEquals(Today, prefs.order.first())
        assertEquals(Recent, prefs.visible.first())
        assertEquals(prefs, prefs.move(Today, 2))
        assertEquals(Today, prefs.show(Today, true).visible.first())
        val controls = MiniControls().move(MiniAction.Next, -2)
        assertEquals(controls, MiniControls.decode(controls.encode()))
        assertEquals(MiniControls(), MiniControls.decode("unknown"))
        assertEquals(MiniAction.entries.toSet(), MiniControls.decode("-Next,-Previous,-PlayPause").hidden)
    }

    @Test fun layoutRoundTrip() {
        val prefs = Personalization(Personalization.COVER).move(Recent, -10).show(Roam, false)
        assertEquals(listOf(Today, Recent, ForYou, Charts), prefs.visible)
        assertEquals(prefs, Personalization.decode(prefs.accent, prefs.encode()))
        assertEquals(Personalization().order, prefs.move(Recent, 10).order)
    }

    @Test fun invalidSettingsRecover() {
        assertEquals(Personalization(), Personalization.decode("invalid", "-Today,-Roam,-ForYou,-Charts,-Recent"))
        val prefs = Personalization.decode("00cdef", "Charts,Charts,other,-Today")
        assertEquals("00cdef", prefs.accent)
        assertEquals(listOf(Charts, Roam, ForYou, Recent), prefs.visible)
    }

    @Test fun lastSectionStaysVisible() {
        val prefs = Personalization().order.fold(Personalization()) { state, section -> state.show(section, false) }
        assertEquals(listOf(Recent), prefs.visible)
        assertEquals(listOf(Today, Recent), prefs.show(Today, true).visible)
    }
}
