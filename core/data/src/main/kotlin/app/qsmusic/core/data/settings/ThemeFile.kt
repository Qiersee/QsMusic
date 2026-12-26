package app.qsmusic.core.data.settings

import app.qsmusic.core.model.*
import kotlinx.serialization.json.*

object ThemeFile {
    private val json = Json { ignoreUnknownKeys = true }
    fun encode(theme: Personalization) = buildJsonObject {
        put("format", "QsMusic.theme.1")
        put("accent", theme.accent)
        put("softenDarkAccent", theme.softenDarkAccent)
        put("home", theme.encode())
        put("tabs", theme.encodeTabs())
        put("start", theme.startup.name)
        put("mini", theme.mini.encode())
        put("player", theme.player.encode())
        put("display", json.encodeToJsonElement(DisplayOptions.serializer(), theme.display.normalized()))
    }.toString()

    fun decode(text: String): Personalization {
        require(text.length <= 65536)
        val root = json.parseToJsonElement(text).jsonObject
        fun field(name: String) = root.getValue(name).jsonPrimitive.let {
            require(it.isString && it.content.length <= 1024)
            it.content
        }
        require(field("format") == "QsMusic.theme.1")
        val display = json.decodeFromJsonElement(DisplayOptions.serializer(), root.getValue("display")).normalized()
        require(display.fonts.size <= 80 && display.fonts.values.all {
            it.chinese.length <= 128 && it.latin.length <= 128
        })
        return Personalization.decode(field("accent"), field("home"), field("tabs"), field("start"),
            field("mini"), field("player")).copy(display = display,
                softenDarkAccent = root["softenDarkAccent"]?.jsonPrimitive?.booleanOrNull ?: false)
    }
}
