package dev.bitstorm.sashimi.i18n

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Every text exists in every language, takes the same arguments there, and has the plural forms
 * that language needs. Android would quietly show English, or crash on a missing argument.
 */
class TranslationsTest {
    /** The values folder of each language, and the plural forms it needs. */
    private val languages =
        mapOf(
            "es" to setOf("one", "many", "other"),
            "de" to setOf("one", "other"),
            "fr" to setOf("one", "many", "other"),
            "pt-rBR" to setOf("one", "many", "other"),
            "ja" to setOf("other"),
        )

    /** "An hour of the day": a language with a 24-hour clock takes the hour, English the other number. */
    private val ownArguments = setOf("wrapped_hour_am", "wrapped_hour_pm")

    private data class Text(
        /** A plain string has the single form "". */
        val forms: Map<String, String>,
        val isPlural: Boolean,
    )

    private fun texts(folder: String): Map<String, Text> {
        val files = File("src/main/res/$folder").listFiles { file -> file.name.startsWith("strings") }.orEmpty()
        val all = mutableListOf<Pair<String, Text>>()
        for (file in files) {
            val root =
                DocumentBuilderFactory
                    .newInstance()
                    .newDocumentBuilder()
                    .parse(file)
                    .documentElement
            for (element in root.childElements()) {
                if (element.getAttribute("translatable") == "false") continue
                val isPlural = element.tagName == "plurals"
                val forms =
                    if (isPlural) {
                        element.childElements().associate { it.getAttribute("quantity") to it.textContent }
                    } else {
                        mapOf("" to element.textContent)
                    }
                all += element.getAttribute("name") to Text(forms, isPlural)
            }
        }
        return all.toMap()
    }

    private fun Element.childElements(): List<Element> = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private fun arguments(text: String): List<String> =
        ARGUMENT
            .findAll(text.replace("%%", ""))
            .map { it.value }
            .sorted()
            .toList()

    @Test
    fun `every text is in every language`() {
        val english = texts("values").keys
        assertEquals("no English texts were read", true, english.size > 1000)
        for (language in languages.keys) {
            val translated = texts("values-$language").keys
            assertEquals("missing in $language", emptySet<String>(), english - translated)
            assertEquals("in $language but not in English", emptySet<String>(), translated - english)
        }
    }

    @Test
    fun `a translation takes the arguments the English takes`() {
        val english = texts("values")
        val wrong = mutableListOf<String>()
        for (language in languages.keys) {
            for ((key, text) in texts("values-$language")) {
                val source = english[key] ?: continue
                if (key in ownArguments) continue
                // A plural form may leave the number out ("one day"), never ask for another argument.
                val expected = arguments(source.forms[""] ?: source.forms.getValue("other"))
                for ((form, words) in text.forms) {
                    val found = arguments(words)
                    val fits = if (text.isPlural) expected.containsAll(found) else found == expected
                    if (!fits) wrong += "$language $key $form: $found, English $expected"
                }
            }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `a plural has the forms its language needs`() {
        val english = texts("values").filterValues { it.isPlural }
        for ((language, needed) in languages) {
            val translated = texts("values-$language")
            for (key in english.keys) {
                val text = translated[key] ?: continue
                assertEquals("$language $key", needed, text.forms.keys.intersect(needed))
            }
        }
    }

    private companion object {
        val ARGUMENT = Regex("%(\\d+\\$)?(\\.\\d+)?[sdf]")
    }
}
