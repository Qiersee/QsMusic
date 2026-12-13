package app.qsmusic.core.data.applemusic

import app.qsmusic.core.model.*
import kotlinx.serialization.json.*

internal class AppleLookup(body: String) {
    private val rows = (Json.parseToJsonElement(body).jsonObject["results"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    private fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.art() = text("artworkUrl100")?.replace("100x100bb", "1200x1200bb")
    private fun JsonObject.credit(): Artist? {
        val id = text("artistId") ?: return null
        return Artist("am:$id", text("artistName") ?: return null)
    }
    fun artists() = rows.mapNotNull { row ->
        val a = row.credit() ?: return@mapNotNull null
        ArtistProfile(Source.AppleMusic, a.id, a.name, null, null)
    }.distinctBy { it.id }

    fun albums() = rows.filter { it.text("wrapperType") == "collection" }.mapNotNull { row ->
        val id = row.text("collectionId") ?: return@mapNotNull null
        Album(Source.AppleMusic, "am:$id", row.text("collectionName") ?: return@mapNotNull null,
            row.art(), listOfNotNull(row.credit()),
            runCatching { java.time.Instant.parse(row.text("releaseDate")).toEpochMilli() }.getOrDefault(0L),
            row.text("trackCount")?.toIntOrNull() ?: 0)
    }.sortedByDescending { it.publishTime }

    fun songs() = rows.filter { it.text("kind") == "song" }.mapNotNull { row ->
        Track(Source.AppleMusic, row.text("trackId") ?: return@mapNotNull null,
            row.text("trackName") ?: return@mapNotNull null, listOfNotNull(row.credit()),
            row.text("collectionName").orEmpty(), row.art(), row.text("trackTimeMillis")?.toLongOrNull() ?: 0L,
            row.text("collectionId")?.let { "am:$it" })
    }
}
