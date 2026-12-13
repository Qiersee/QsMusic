package app.qsmusic.core.recommend

import app.qsmusic.core.model.UiText

import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.Track
import java.text.Normalizer

object TrackIdentity {
    private val bracketPattern = Regex("[（(\\[【].*?[)）\\]】]")
    private val versionSuffix = Regex("""\s*-\s*(live|remix|remaster(ed)?|acoustic|radio edit|instrumental|ver\.?|version|伴奏|现场|纯音乐).*$""", RegexOption.IGNORE_CASE)
    private val nonWord = Regex("[\\s\\p{Punct}·・'’\"“”]+")

    fun normalizeTitle(title: String): String =
        Normalizer.normalize(title, Normalizer.Form.NFKC)
            .lowercase()
            .replace(bracketPattern, "")
            .replace(versionSuffix, "")
            .replace(nonWord, "")
            .ifBlank { Normalizer.normalize(title, Normalizer.Form.NFKC).lowercase().replace(nonWord, "") }

    fun normalizeArtist(name: String): String =
        Normalizer.normalize(name, Normalizer.Form.NFKC)
            .lowercase()
            .replace(bracketPattern, "")
            .replace(nonWord, "")

    fun primaryArtistKey(artists: List<Artist>): String =
        artists.map { normalizeArtist(it.name) }
            .filter { it.isNotBlank() }
            .sorted()
            .firstOrNull()
            ?: "unknown"

    fun primaryArtistDisplay(artists: List<Artist>): String =
        artists.firstOrNull { it.name.isNotBlank() }?.name?.trim() ?: UiText.UnknownArtist()

    fun canonicalKey(track: Track): String {
        val t = normalizeTitle(track.title)
        val a = primaryArtistKey(track.artists)
        return if (t.isNotBlank()) "$t|$a" else track.key
    }

    fun albumKey(track: Track): String {
        val alb = normalizeTitle(track.album)
        if (alb.isBlank()) return ""
        return "$alb|${primaryArtistKey(track.artists)}"
    }
}
