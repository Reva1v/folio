package app.folio.exact

import java.io.File
import java.util.UUID

/** Converted documents in cacheDir/exact, oldest removed first once they pass [limit] bytes. */
internal class PdfCache(private val directory: File, private val limit: Long = 200L * 1024 * 1024) {
    private val work = File(directory, "work")

    /** A file for a copy of a source or for an unfinished result. */
    fun newWorkFile(extension: String): File {
        work.mkdirs()
        val name = UUID.randomUUID().toString()
        return File(work, if (extension.isEmpty()) name else "$name.$extension")
    }

    fun find(key: String): File? = File(directory, "$key.pdf")
        .takeIf { it.isFile && it.length() > 0 }
        ?.also { it.setLastModified(System.currentTimeMillis()) }

    fun store(key: String, produced: File): File {
        val target = File(directory, "$key.pdf")
        if (!produced.renameTo(target)) throw ExactViewException(ExactViewException.Reason.MEMORY, "cannot store the result")
        trim(keep = target)
        return target
    }

    /** Removes what a killed process left behind. */
    fun removeLeftovers() {
        val old = System.currentTimeMillis() - 60 * 60 * 1000
        work.listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
    }

    private fun trim(keep: File) {
        val files = directory.listFiles { file -> file.isFile }.orEmpty().sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= limit) return
            if (file == keep) continue
            val length = file.length()
            if (file.delete()) total -= length
        }
    }
}
