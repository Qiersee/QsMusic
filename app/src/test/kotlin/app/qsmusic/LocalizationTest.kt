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
    private fun resources(suffix: String) =
        parser.parse(File(res, "values$suffix/messages.xml")).documentElement.children()
            .associateBy { it.getAttribute("name") }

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
                    val required = when (locale) {
                        "ru" -> listOf("one", "few", "many")
                        "es", "fr", "pt" -> listOf("one", "many")
                        "de", "en" -> listOf("one")
                        else -> emptyList()
                    }
                    assertTrue(id, quantities.containsAll(required))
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
