package app.folio.edit.word

import android.util.Log
import android.util.Xml
import app.folio.edit.ZipParts
import java.io.File
import java.io.StringReader
import org.xmlpull.v1.XmlPullParser

/**
 * What the file itself says about its fonts and styles, which the engine does not tell apart from its own.
 *
 * [fonts] are the names in the document's font table, [styles] the paragraph styles that Word shows in its gallery, by
 * the names of the file («heading 1», «Normal»), in Word's order.
 */
internal class WordDocument(val fonts: List<String>, val styles: List<String>) {
    companion object {
        val Empty = WordDocument(emptyList(), emptyList())

        /** Reads docx and odt; anything else, a password or a broken part gives [Empty]. Not on the main thread. */
        fun read(file: File): WordDocument = try {
            ZipParts(file).use { zip ->
                if (zip.has("word/document.xml")) {
                    WordDocument(
                        zip.text("word/fontTable.xml")?.let { names(it, "font", "name") }.orEmpty(),
                        zip.text("word/styles.xml")?.let(::gallery).orEmpty(),
                    )
                } else {
                    val faces = listOf("styles.xml", "content.xml").flatMap { part ->
                        zip.text(part)?.let { names(it, "font-face", "font-family") }.orEmpty()
                    }
                    WordDocument(faces.map { it.trim('\'', '"') }.distinct(), emptyList())
                }
            }
        } catch (e: Exception) {
            Log.w("FolioEdit", "no fonts or styles of the document", e)
            Empty
        }

        private fun parser(xml: String): XmlPullParser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setInput(StringReader(xml))
        }

        /** By the local name: the prefixes and the namespaces of the transitional and strict formats differ. */
        private fun XmlPullParser.attribute(name: String): String? {
            for (i in 0 until attributeCount) if (getAttributeName(i) == name) return getAttributeValue(i)
            return null
        }

        private fun names(xml: String, element: String, attribute: String): List<String> {
            val parser = parser(xml)
            val names = LinkedHashSet<String>()
            while (parser.next() != XmlPullParser.END_DOCUMENT && names.size < MOST) {
                if (parser.eventType == XmlPullParser.START_TAG && parser.name == element) {
                    parser.attribute(attribute)?.takeIf { it.isNotBlank() }?.let(names::add)
                }
            }
            return names.toList()
        }

        private fun gallery(xml: String): List<String> {
            val parser = parser(xml)
            val found = ArrayList<Pair<String, Int>>()
            var paragraph = false
            var name: String? = null
            var quick = false
            var priority = LAST
            while (parser.next() != XmlPullParser.END_DOCUMENT && found.size < MOST) {
                when (parser.eventType) {
                    XmlPullParser.START_TAG -> when (parser.name) {
                        "style" -> {
                            paragraph = parser.attribute("type") == "paragraph"
                            name = null
                            quick = false
                            priority = LAST
                        }
                        "name" -> if (paragraph) name = parser.attribute("val")
                        "qFormat" -> quick = true
                        "uiPriority" -> priority = parser.attribute("val")?.toIntOrNull() ?: LAST
                    }
                    XmlPullParser.END_TAG -> if (parser.name == "style") {
                        val done = name
                        if (paragraph && quick && !done.isNullOrBlank()) found += done to priority
                        paragraph = false
                    }
                }
            }
            return found.sortedBy { it.second }.map { it.first }
        }

        /** A crafted file must not make a list without an end. */
        private const val MOST = 200
        private const val LAST = 99
    }
}
