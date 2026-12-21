package app.qsmusic.core.data.lx

import app.qsmusic.core.model.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class LxSourceTest {
    private val song = Track(Source.Netease, "123", "Song", emptyList(), "Album", null, 95000)
    private val available = LxSource.platforms.values.associateWith { listOf("128k", "flac") }

    @Test fun alternateDeclaration() {
        val data = Json.parseToJsonElement("""{"sources":{"wy":{"actions":["musicUrl"],"qualities":["320k"]}}}""")
        assertEquals(mapOf("wy" to listOf("320k")), LxSource.capabilities(data.jsonObject))
    }

    @Test fun oldEntriesRemainActiveAndCanBeDisabled() {
        val entry = Json.decodeFromString<LxEntry>("""{"id":"a","name":"LX","version":"","platforms":{"wy":["128k"]},"enabled":["wy"]}""")
        assertTrue(entry.supports(Source.Netease))
        assertFalse(entry.supports(Source.QQ))
        assertFalse(entry.copy(active = false).supports(Source.Netease))
    }

    @Test fun mirrorsKeepTheSamePublicScriptPath() {
        val path = "/gh/example/music@1.0/index.js"
        val links = LxNetwork.candidates("\u200B<https://fastly.jsdelivr.net$path>\n")
        assertEquals(listOf("fastly.jsdelivr.net", "cdn.jsdelivr.net", "gcore.jsdelivr.net"), links.map { it.host })
        assertTrue(links.all { it.encodedPath == path && it.isHttps })
    }

    @Test fun neverMirrorPrivateLinksOrOtherHosts() {
        val link = "https://cdn.jsdelivr.net/gh/example/music/index.js"
        assertEquals(1, LxNetwork.candidates("$link?signature=abc").size)
        assertEquals(1, LxNetwork.candidates(link.replace("cdn.jsdelivr.net", "example.org")).size)
        assertTrue(LxNetwork.candidates(link.replace("https:", "http:")).isEmpty())
        assertTrue(LxNetwork.candidates(link.replace("cdn.", "user@cdn.")).isEmpty())
    }

    @Test fun splitKeepsSharedFileAndIndependentState() {
        val parent = LxEntry("original", "Demo", "1", available, setOf("wy", "tx"))
        val children = parent.split()
        assertEquals(3, children.map { it.id }.distinct().size)
        assertEquals(3, children.map { it.source }.distinct().size)
        assertEquals(parent.id, children.first().id)
        assertTrue(children.all { it.scriptId == parent.id && it.platforms.size == 1 })
        assertFalse(children.single { it.source == Source.Kugou }.active)
        assertEquals(children, parent.split())
        assertEquals(children, Json.decodeFromString<List<LxEntry>>(Json.encodeToString(children)).flatMap { it.split() })
        assertTrue(parent.copy(active = false).split().none { it.active })
    }

    @Test fun perSourceQualityAndQueueIdentity() {
        val entry = LxEntry("test", "Demo", "1", available, available.keys).split().first()
        assertEquals(AudioQuality.Standard, entry.copy(preferredTier = "128k").quality(AudioQuality.HiRes))
        assertEquals(AudioQuality.HiRes, entry.quality(AudioQuality.HiRes))
        val selected = listOf(song).withLx(entry.id).single()
        assertEquals(song.key, selected.key)
        assertEquals(entry.id, selected.lxId)
        assertNull(song.lxId)
    }

    @Test fun readsBangCommentMetadata() {
        val header = "/*!\n * @name Example\n * @version v1.2.0\n */"
        assertEquals(mapOf("name" to "Example", "version" to "v1.2.0"), LxSource.metadata(header))
    }

    @Test fun readsOnlyHeaderFields() {
        val script = "\uFEFF/**\r\n * @name Example\r\n * @version 1.0\r\n */\n// @author ignored"
        assertEquals(mapOf("name" to "Example", "version" to "1.0"), LxSource.metadata(script))
        assertTrue(LxSource.metadata("alert(1)").isEmpty())
    }

    @Test fun filtersUnsupportedActionsAndQualities() {
        val event = Json.parseToJsonElement("""{"sources":{
            "wy":{"type":"music","actions":["musicUrl"],"qualitys":["flac","other","128k","flac"]},
            "kg":{"type":"music","actions":["lyric"],"qualitys":["128k"]},
            "tx":{"type":"music","actions":["musicUrl"],"qualitys":false}
        }}""").jsonObject
        assertEquals(mapOf("wy" to listOf("128k", "flac")), LxSource.capabilities(event))
    }

    @Test fun respectsQualityCeiling() {
        val request = LxSource.request(song, AudioQuality.HiRes, available)!!
        assertEquals("musicUrl", request["action"]!!.jsonPrimitive.content)
        assertEquals("flac", request["info"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertNull(LxSource.request(song, AudioQuality.Standard, mapOf("wy" to listOf("flac"))))
        assertNull(LxSource.request(song.copy(source = Source.Local), AudioQuality.Standard, available))
    }

    @Test fun acceptsOnlyWebAudioUrls() {
        val url = "https://example.org/track.mp3?x=a%2Fb"
        assertEquals(url, LxSource.playbackUrl(JsonPrimitive(url)))
        for (invalid in listOf("file:///sdcard/sample", "content://media/42", "https://", "https://name@example.org/")) {
            assertNull(LxSource.playbackUrl(JsonPrimitive(invalid)))
        }
        assertNull(LxSource.playbackUrl(JsonNull))
    }

    @Test fun privateAndLocalNetworksAreNotScriptDestinations() {
        for (ip in listOf("127.0.0.1", "10.1.2.3", "169.254.169.254", "192.168.1.1",
            "172.16.0.1", "100.64.0.1", "::1", "fc00::1", "fe80::1", "::ffff:127.0.0.1")) {
            assertFalse(ip, LxNetwork.publicAddress(java.net.InetAddress.getByName(ip)))
        }
        assertTrue(LxNetwork.publicAddress(java.net.InetAddress.getByName("1.1.1.1")))
    }

    @Test fun scriptSizeAndEncoding() {
        assertEquals("ok", LxNetwork.text("\uFEFFok".byteInputStream()))
        assertTrue(runCatching { LxNetwork.text(ByteArray(524289).inputStream()) }.isFailure)
        assertTrue(runCatching { LxNetwork.text(byteArrayOf(-1).inputStream()) }.isFailure)
    }

    @Test fun mapsCatalogIdentifiers() {
        for ((source, id) in LxSource.platforms) {
            val result = LxSource.request(song.copy(source = source), AudioQuality.Standard, available)!!
            assertEquals(id, result["source"]!!.jsonPrimitive.content)
            val meta = result["info"]!!.jsonObject["musicInfo"]!!.jsonObject
            assertEquals("123", meta[if (id == "kg") "hash" else "songmid"]!!.jsonPrimitive.content)
            assertEquals("01:35", meta["interval"]!!.jsonPrimitive.content)
        }
    }
}
