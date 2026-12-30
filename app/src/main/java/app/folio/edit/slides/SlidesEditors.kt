package app.folio.edit.slides

import android.content.Context
import app.folio.R
import app.folio.data.Format
import app.folio.edit.ComplexPart
import app.folio.edit.EditHost
import app.folio.edit.Editor
import app.folio.edit.EditorFactory
import app.folio.edit.Precheck
import app.folio.edit.ZipParts
import app.folio.edit.office.OfficeFiles
import app.folio.edit.office.debugOffice
import app.folio.ui.Icons
import java.io.File
import java.util.zip.ZipException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Editing of presentations (package H of specs/003-editing). */
object SlidesEditors : EditorFactory {
    private val extensions = setOf("pptx", "ppt", "odp")

    // Debug builds only until the editor is whole.
    override fun edits(name: String, format: Format) =
        debugOffice != null && Format.extensionOf(name) in extensions && OfficeFiles.available

    override suspend fun check(context: Context, file: File): Precheck {
        val common = OfficeFiles.check(context, file)
        if (common.refuse != null || file.extension.lowercase() != "pptx") return common
        val slides = withContext(Dispatchers.IO) { lost(file) }
        return Precheck(common.complex + slides, common.copyOnly, common.refuse)
    }

    override fun create(host: EditHost): Editor = SlidesEditor(host)

    /**
     * What saving may change on the slides themselves. The engine keeps the usual transitions, but not all of the ones
     * PowerPoint got since 2010 (seen: «Трансформация» became a fade, «Воронка» lost its direction), and keeps simple
     * animation only (research.md).
     */
    private fun lost(file: File): List<ComplexPart> = try {
        ZipParts(file).use { zip ->
            var animated = 0
            var turning = 0
            for (name in zip.names) {
                if (!SLIDE.matches(name)) continue
                val text = zip.text(name) ?: continue
                if ("presetClass=" in text) animated++
                if (NEW_TRANSITION.containsMatchIn(text)) turning++
            }
            buildList {
                if (animated > 0) add(ComplexPart(Icons.Play, R.string.slides_animation, animated))
                if (turning > 0) add(ComplexPart(Icons.Duplicate, R.string.slides_transitions, turning))
            }
        }
    } catch (_: ZipException) {
        // Under a password: there is nothing to look into, and only a copy is saved anyway.
        emptyList()
    }

    private val SLIDE = Regex("ppt/slides/slide\\d+\\.xml")
    private val NEW_TRANSITION = Regex("<p:transition\\b[^>]*>\\s*<p(14|15|159):")
}
