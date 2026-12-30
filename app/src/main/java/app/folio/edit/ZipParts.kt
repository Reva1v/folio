package app.folio.edit

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.util.zip.ZipFile

/** Looks into an OOXML or ODF package before editing: which parts it has and how many elements of a kind. */
class ZipParts(file: File) : Closeable {
    private val zip = ZipFile(file)

    val names: List<String> = zip.entries().asSequence().map { it.name }.toList()

    fun has(name: String): Boolean = zip.getEntry(name) != null

    /** The part as text, null when it is missing or longer than [limit] bytes. */
    fun text(name: String, limit: Int = 4 shl 20): String? {
        val entry = zip.getEntry(name) ?: return null
        val bytes = ByteArrayOutputStream()
        zip.getInputStream(entry).use { input ->
            val buffer = ByteArray(1 shl 16)
            while (bytes.size() <= limit) {
                val n = input.read(buffer)
                if (n < 0) break
                bytes.write(buffer, 0, n)
            }
        }
        return if (bytes.size() > limit) null else bytes.toString("UTF-8")
    }

    /** How many elements [tag] (with its prefix, «w:txbxContent») start in the part; 0 when it is missing. */
    fun count(name: String, tag: String): Int {
        val entry = zip.getEntry(name) ?: return 0
        var found = 0
        zip.getInputStream(entry).bufferedReader().use { reader ->
            val start = "<$tag"
            var matched = 0
            var left = MAX_CHARS
            while (left-- > 0) {
                val read = reader.read()
                if (read < 0) break
                val c = read.toChar()
                if (matched == start.length) {
                    if (c == ' ' || c == '>' || c == '/') found++
                    matched = 0
                }
                matched = if (c == start[matched]) matched + 1 else if (c == '<') 1 else 0
            }
        }
        return found
    }

    override fun close() = zip.close()

    private companion object {
        /** A crafted package must not keep the check busy for ever. */
        const val MAX_CHARS = 64L shl 20
    }
}
