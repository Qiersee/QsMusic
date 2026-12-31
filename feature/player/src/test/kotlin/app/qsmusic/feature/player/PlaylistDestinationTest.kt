package app.qsmusic.feature.player

import app.qsmusic.core.designsystem.component.playlistDestinationMenu
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import org.junit.Assert.*
import org.junit.Test

class PlaylistDestinationTest {
    private fun row(source: Source, id: String) = Playlist(source, id, "same", null, 2, null)
    private val home = row(Source.Netease, "12")
    private val local = row(Source.Local, "local:pl:1")
    private val spotify = row(Source.Spotify, "spotify:xyz")
    private val qq = row(Source.QQ, "qq:23")

    @Test fun cloudDestinationsRequireExplicitPermissionAndCorrectKind() {
        for ((source, id) in listOf(Source.Kugou to "kg:cloud:abc", Source.Bilibili to "bili:fav:123",
            Source.AppleMusic to "am:p.example", Source.YouTube to "yt:PLabc")) {
            val p = row(source, id)
            assertFalse(p.isWritableDestination())
            val own = p.copy(acceptsTracks = true)
            assertTrue(own.isWritableDestination())
            assertFalse(own.copy(subscribed = true).isWritableDestination())
            assertFalse(own.copy(isLiked = true).isWritableDestination())
        }
        assertFalse(row(Source.Bilibili, "bili:toview").copy(acceptsTracks = true).isWritableDestination())
        assertFalse(row(Source.Kugou, "kg:rank:1").copy(acceptsTracks = true).isWritableDestination())
    }

    @Test fun filterMatchesWriteRoutes() {
        for (p in listOf(home, local, spotify, qq)) {
            assertTrue(p.isWritableDestination())
            assertFalse(p.copy(subscribed = true).isWritableDestination())
            assertFalse(p.copy(isLiked = true).isWritableDestination())
        }
        for (src in Source.entries - setOf(Source.Local, Source.Netease, Source.Spotify, Source.QQ)) {
            assertFalse(row(src, "123").isWritableDestination())
        }
        assertFalse(row(Source.Local, "device").isWritableDestination())
        assertFalse(row(Source.QQ, "qq:0").isWritableDestination())
        assertFalse(row(Source.Netease, "spotify:123").isWritableDestination())
    }

    @Test fun branchesNeverWriteAndLeavesKeepSourceAndIdentity() {
        val writes = mutableListOf<Playlist>()
        val items = playlistDestinationMenu(Source.Netease,
            listOf(local, home, spotify, qq, home.copy(id = "32")), "other") { writes.add(it) }!!
        val other = items.children.first()
        assertEquals("other", other.label)
        assertEquals(3, items.children.size)
        assertEquals(3, other.children.size)
        items.onClick()
        other.onClick()
        other.children.forEach { it.onClick() }
        assertTrue(writes.isEmpty())
        other.children[1].children.single().onClick()
        items.children.last().onClick()
        assertEquals(listOf(spotify, home.copy(id = "32")), writes)
    }

    @Test fun noEmptyOrRedundantBranches() {
        assertNull(playlistDestinationMenu(Source.Local, emptyList(), "other") {})
        val localOnly = playlistDestinationMenu(Source.Local, listOf(local), "other") {}!!
        assertEquals(local.name, localOnly.children.single().label)
        val away = playlistDestinationMenu(Source.YouTube, listOf(local), "other") {}!!
        assertEquals("other", away.children.single().label)
        assertEquals(local.name, away.children.single().children.single().children.single().label)
    }
}
