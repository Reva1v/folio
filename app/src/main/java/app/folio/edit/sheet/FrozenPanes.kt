package app.folio.edit.sheet

import android.util.Log
import java.io.File
import java.util.zip.ZipFile

/**
 * The frozen columns and rows of every sheet of an xlsx package, by the sheet's name. The engine tells them only for the
 * sheet a workbook opens on. Reads the head of every sheet; call it off the main thread.
 */
internal object FrozenPanes {
    fun read(file: File): Map<String, Pair<Int, Int>> = try {
        ZipFile(file).use { zip ->
            fun head(name: String, most: Int): String? {
                val entry = zip.getEntry(name) ?: return null
                val bytes = ByteArray(most)
                var got = 0
                zip.getInputStream(entry).use { input ->
                    while (got < most) {
                        val n = input.read(bytes, got, most - got)
                        if (n < 0) break
                        got += n
                    }
                }
                return String(bytes, 0, got)
            }
            val book = head("xl/workbook.xml", MOST) ?: return emptyMap()
            val relations = head("xl/_rels/workbook.xml.rels", MOST) ?: return emptyMap()
            val targets = RELATION.findAll(relations).mapNotNull { found ->
                val id = attribute(found.value, "Id") ?: return@mapNotNull null
                val target = attribute(found.value, "Target") ?: return@mapNotNull null
                id to if (target.startsWith("/")) target.drop(1) else "xl/$target"
            }.toMap()
            SHEET.findAll(book).mapNotNull { found ->
                val name = attribute(found.value, "name") ?: return@mapNotNull null
                val part = targets[attribute(found.value, "r:id")] ?: return@mapNotNull null
                val pane = head(part, HEAD)?.let { PANE.find(it)?.value } ?: return@mapNotNull null
                if (attribute(pane, "state")?.startsWith("frozen") != true) return@mapNotNull null
                val columns = attribute(pane, "xSplit")?.toDoubleOrNull()?.toInt() ?: 0
                val rows = attribute(pane, "ySplit")?.toDoubleOrNull()?.toInt() ?: 0
                unescaped(name) to (columns to rows)
            }.toMap()
        }
    } catch (e: Exception) {
        Log.w("FolioEdit", "the frozen panes cannot be read", e)
        emptyMap()
    }

    private fun attribute(tag: String, name: String): String? {
        val at = tag.indexOf(" $name=\"")
        if (at < 0) return null
        val from = at + name.length + 3
        val to = tag.indexOf('"', from)
        return if (to < 0) null else tag.substring(from, to)
    }

    private fun unescaped(text: String) = text.replace("&quot;", "\"").replace("&apos;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

    private val SHEET = Regex("<(?:\\w+:)?sheet\\s[^>]*>")
    private val RELATION = Regex("<Relationship\\s[^>]*>")
    private val PANE = Regex("<(?:\\w+:)?pane\\s[^>]*>")
    private const val MOST = 1 shl 20
    private const val HEAD = 1 shl 14
}
