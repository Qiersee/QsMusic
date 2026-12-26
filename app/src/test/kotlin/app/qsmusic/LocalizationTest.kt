package app.qsmusic

import app.qsmusic.core.model.UiText
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class LocalizationTest {
    private val res = File("src/main/res")
    private val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
    private fun Element.children() = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
    private fun resources(suffix: String) = listOf("messages.xml", "mobile_controls.xml")
        .flatMap { name -> parser.parse(File(res, "values$suffix/$name")).documentElement.children() }
        .associateBy { it.getAttribute("name") }

    @Test fun soundSceneControlsHaveAllTranslations() {
        val root = File("../core/designsystem/src/main/res")
        fun labels(suffix: String) = parser.parse(File(root, "values$suffix/sound_scenes.xml"))
            .documentElement.children().associate { it.getAttribute("name") to it.textContent }
        val base = labels("")
        for (suffix in listOf("", "-zh", "-b+zh+Hant", "-ja", "-ko", "-fr", "-de", "-es", "-ru", "-pt")) {
            val localized = labels(suffix)
            assertEquals(suffix, base.keys, localized.keys)
            assertTrue(suffix, localized.values.all { it.isNotBlank() })
            assertTrue(suffix, localized.getValue("scene_track") != localized.getValue("scene_global"))
        }
    }

    @Test fun allLocalesHaveTheSameMessagesAndArguments() {
        val expected = resources("")
        assertEquals(UiText.entries.size, expected.size)
        val locales = parser.parse(File(res, "xml/locales_config.xml")).documentElement.children()
            .map { it.getAttribute("android:name") }.toSet()
        assertEquals(setOf("zh-Hans", "zh-Hant", "en", "ja", "ko", "fr", "de", "es", "ru", "pt"), locales)
        val placeholder = Regex("%[0-9]+[$]s")
        fun args(value: String) = placeholder.findAll(value).map { it.value }.sorted().toList()
        for (locale in locales) {
            val suffix = when (locale) {
                "en" -> ""
                "zh-Hans" -> "-zh"
                "zh-Hant" -> "-b+zh+Hant"
                else -> "-$locale"
            }
            val strings = resources(suffix)
            assertEquals(locale, expected.keys, strings.keys)
            for ((key, element) in strings) {
                val base = expected.getValue(key)
                val id = "$locale/$key"
                assertEquals(id, base.tagName, element.tagName)
                val forms = element.children()
                if (element.tagName == "plurals") {
                    val quantities = forms.map { it.getAttribute("quantity") }
                    assertTrue(id, "other" in quantities)
                    if (locale == "ru") assertTrue(id, quantities.containsAll(listOf("one", "few", "many")))
                }
                val sample = base.children().firstOrNull() ?: base
                for (form in forms.ifEmpty { listOf(element) }) {
                    assertTrue(id, form.textContent.isNotBlank())
                    assertEquals(id, args(sample.textContent), args(form.textContent))
                }
            }
        }
    }
}
