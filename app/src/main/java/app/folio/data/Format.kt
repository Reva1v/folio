package app.folio.data

import androidx.compose.ui.graphics.Color

/** What the library filters by, with the colour of its badge. */
enum class Category(val color: Color) {
    PDF(Color(0xFFA8443D)),
    WORD(Color(0xFF4A60AC)),
    SHEET(Color(0xFF2E7850)),
    SLIDES(Color(0xFF8C4A7F)),
    OTHER(Color(0xFF59616B)),
}

/** How a file is shown. [page] is the web viewer's page in assets/viewer. */
enum class Format(val page: String, val category: Category, private val extensions: Set<String>, private val mimes: Set<String> = emptySet()) {
    PDF("pdf.html", Category.PDF, setOf("pdf"), setOf("application/pdf")),
    DOCX(
        "docx.html", Category.WORD, setOf("docx", "docm", "dotx"),
        setOf(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.template",
            "application/vnd.ms-word.document.macroenabled.12",
        ),
    ),
    PROSE(
        "prose.html", Category.WORD, setOf("doc", "dot", "odt", "ott", "fodt", "rtf"),
        setOf("application/msword", "application/rtf", "text/rtf", "application/vnd.oasis.opendocument.text"),
    ),
    OLD_SLIDES("prose.html", Category.SLIDES, setOf("ppt", "pps", "pot"), setOf("application/vnd.ms-powerpoint")),
    SHEET(
        "xlsx.html", Category.SHEET, setOf("xlsx", "xls", "xlsm", "xlsb", "xltx", "csv", "ods"),
        setOf(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.template",
            "application/vnd.ms-excel",
            "application/vnd.ms-excel.sheet.macroenabled.12",
            "application/vnd.ms-excel.sheet.binary.macroenabled.12",
            "application/vnd.oasis.opendocument.spreadsheet",
            "text/csv",
            "text/comma-separated-values",
        ),
    ),
    SLIDES(
        "pptx.html", Category.SLIDES, setOf("pptx", "ppsx", "pptm", "potx"),
        setOf(
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/vnd.openxmlformats-officedocument.presentationml.slideshow",
            "application/vnd.openxmlformats-officedocument.presentationml.template",
            "application/vnd.ms-powerpoint.presentation.macroenabled.12",
        ),
    ),
    BOOK("epub.html", Category.OTHER, setOf("epub"), setOf("application/epub+zip")),
    MARKDOWN("md.html", Category.OTHER, setOf("md", "markdown"), setOf("text/markdown", "text/x-markdown")),
    HTML("html.html", Category.OTHER, setOf("html", "htm"), setOf("text/html")),
    TEXT(
        "text.html", Category.OTHER,
        setOf(
            "txt", "log", "json", "xml", "yaml", "yml", "kt", "java", "py", "js", "ts", "css", "sh", "c", "cpp", "h",
            "hpp", "rs", "go", "rb", "php", "sql", "swift", "dart", "gradle", "properties", "toml", "ini", "cfg",
            "conf", "tex", "srt", "vtt", "nfo",
        ),
        setOf("application/json", "application/xml", "application/javascript", "application/x-subrip"),
    ),
    IMAGE(
        "imgweb.html", Category.OTHER,
        setOf("jpg", "jpeg", "png", "webp", "bmp", "gif", "svg", "avif", "ico"),
    ),
    UNKNOWN("", Category.OTHER, emptySet());

    /** Viewers that turn a white page dark themselves. */
    val hasNight get() = this == PDF || this == DOCX || this == PROSE || this == OLD_SLIDES || this == SHEET

    /** LibreOffice can lay these out exactly. */
    val hasExact get() = category == Category.WORD || category == Category.SHEET || category == Category.SLIDES

    val canFind get() = this != IMAGE && this != UNKNOWN

    companion object {
        private val byExtension = entries.flatMap { f -> f.extensions.map { it to f } }.toMap()
        private val byMime = entries.flatMap { f -> f.mimes.map { it to f } }.toMap()

        fun extensionOf(name: String) = name.substringAfterLast('.', "").lowercase()

        fun ofName(name: String): Format = byExtension[extensionOf(name)] ?: UNKNOWN

        /** The name decides; the MIME type helps when a sender gives no usable name. */
        fun detect(name: String, mime: String?): Format {
            ofName(name).takeIf { it != UNKNOWN }?.let { return it }
            val type = mime?.lowercase()?.substringBefore(';')?.trim() ?: return UNKNOWN
            return byMime[type] ?: when {
                type.startsWith("text/") -> TEXT
                type.startsWith("image/") -> IMAGE
                else -> UNKNOWN
            }
        }
    }
}
