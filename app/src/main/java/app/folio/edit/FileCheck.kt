package app.folio.edit

import app.folio.data.Format
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipFile

/** Whether a written file is what it claims to be. An engine's own "success" is not trusted. */
object FileCheck {
    /** [name] tells the kind. Reads a little of the file, so call it off the main thread. */
    fun passes(file: File, name: String): Boolean = runCatching {
        if (!file.isFile) return false
        when (Format.extensionOf(name)) {
            "docx" -> zipWith(file, "word/document.xml") || encrypted(file)
            "docm", "dotx" -> zipWith(file, "word/document.xml")
            "xlsx" -> zipWith(file, "xl/workbook.xml") || encrypted(file)
            "xlsm", "xltx" -> zipWith(file, "xl/workbook.xml")
            "xlsb" -> zipWith(file, "xl/workbook.bin")
            "pptx" -> zipWith(file, "ppt/presentation.xml") || encrypted(file)
            "ppsx", "pptm", "potx" -> zipWith(file, "ppt/presentation.xml")
            "odt", "ods", "odp", "ott" -> zipWith(file, "content.xml")
            "pdf" -> pdf(file)
            "doc", "dot", "xls", "ppt", "pps", "pot" -> starts(file, OLE)
            "rtf" -> starts(file, "{\\rtf".toByteArray())
            "fodt" -> file.length() > 0
            // Text, under whatever name; it may be empty, when everything was deleted
            else -> true
        }
    }.getOrDefault(false)

    private val OLE = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte())

    /** A package under a password is an OLE2 file; the engine never writes one for a package without it. */
    private fun encrypted(file: File) = starts(file, OLE)

    private fun zipWith(file: File, part: String) =
        !starts(file, OLE) && ZipFile(file).use { it.getEntry(part) != null }

    private fun starts(file: File, head: ByteArray): Boolean = file.inputStream().use { input ->
        val read = ByteArray(head.size)
        var got = 0
        while (got < read.size) {
            val n = input.read(read, got, read.size - got)
            if (n < 0) break
            got += n
        }
        got == head.size && read.contentEquals(head)
    }

    private fun pdf(file: File): Boolean {
        if (!starts(file, "%PDF-".toByteArray())) return false
        RandomAccessFile(file, "r").use {
            val tail = ByteArray(minOf(1024L, it.length()).toInt())
            it.seek(it.length() - tail.size)
            it.readFully(tail)
            return String(tail, Charsets.ISO_8859_1).contains("%%EOF")
        }
    }
}
