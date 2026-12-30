package app.folio.exact

import java.io.File
import java.util.zip.ZipFile

/** Formats that are ZIP packages (or, when password protected, OLE containers). */
private val PACKAGED = setOf(
    "docx", "docm", "dotx", "xlsx", "xlsm", "xlsb", "xltx", "pptx", "pptm", "ppsx", "potx", "odt", "ods", "odp",
)

private val OLE_HEADER = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte())

/**
 * LibreOffice opens almost anything as plain text, so a broken package would come out as pages of garbage instead
 * of an error. This stops the obvious cases before the engine is started.
 */
internal fun requireReadable(file: File, extension: String) {
    fun damaged(detail: String): Nothing = throw ExactViewException(ExactViewException.Reason.DAMAGED, detail)

    if (file.length() == 0L) damaged("the file is empty")
    if (extension !in PACKAGED) return
    val head = ByteArray(8)
    val read = file.inputStream().use { it.read(head) }.coerceAtLeast(0)
    val start = String(head, 0, read, Charsets.ISO_8859_1)
    when {
        start.startsWith("PK") -> try {
            ZipFile(file).use { it.size() }
        } catch (error: java.io.IOException) {
            damaged("broken package: ${error.message}")
        }
        // Encrypted OOXML, or another format under the wrong name.
        head.copyOf(4).contentEquals(OLE_HEADER) || start.startsWith("{\\rtf") || start.startsWith("<") -> Unit
        else -> damaged("not a $extension file")
    }
}
