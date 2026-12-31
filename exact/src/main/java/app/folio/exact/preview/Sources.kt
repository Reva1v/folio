package app.folio.exact.preview

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.zip.ZipFile

/** Says from a file's first bytes how its preview is made, before anything heavy is started. */
internal object Sources {
    enum class Kind {
        /** A page or a slide, painted by LibreOffice. */
        PAGE,

        /** An xlsx workbook, read by [XlsxReader]. */
        BOOK,

        /** A table in a text file, read by [CsvReader]. */
        TEXT,

        /** Another spreadsheet: LibreOffice makes it an xlsx workbook first. */
        OTHER_BOOK,

        /** Damaged, under a password, or not what its name says: no preview. */
        REFUSED,
    }

    private val SHEETS = setOf("xlsx", "xlsm", "xltx", "xlsb", "xls", "csv", "ods")
    private const val MB = 1024L * 1024

    /** Whether a file is too big to try, told by its name alone. */
    fun tooBig(file: File): Boolean = file.length() > when (file.extension.lowercase()) {
        "csv" -> Long.MAX_VALUE
        "xlsx", "xlsm", "xltx" -> 60 * MB
        "xls", "xlsb", "ods" -> 5 * MB
        else -> 30 * MB
    }

    /** Throws [IOException] when the file cannot be read. */
    fun kind(file: File): Kind {
        val extension = file.extension.lowercase()
        val sheet = extension in SHEETS
        val head = ByteArray(8)
        val length = file.inputStream().use { it.read(head) }.coerceAtLeast(0)
        if (length == 0) return Kind.REFUSED
        val start = String(head, 0, length, Charsets.ISO_8859_1)
        return when {
            start.startsWith("PK") -> packaged(file, sheet)
            start.startsWith(OLE) -> when {
                Compound.locked(file) -> Kind.REFUSED
                sheet -> Kind.OTHER_BOOK
                else -> Kind.PAGE
            }
            start.startsWith("{\\rtf") -> Kind.PAGE
            // Web pages saved as «.xls» and flat XML documents.
            start.trimStart('ï', '»', '¿', ' ', '\r', '\n', '\t').startsWith("<") -> if (sheet) Kind.OTHER_BOOK else Kind.PAGE
            // LibreOffice would show any other bytes as pages of garbage.
            sheet -> Kind.TEXT
            else -> Kind.REFUSED
        }
    }

    private const val OLE = "\u00D0\u00CF\u0011\u00E0"

    private fun packaged(file: File, sheet: Boolean): Kind = try {
        ZipFile(file).use { zip ->
            val manifest = zip.getEntry("META-INF/manifest.xml")?.takeIf { it.size in 0..MB }
            val locked = manifest != null &&
                "encryption-data" in zip.getInputStream(manifest).use { it.readBytes().decodeToString() }
            when {
                locked -> Kind.REFUSED
                zip.getEntry("xl/workbook.xml") != null -> Kind.BOOK
                zip.getEntry("xl/workbook.bin") != null -> Kind.OTHER_BOOK
                zip.getEntry("content.xml") != null -> if (sheet) Kind.OTHER_BOOK else Kind.PAGE
                sheet -> Kind.REFUSED
                else -> Kind.PAGE
            }
        }
    } catch (_: java.util.zip.ZipException) {
        Kind.REFUSED
    }

    /** The old Office files and protected new ones: a small file system, whose stream names tell of a password. */
    private object Compound {
        fun locked(file: File): Boolean = try {
            RandomAccessFile(file, "r").use(::read)
        } catch (_: IOException) {
            // Cut short: the engine will say that it is damaged.
            false
        }

        private fun read(file: RandomAccessFile): Boolean {
            val header = file.bytes(0, 512) ?: return false
            val shift = header.short(30)
            if (shift !in 9..12) return false
            val size = 1 shl shift
            fun offset(sector: Int) = (sector + 1L) * size
            /** The sector after [sector], from the allocation table; -1 past what the header lists. */
            fun next(sector: Int): Int {
                val entries = size / 4
                val table = sector / entries
                if (table >= 109) return -1
                val at = header.int(76 + table * 4)
                if (at < 0) return -1
                return file.bytes(offset(at) + sector % entries * 4L, 4)?.int(0) ?: -1
            }

            var sector = header.int(48)
            var hops = 0
            while (sector >= 0 && hops++ < 64) {
                val directory = file.bytes(offset(sector), size) ?: break
                for (entry in 0 until size step 128) {
                    val letters = (directory.short(entry + 64) / 2 - 1).coerceIn(0, 31)
                    val name = String(directory, entry, letters * 2, Charsets.UTF_16LE)
                    val start = directory.int(entry + 116)
                    when (name) {
                        "EncryptedPackage", "EncryptedSummary" -> return true
                        // The flag of the file information block.
                        "WordDocument" -> if (start >= 0) {
                            val block = file.bytes(offset(start), 32) ?: continue
                            if (block.short(10) and 0x0100 != 0) return true
                        }
                        // The record that says the rest is encrypted stands at the start of the workbook.
                        "Workbook", "Book" -> if (start >= 0) {
                            val records = file.bytes(offset(start), size) ?: continue
                            var at = 0
                            while (at + 4 <= records.size) {
                                val record = records.short(at)
                                if (record == 0x002F) return true
                                if (record == 0x000A) break
                                at += 4 + records.short(at + 2)
                            }
                        }
                    }
                }
                sector = next(sector)
            }
            return false
        }

        private fun RandomAccessFile.bytes(at: Long, count: Int): ByteArray? {
            if (at < 0 || at + count > length()) return null
            seek(at)
            return ByteArray(count).also(::readFully)
        }

        private fun ByteArray.short(at: Int) = (this[at].toInt() and 0xFF) or (this[at + 1].toInt() and 0xFF shl 8)

        private fun ByteArray.int(at: Int) = short(at) or (short(at + 2) shl 16)
    }
}
