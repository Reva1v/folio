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
import app.folio.ui.Icons
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Editing of presentations (package H of specs/003-editing). */
object SlidesEditors : EditorFactory {
    private val extensions = setOf("pptx", "ppt", "odp")

    override fun edits(name: String, format: Format) = Format.extensionOf(name) in extensions && OfficeFiles.available

    override suspend fun check(context: Context, file: File): Precheck {
        val common = OfficeFiles.check(context, file)
        if (common.refuse != null || file.extension.lowercase() != "pptx") return common
        val slides = withContext(Dispatchers.IO) { lost(file) }
        return Precheck(common.complex + slides, common.copyOnly, common.refuse)
    }

    override fun create(host: EditHost): Editor = SlidesEditor(host)

    /**
     * What saving may change in a presentation beyond what every package is asked about. The engine keeps the usual
     * transitions, but not all of the ones PowerPoint got since 2010 (seen: «Трансформация» became a fade, «Воронка»
     * lost its direction), keeps simple animation only, makes plain formatting of a table's style and drops the
     * sections (research.md).
     */
    private fun lost(file: File): List<ComplexPart> = try {
        ZipParts(file).use { zip ->
            var animated = 0
            var turning = 0
            var styled = 0
            for (name in zip.names) {
                if (!SLIDE.matches(name)) continue
                val text = zip.text(name) ?: continue
                if ("presetClass=" in text) animated++
                if (NEW_TRANSITION.containsMatchIn(text)) turning++
                styled += text.split("<a:tableStyleId>").size - 1
            }
            val sections = zip.count("ppt/presentation.xml", "p14:section")
            buildList {
                if (animated > 0) add(ComplexPart(Icons.Play, R.string.slides_animation, animated))
                if (turning > 0) add(ComplexPart(Icons.Duplicate, R.string.slides_transitions, turning))
                if (styled > 0) add(ComplexPart(Icons.Table, R.string.slides_table_styles, styled))
                if (sections > 0) add(ComplexPart(Icons.List, R.string.slides_sections, sections))
            }
        }
    } catch (_: IOException) {
        // Under a password: there is nothing to look into, and only a copy is saved anyway.
        emptyList()
    }

    private val SLIDE = Regex("ppt/slides/slide\\d+\\.xml")
    private val NEW_TRANSITION = Regex("<p:transition\\b[^>]*>\\s*<p(14|15|159):")
}
