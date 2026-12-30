package app.folio.edit.word

import android.content.Context
import app.folio.R

/**
 * The names of paragraph styles. A style has three: the one the engine takes in «StyleApply» and lists in its answer
 * («Standard», «Text body»), the one its state tells («Default Paragraph Style», «Body Text») and the one in the file
 * («Normal», «List Bullet»). All of them are brought to the first, and shown as Word in Russian calls them.
 */
internal object WordStyles {
    private val aliases = mapOf(
        "default paragraph style" to "Standard", "normal" to "Standard", "standard" to "Standard",
        "body text" to "Text body", "text body" to "Text body",
        "block quotation" to "Quotations", "quotations" to "Quotations",
        "quote" to "Quote", "intense quote" to "Intense Quote",
        "title" to "Title", "subtitle" to "Subtitle", "caption" to "Caption",
        "list bullet" to "List 1", "list 1" to "List 1",
        "list number" to "Numbering 1", "numbering 1" to "Numbering 1",
        "list paragraph" to "List Paragraph", "no spacing" to "No Spacing",
        "header" to "Header", "footer" to "Footer",
        "footnote text" to "Footnote", "footnote" to "Footnote",
        "table contents" to "Table Contents",
    )

    private val labels = mapOf(
        "Standard" to R.string.word_style_normal,
        "Title" to R.string.word_style_title,
        "Subtitle" to R.string.word_style_subtitle,
        "Quote" to R.string.word_style_quote,
        "Quotations" to R.string.word_style_quote,
        "Intense Quote" to R.string.word_style_intense_quote,
        "Caption" to R.string.word_style_caption,
        "List 1" to R.string.word_style_list_bullet,
        "Numbering 1" to R.string.word_style_list_number,
        "List Paragraph" to R.string.word_style_list_paragraph,
        "No Spacing" to R.string.word_style_no_spacing,
        "Text body" to R.string.word_style_body,
        "Header" to R.string.word_style_header,
        "Footer" to R.string.word_style_footer,
        "Footnote" to R.string.word_style_footnote,
        "Table Contents" to R.string.word_style_table,
    )

    private val heading = Regex("heading ([1-9])", RegexOption.IGNORE_CASE)

    /** Styles that LibreOffice puts into its own files' galleries and Word does not have there. */
    private val foreign = setOf("Heading", "Index", "List", "Text body")

    /** The engine's name of [name], which may be in any of the three forms. */
    fun key(name: String): String =
        aliases[name.lowercase()] ?: heading.matchEntire(name)?.let { "Heading ${it.groupValues[1]}" } ?: name

    fun label(context: Context, name: String): String {
        val key = key(name)
        heading.matchEntire(key)?.let { return context.getString(R.string.word_style_heading, it.groupValues[1].toInt()) }
        return labels[key]?.let(context::getString) ?: name
    }

    /**
     * The styles offered: the usual ones of Word, then those of the document's gallery ([gallery], names of the file)
     * that the engine knows. [engine] are the names it lists, empty while it has not answered.
     */
    fun offered(gallery: List<String>, engine: List<String>): List<String> {
        val known = engine.associateBy { it.lowercase() }
        // «Quote» is Word's own; the engine has it only when the document does.
        val quote = if ("quote" in known) "Quote" else "Quotations"
        val usual = listOf("Standard", "Heading 1", "Heading 2", "Heading 3", "Title", "Subtitle", quote, "Caption")
        val own = gallery.mapNotNull { name ->
            val key = key(name)
            known[key.lowercase()] ?: known[name.lowercase()]
        }.filter { it !in foreign && !(quote == "Quote" && it == "Quotations") }
        return (usual + own).distinct()
    }
}

/** A font offered for the text. [here] is false for one the document names and the phone cannot show. */
internal class WordFont(val name: String, val here: Boolean)

internal object WordFonts {
    /** What the engine shows instead of a font of Microsoft, with the same widths (`Engine.writeFontConfig`). */
    private val substitutes = mapOf(
        "times new roman" to "liberation serif",
        "arial" to "liberation sans",
        "helvetica" to "liberation sans",
        "arial narrow" to "liberation sans narrow",
        "calibri" to "carlito",
        "cambria" to "caladea",
        "courier new" to "liberation mono",
    )
    private val usual = listOf("Times New Roman", "Arial", "Calibri", "Cambria", "Courier New")

    /** The phone brings a font for every script of the world and several for signs: none is for typing a letter in. */
    private val plainNoto = setOf("noto sans", "noto serif", "noto sans mono")
    private val signs = listOf("emoji", "symbol", "math", "dingbat", "clock")

    fun here(name: String, engine: Set<String>): Boolean {
        val wanted = name.lowercase()
        return wanted in engine || substitutes[wanted]?.let { it in engine } == true
    }

    /** The fonts of the document first, then those of the phone. [engine] is what the engine lists. */
    fun offered(document: List<String>, engine: List<String>): List<WordFont> {
        if (engine.isEmpty()) return document.map { WordFont(it, true) }
        val known = engine.mapTo(HashSet()) { it.lowercase() }
        val phone = engine.filter { name ->
            val low = name.lowercase()
            (!low.startsWith("noto") || low in plainNoto) && signs.none { it in low }
        }.sorted()
        val own = document.filter { name -> signs.none { it in name.lowercase() } }
        return (own + usual.filter { here(it, known) } + phone)
            .distinctBy { it.lowercase() }
            .map { WordFont(it, here(it, known)) }
    }
}
