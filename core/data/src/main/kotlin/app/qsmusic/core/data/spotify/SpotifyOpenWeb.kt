package app.qsmusic.core.data.spotify

import app.qsmusic.core.model.*
import kotlinx.serialization.json.*
import java.util.Base64

internal object SpotifyOpenWeb {
    private val playlistUri = Regex("spotify:playlist:([a-zA-Z0-9]{22})")
    private val trackUri = Regex("spotify:track:([a-zA-Z0-9]{22})")

    private fun script(html: String, id: String): String =
        html.substringAfter("id=\"$id\"", "").substringAfter('>', "").substringBefore("</script>").trim()

    private fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.rows(key: String) = (get(key) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

    private val personalized = Regex(
        "discover weekly|release radar|daily mix|on repeat|repeat rewind|daylist|your top songs|made for you|time capsule|your .* mix|" +
            "每週新發現|每周新发现|每日精选|每日精選|每日合辑|每日合輯|新歌雷达|新歌雷達|新歌快報|重複播放|为你打造|為你打造",
        RegexOption.IGNORE_CASE
    )

    fun rank(account: List<Playlist>, home: List<Playlist>): List<Playlist> {
        val (personal, saved) = account.distinctBy { it.id }.partition {
            personalized.containsMatchIn(it.name) || it.id.startsWith("spotify:37i9dQZF1E3") ||
                it.id.startsWith("spotify:37i9dQZEVXc")
        }
        return (personal + saved.take(5) + home + saved.drop(5)).distinctBy { it.id }
    }

    fun home(html: String): List<Playlist> {
        val raw = script(html, "initialState")
        if (raw.isBlank()) return emptyList()
        val state = if (raw.startsWith('{')) raw else Base64.getDecoder().decode(raw).decodeToString()
        val home = Json.parseToJsonElement(state).jsonObject["home"]?.jsonObject?.get("data")?.jsonObject
        val shelves = home?.rows("sections").orEmpty().map { section ->
            section.rows("items").mapNotNull { item ->
                val id = playlistUri.matchEntire(item.text("uri").orEmpty())?.groupValues?.get(1)
                    ?: return@mapNotNull null
                val title = item.text("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Playlist(Source.Spotify, SpotifyApi.withPrefix(id), title, item.text("imageUrl"), 0, "Spotify")
            }
        }

        return (0 until (shelves.maxOfOrNull { it.size } ?: 0))
            .flatMap { i -> shelves.mapNotNull { it.getOrNull(i) } }.distinctBy { it.id }
    }

    private fun JsonObject.child(k: String) = get(k) as? JsonObject
    private fun JsonObject.spotifyId(kind: String): String? {
        val uri = text("uri") ?: return null
        return uri.removePrefix("spotify:$kind:").takeIf { uri.startsWith("spotify:$kind:") && it.matches(Regex("[a-zA-Z0-9]{22}")) }
    }

    fun trackPage(html: String, original: Track): Track? {
        val raw = script(html, "initialState")
        if (raw.isBlank()) return null
        val state = if (raw.startsWith('{')) raw else Base64.getDecoder().decode(raw).decodeToString()
        val data = Json.parseToJsonElement(state).jsonObject.child("entities")?.child("items")
            ?.child("spotify:track:${original.id}") ?: return null
        val album = data.child("albumOfTrack") ?: return null
        val artists = listOf("firstArtist", "otherArtists").flatMap { data.child(it)?.rows("items").orEmpty() }
            .mapNotNull { row ->
                Artist(SpotifyApi.withPrefix(row.spotifyId("artist") ?: return@mapNotNull null),
                    row.child("profile")?.text("name") ?: return@mapNotNull null)
            }
        val cover = album.child("coverArt")?.rows("sources")?.maxByOrNull { it.text("width")?.toIntOrNull() ?: 0 }
        return original.copy(artists = artists.ifEmpty { original.artists }, coverUrl = cover?.text("url") ?: original.coverUrl,
            album = album.text("name") ?: original.album, albumId = album.spotifyId("album")?.let(SpotifyApi::withPrefix))
    }

    fun embedTrack(html: String, original: Track): Track? {
        val raw = script(html, "__NEXT_DATA__")
        if (raw.isBlank()) return null
        var entity = Json.parseToJsonElement(raw).jsonObject
        for (key in listOf("props", "pageProps", "state", "data", "entity")) {
            entity = entity[key] as? JsonObject ?: return null
        }
        if (entity.text("uri") != "spotify:track:${original.id}") return null
        val artists = entity.rows("artists").mapNotNull { a ->
            Artist(SpotifyApi.withPrefix(a.spotifyId("artist") ?: return@mapNotNull null), a.text("name") ?: return@mapNotNull null)
        }
        val cover = entity.child("visualIdentity")?.rows("image")
            ?.maxByOrNull { it.text("maxWidth")?.toIntOrNull() ?: 0 }?.text("url")
        if (cover == null && artists.isEmpty()) return null
        return original.copy(
            artists = artists.ifEmpty { original.artists },
            coverUrl = original.coverUrl ?: cover,
            durationMs = original.durationMs.takeIf { it > 0 } ?: (entity.text("duration")?.toLongOrNull() ?: 0),
        )
    }

    fun playlistPage(html: String, id: String): List<Track> {
        val raw = script(html, "initialState")
        if (raw.isEmpty()) return emptyList()
        val state = if (raw.startsWith('{')) raw else Base64.getDecoder().decode(raw).decodeToString()
        val content = Json.parseToJsonElement(state).jsonObject.child("entities")?.child("items")
            ?.child("spotify:playlist:$id")?.child("content") ?: return emptyList()
        return content.rows("items").mapNotNull { item ->
            val data = item.child("itemV3")?.child("data") ?: return@mapNotNull null
            val identity = data.child("identityTrait") ?: return@mapNotNull null
            val parent = identity.child("contentHierarchyParent")
            val artists = identity.child("contributors")?.rows("items").orEmpty().mapNotNull artist@{ a ->
                val aid = a.spotifyId("artist") ?: return@artist null
                Artist(SpotifyApi.withPrefix(aid), a.text("name") ?: return@artist null)
            }
            val image = data.child("visualIdentityTrait")?.child("squareCoverImage")?.child("image")?.child("data")
                ?.rows("sources")?.maxByOrNull { it.text("maxWidth")?.toIntOrNull() ?: 0 }?.text("url")
            val seconds = data.child("consumptionExperienceTrait")?.child("duration")?.text("seconds")?.toLongOrNull() ?: 0
            Track(Source.Spotify, data.spotifyId("track") ?: return@mapNotNull null,
                identity.text("name") ?: return@mapNotNull null, artists, parent?.child("identityTrait")?.text("name").orEmpty(),
                image, seconds * 1000, parent?.spotifyId("album")?.let(SpotifyApi::withPrefix))
        }
    }

    fun mergeTracks(original: List<Track>, page: List<Track>): List<Track> {
        if (original.isEmpty()) return page
        val details = page.associateBy { it.id }
        return original.map { t ->
            val info = details[t.id] ?: return@map t
            info.copy(durationMs = t.durationMs.takeIf { it > 0 } ?: info.durationMs,
                artists = info.artists.ifEmpty { t.artists })
        }
    }

    data class ArtistSnapshot(
        val topTracks: List<Track> = emptyList(),
        val popularAlbumIds: List<String> = emptyList(),
    )

    fun artistPage(html: String, id: String): ArtistSnapshot {
        val raw = script(html, "initialState")
        if (raw.isBlank()) return ArtistSnapshot()
        val state = if (raw.startsWith('{')) raw else Base64.getDecoder().decode(raw).decodeToString()
        val discography = Json.parseToJsonElement(state).jsonObject
            .child("entities")?.child("items")?.child("spotify:artist:$id")?.child("discography")
            ?: return ArtistSnapshot()
        val topTracks = discography.child("topTracks")?.rows("items").orEmpty().mapNotNull { row ->
            val t = row.child("track") ?: return@mapNotNull null
            val tid = t.spotifyId("track") ?: return@mapNotNull null
            val name = t.text("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val album = t.child("albumOfTrack")
            val cover = album?.child("coverArt")?.rows("sources")
                ?.maxByOrNull { it.text("width")?.toIntOrNull() ?: 0 }?.text("url")
            val artists = t.child("artists")?.rows("items").orEmpty().mapNotNull { a ->
                val aid = a.spotifyId("artist")
                val aname = a.child("profile")?.text("name") ?: return@mapNotNull null
                Artist(aid?.let(SpotifyApi::withPrefix).orEmpty(), aname)
            }
            val dur = t.child("duration")?.text("totalMilliseconds")?.toLongOrNull() ?: 0L
            Track(
                source = Source.Spotify,
                id = tid,
                title = name,
                artists = artists,
                album = album?.text("name").orEmpty(),
                coverUrl = cover,
                durationMs = dur,
                albumId = album?.spotifyId("album")?.let(SpotifyApi::withPrefix),
            )
        }
        val popularAlbums = discography.child("popularReleasesAlbums")?.rows("items").orEmpty()
            .mapNotNull { it.spotifyId("album")?.let(SpotifyApi::withPrefix) }
        return ArtistSnapshot(topTracks = topTracks, popularAlbumIds = popularAlbums)
    }

    fun embedArtist(html: String, id: String): List<Track> {
        val raw = script(html, "__NEXT_DATA__")
        if (raw.isBlank()) return emptyList()
        var entity = Json.parseToJsonElement(raw).jsonObject
        for (key in listOf("props", "pageProps", "state", "data", "entity")) {
            entity = entity[key] as? JsonObject ?: return emptyList()
        }
        if (entity.text("uri") != "spotify:artist:$id") return emptyList()
        val artistPrefixed = SpotifyApi.withPrefix(id)
        val mainName = entity.text("name").orEmpty()
        return entity.rows("trackList").mapNotNull { row ->
            val tid = trackUri.matchEntire(row.text("uri").orEmpty())?.groupValues?.get(1)
                ?: return@mapNotNull null
            val title = row.text("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val duration = row.text("duration")?.toLongOrNull() ?: 0L
            val names = row.text("subtitle").orEmpty()
                .split(',', '\u00A0')
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .ifEmpty { listOfNotNull(mainName.takeIf { it.isNotBlank() }) }
            val artists = names.mapIndexed { idx, n ->
                Artist(if (idx == 0 && (mainName.isBlank() || n.equals(mainName, ignoreCase = true))) artistPrefixed else "", n)
            }
            Track(
                source = Source.Spotify,
                id = tid,
                title = title,
                artists = artists,
                album = "",
                coverUrl = null,
                durationMs = duration,
            )
        }
    }

    fun mergeArtistTopTracks(pageTop: List<Track>, embedTop: List<Track>): List<Track> {
        if (embedTop.isEmpty()) return pageTop
        val byId = pageTop.associateBy { it.id }
        val merged = embedTop.map { e ->
            val p = byId[e.id] ?: return@map e
            p.copy(
                durationMs = e.durationMs.takeIf { it > 0 } ?: p.durationMs,
                artists = p.artists.ifEmpty { e.artists },
            )
        }
        return (merged + pageTop).distinctBy { it.id }
    }

    fun tracks(html: String, id: String): List<Track> {
        val raw = script(html, "__NEXT_DATA__")
        if (raw.isBlank()) return emptyList()
        var entity = Json.parseToJsonElement(raw).jsonObject
        for (key in listOf("props", "pageProps", "state", "data", "entity")) {
            entity = entity[key] as? JsonObject ?: return emptyList()
        }
        if (entity.text("uri") != "spotify:playlist:$id") return emptyList()
        return entity.rows("trackList").mapNotNull { row ->
            val tid = trackUri.matchEntire(row.text("uri").orEmpty())?.groupValues?.get(1)
                ?: return@mapNotNull null
            val duration = row.text("duration")?.toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            Track(source = Source.Spotify, id = tid, title = row.text("title") ?: return@mapNotNull null,
                artists = listOfNotNull(row.text("subtitle")?.let { Artist("", it) }),
                album = "", coverUrl = null, durationMs = duration)
        }
    }
}
